//! In-app updates from the project's GitHub releases. A release also carries the
//! phone app; only a file for the way this copy was installed counts here.
use crate::api::http::{self, Stopped};
use crate::i18n::{t, tf};
use crate::store;
use crate::ui::{blocking, toast};
use gpui_kit::*;
use anyhow::{Result, anyhow};
use serde_json::Value;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

const REPO: &str = "xskysharma/1-play";
pub const RELEASES_PAGE: &str = "https://github.com/xskysharma/1-play/releases";

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Release {
    pub tag: String,
    pub name: String,
    pub notes: String,
    pub page: String,
    pub prerelease: bool,
    /// installer (Windows) or archive (Linux) for this platform
    pub asset: Option<Asset>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Asset {
    pub name: String,
    pub url: String,
    pub size: u64,
    /// SHA-256 that GitHub reports for the file (lowercase hex)
    pub sha256: Option<String>,
}

#[derive(Clone, Debug, Default)]
pub enum Status {
    #[default]
    Idle,
    Checking,
    UpToDate,
    Available(Release),
    /// comes in the background; nothing else waits for it
    Downloading(Release, f32),
    /// downloaded and checked: installed when the user says so
    Ready(Release),
    Installing(Release),
    Error(String),
}

#[derive(Default)]
pub struct Updates {
    pub status: Status,
    last_lookup: Option<Instant>,
    retry_after: Option<Instant>,
    /// stops the download that is running
    cancel: Arc<AtomicBool>,
}
impl Global for Updates {}

static BUSY: AtomicBool = AtomicBool::new(false);

pub fn current_version() -> &'static str {
    env!("CARGO_PKG_VERSION")
}

/// (major, minor, patch, stage, stage number). A plain release ranks above any
/// alpha / beta / rc of the same number.
fn parse_version(v: &str) -> Option<(u64, u64, u64, u32, u64)> {
    let v = v.strip_prefix(['v', 'V']).unwrap_or(v);
    let (core, pre) = v.split_once('-').unwrap_or((v, ""));
    let mut n = core.split('.');
    let number = |p: &str| {
        (!p.is_empty() && p.bytes().all(|b| b.is_ascii_digit())).then(|| p.parse::<u64>().ok()).flatten()
    };
    let (a, b, c) = (number(n.next()?)?, number(n.next()?)?, number(n.next()?)?);
    if n.next().is_some() { return None; }
    let (stage, num) = if pre.is_empty() {
        if v.contains('-') { return None; }
        (9, 0)
    } else {
        let pre = pre.to_ascii_lowercase();
        let (stage, suffix) = [(3, "rc"), (2, "beta"), (1, "alpha")].into_iter()
            .find_map(|(stage, name)| pre.strip_prefix(name).map(|suffix| (stage, suffix)))?;
        let num = if suffix.is_empty() { 0 } else { number(suffix.strip_prefix('.').unwrap_or(suffix))? };
        (stage, num)
    };
    Some((a, b, c, stage, num))
}

pub fn is_newer(tag: &str, current: &str) -> bool {
    parse_version(tag).zip(parse_version(current)).is_some_and(|(next, current)| next > current)
}

/// How this copy of the app was installed, which decides how it is replaced.
#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Install {
    Windows,
    /// a Debian package, replaced by apt
    Deb,
    /// a single file, swapped for the new one
    AppImage,
    /// anything else: the releases page has the downloads
    Other,
}

impl Install {
    pub fn current() -> Self {
        static KIND: std::sync::OnceLock<Install> = std::sync::OnceLock::new();
        *KIND.get_or_init(|| {
            if cfg!(windows) {
                Install::Windows
            } else if appimage().is_some() {
                Install::AppImage
            } else if std::env::current_exe().is_ok_and(|exe| exe.starts_with("/usr/")) && std::path::Path::new("/var/lib/dpkg/info/bbm-tube.list").is_file() {
                Install::Deb
            } else {
                Install::Other
            }
        })
    }

    pub fn updates_itself(self) -> bool {
        self != Install::Other
    }

    fn wants(self, name: &str) -> bool {
        let n = name.to_ascii_lowercase();
        (n.starts_with("1-play-") || n.starts_with("1-play_") || n.starts_with("bbm-tube")) && match self {
            Install::Windows => n.ends_with(".exe") && n.contains("setup"),
            Install::Deb => n.ends_with("amd64.deb"),
            Install::AppImage => n.ends_with("x86_64.appimage"),
            Install::Other => n.ends_with(".deb") || n.ends_with(".appimage"),
        }
    }
}

/// The AppImage this copy runs from. The variable is inherited by programs an
/// AppImage starts, so it only counts when the app really runs from its mount.
pub(crate) fn appimage() -> Option<std::path::PathBuf> {
    let file = std::path::PathBuf::from(std::env::var_os("APPIMAGE")?);
    let mount = std::env::var_os("APPDIR")?;
    (std::env::current_exe().ok()?.starts_with(mount) && file.is_file()).then_some(file)
}

/// A file is only ever saved under a plain, portable release name.
fn plain_name(name: &str) -> bool {
    !name.is_empty() && name.len() <= 180 && !name.starts_with('.') && !name.ends_with('.')
        && !name.contains("..") && name.bytes().all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b))
}

const MAX_ASSET_SIZE: u64 = 2 << 30;
const MAX_JOB_SIZE: u64 = 512 * 1024;

fn stable_tag(tag: &str) -> bool {
    tag.len() <= 64 && parse_version(tag).is_some_and(|(_, _, _, stage, _)| stage == 9)
}

/// Bind the asset to the exact repository, release tag and name. HTTPS alone
/// doesn't prevent a valid checksum/file from another release being paired with this tag.
fn release_asset_url(tag: &str, name: &str) -> String {
    format!("https://github.com/{REPO}/releases/download/{tag}/{name}")
}

fn name_has_version(name: &str, tag: &str) -> bool {
    let version = tag.strip_prefix(['v', 'V']).unwrap_or(tag);
    // All current and legacy package names place the version between '-' or '_'
    // separators. Strip the extension to allow names like 1-play-Setup-3.1.0.exe.
    name.rsplit_once('.').is_some_and(|(stem, _)| stem.split(['-', '_']).any(|part| {
        part.strip_prefix(['v', 'V']).unwrap_or(part) == version
    }))
}

fn asset_matches_release(tag: &str, asset: &Asset, kind: Install) -> bool {
    stable_tag(tag) && kind.wants(&asset.name) && plain_name(&asset.name) && name_has_version(&asset.name, tag)
        && asset.url == release_asset_url(tag, &asset.name)
        && asset.size > 0 && asset.size < MAX_ASSET_SIZE
        && asset.sha256.as_deref().is_some_and(|h| h.len() == 64
            && h.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b)))
}

fn pick_asset(assets: &[Value], tag: &str, kind: Install) -> Option<Asset> {
    assets.iter().find_map(|a| {
        let name = a.get("name")?.as_str()?.to_string();
        let url = a.get("browser_download_url")?.as_str()?.to_string();
        let sha256 = a.get("digest").and_then(Value::as_str)
            .and_then(|d| d.strip_prefix("sha256:")).map(str::to_ascii_lowercase);
        let asset = Asset { name, url, size: a.get("size").and_then(Value::as_u64)?, sha256 };
        asset_matches_release(tag, &asset, kind).then_some(asset)
    })
}

/// SHA-256 of a file, as lowercase hex.
pub(crate) fn file_sha256(path: &std::path::Path) -> Result<String> {
    use sha2::{Digest, Sha256};
    use std::io::Read;
    let mut f = std::fs::File::open(path)?;
    let mut h = Sha256::new();
    let mut buf = vec![0u8; 256 * 1024];
    loop {
        let n = f.read(&mut buf)?;
        if n == 0 {
            break;
        }
        h.update(&buf[..n]);
    }
    Ok(h.finalize().iter().map(|b| format!("{b:02x}")).collect())
}

/// The newest published release, if it is newer than this build.
pub fn check() -> Result<Option<Release>> {
    let v = http::get_json_patiently(&format!("https://api.github.com/repos/{REPO}/releases?per_page=15"))?;
    let list = v.as_array().ok_or_else(|| anyhow!("unexpected reply from GitHub"))?;
    let (current, kind) = (current_version(), Install::current());
    let found = newest_release(list, current, kind);
    // Don't report "up to date" or choose an older update if the newer published
    // package exists but doesn't have valid metadata (for example, no digest).
    let selected = found.as_ref().map_or(current, |r| r.tag.as_str());
    let malformed = list.iter().any(|r| {
        let tag = r.get("tag_name").and_then(Value::as_str).unwrap_or_default();
        let stable = r.get("draft").and_then(Value::as_bool) == Some(false)
            && r.get("prerelease").and_then(Value::as_bool) == Some(false);
        stable && stable_tag(tag) && is_newer(tag, selected)
            && r.get("assets").and_then(Value::as_array).is_some_and(|assets| assets.iter().any(|a| {
                a.get("name").and_then(Value::as_str).is_some_and(|n| kind.wants(n))
            }))
    });
    anyhow::ensure!(!malformed, "invalid update metadata");
    Ok(found)
}

/// The newest release after `current` that has a file for this kind of install.
fn newest_release(list: &[Value], current: &str, kind: Install) -> Option<Release> {
    let published = |r: &Value, k: &str| r.get(k).and_then(Value::as_bool) == Some(false);
    list.iter()
        .filter(|r| published(r, "draft") && published(r, "prerelease"))
        .filter_map(|r| {
            let s = |k: &str| r.get(k).and_then(Value::as_str).unwrap_or_default().to_string();
            let tag = s("tag_name");
            let asset = pick_asset(r.get("assets")?.as_array()?, &tag, kind)?;
            is_newer(&tag, current).then(|| Release {
                name: Some(s("name")).filter(|n| !n.is_empty()).unwrap_or_else(|| tag.clone()),
                tag: tag.clone(),
                notes: s("body"),
                page: format!("{RELEASES_PAGE}/tag/{tag}"),
                prerelease: false,
                asset: Some(asset),
            })
        })
        .max_by_key(|r| parse_version(&r.tag))
}

/// Re-confirm the exact asset against the live GitHub release before executing it.
/// Local update metadata and a matching local checksum alone are not a trust anchor.
fn release_still_published(rel: &Release, current: &str, kind: Install) -> Result<()> {
    let expected = rel.asset.as_ref().ok_or_else(|| anyhow!("missing release asset"))?;
    anyhow::ensure!(!rel.prerelease && is_newer(&rel.tag, current) && asset_matches_release(&rel.tag, expected, kind), "invalid update metadata");
    let fresh = http::get_json_patiently(&format!("https://api.github.com/repos/{REPO}/releases/tags/{}", rel.tag))?;
    anyhow::ensure!(published_asset_matches(&fresh, rel, expected, current, kind), "update release metadata has changed");
    Ok(())
}

fn published_asset_matches(fresh: &Value, rel: &Release, expected: &Asset, current: &str, kind: Install) -> bool {
    // GitHub explicitly includes these flags. Missing metadata cannot establish trust.
    fresh.get("draft").and_then(Value::as_bool) == Some(false)
        && fresh.get("prerelease").and_then(Value::as_bool) == Some(false)
        && fresh.get("tag_name").and_then(Value::as_str) == Some(rel.tag.as_str())
        && is_newer(&rel.tag, current)
        && fresh.get("assets").and_then(Value::as_array).is_some_and(|assets| assets.iter().any(|a| {
            pick_asset(std::slice::from_ref(a), &rel.tag, kind).as_ref() == Some(expected)
        }))
}

fn set_status(st: Status, cx: &mut App) {
    // observed by the top bar; a page only draws anew when it shows this
    cx.default_global::<Updates>().status = st;
    crate::ui::app::notify_page(&crate::ui::app::Route::Settings, cx);
}

pub fn status(cx: &App) -> Status {
    cx.try_global::<Updates>().map(|u| u.status.clone()).unwrap_or_default()
}

/// Checks GitHub. `manual` reports "up to date" and errors; the startup check stays
/// quiet unless there is something new (and not skipped).
pub fn check_now(manual: bool, cx: &mut App) {
    look(manual, true, cx);
}

/// The check while the app stays open for days: what is new goes behind the bell,
/// and no window opens in the middle of something.
pub fn check_quietly(cx: &mut App) {
    look(false, false, cx);
}

pub fn foreground(cx: &mut App) {
    if store::settings_snapshot().check_updates && cx.try_global::<Updates>()
        .and_then(|u| u.last_lookup).is_some_and(|last| last.elapsed() >= Duration::from_secs(60)) {
        check_quietly(cx);
    }
}

// Ask the OS which local address a default route would use. UDP connect sends no packet.
fn route() -> Option<std::net::IpAddr> {
    [("0.0.0.0:0", "192.0.2.1:443"), ("[::]:0", "[2001:db8::1]:443")].into_iter()
        .find_map(|(local, remote)| {
            let sock = std::net::UdpSocket::bind(local).ok()?;
            sock.connect(remote).ok()?;
            Some(sock.local_addr().ok()?.ip())
        })
}

fn look(manual: bool, _dialog: bool, cx: &mut App) {
    if manual && matches!(status(cx), Status::UpToDate) && cx.try_global::<Updates>()
        .and_then(|u| u.last_lookup).is_some_and(|last| last.elapsed() < Duration::from_secs(4)) { return; }
    // one that waits for its restart gives way to a newer one only
    let waiting = match status(cx) {
        Status::Downloading(..) | Status::Installing(_) => return,
        Status::Ready(r) => Some(r),
        _ => None,
    };
    if BUSY.swap(true, Ordering::SeqCst) {
        return;
    }
    cx.default_global::<Updates>().last_lookup = Some(Instant::now());
    if manual && waiting.is_none() {
        set_status(Status::Checking, cx);
    }
    cx.spawn(async move |cx| {
        let res = blocking(|| {
            let found = check()?;
            // what an earlier run downloaded is used, not downloaded again
            let have = found.as_ref().and_then(|r| r.asset.as_ref()).map(|a| Have::of(&update_dir(), a)).unwrap_or(Have::Nothing);
            anyhow::Ok((found, have))
        })
        .await;
        BUSY.store(false, Ordering::SeqCst);
        cx.update(|cx| {
            cx.default_global::<Updates>().retry_after = res.as_ref().err().map(|e| {
                let busy = e.to_string().contains("403") || e.to_string().contains("429");
                Instant::now() + Duration::from_secs(if busy { 3600 } else { 60 })
            });
            match res {
            // a download, or its restart, began while GitHub was asked
            Ok(_) if matches!(status(cx), Status::Downloading(..) | Status::Installing(_)) => {}
            Ok((found, _)) if waiting.as_ref().is_some_and(|w| found.as_ref().is_none_or(|r| !is_newer(&r.tag, &w.tag))) => {
                if manual {
                    show_dialog(cx);
                }
            }
            Ok((Some(rel), have)) => {
                let is = |key: &str| store::kv_get(key).as_deref() == Some(rel.tag.as_str());
                let (skipped, stopped) = (is("update_skip"), is("update_stopped"));
                if skipped && !manual {
                    set_status(Status::Idle, cx);
                    return;
                }
                if !skipped {
                    crate::notify::update(&rel.tag, have == Have::All, cx);
                }
                let by_itself = !skipped && !stopped && have != Have::All && store::settings_snapshot().fetch_updates && Install::current().updates_itself();
                set_status(if have == Have::All { Status::Ready(rel) } else { Status::Available(rel) }, cx);
                if by_itself {
                    fetch_quietly(cx);
                }
                // what comes by itself says so in the top bar, and interrupts nothing
                if manual {
                    show_dialog(cx);
                }
            }
            Ok((None, _)) => {
                set_status(Status::UpToDate, cx);
                // Settings already reports the result. Never stack identical success toasts.
            }
            Err(e) => {
                if manual && waiting.is_some() {
                    show_dialog(cx);
                } else if manual || matches!(status(cx), Status::Idle | Status::UpToDate | Status::Error(_)) {
                    set_status(Status::Error(check_failed(&format!("{e:#}"))), cx);
                }
            }
            }
        });
    })
    .detach();
}

/// Why a check failed and what helps, in a few words.
fn check_failed(e: &str) -> String {
    if e.contains("HTTP 403") || e.contains("HTTP 429") {
        "GitHub is busy. Try again in an hour".into()
    } else if e.contains("invalid update metadata") {
        "The update's metadata could not be verified. Open Releases below".into()
    } else if e.starts_with("HTTP ") {
        format!("GitHub had a problem ({e})")
    } else {
        "GitHub can't be reached. Check your connection, or open Releases below".into()
    }
}

/// Goes on with an update from an earlier run, or offers it when it is complete, without asking
/// GitHub first. Then the startup check, as soon as the first page is up. Also cleans up the
/// installer of the version that runs now, if `delete_installer_after_update` is on.
pub fn check_on_startup(cx: &mut App) {
    cx.spawn(async move |cx| {
        let mut previous = blocking(route).await;
        loop {
            cx.background_executor().timer(Duration::from_secs(12)).await;
            let current = blocking(route).await;
            let reconnect = current.is_some() && current != previous;
            previous = current;
            cx.update(|cx| {
                if !store::settings_snapshot().check_updates || cx.active_window().is_none() { return; }
                let Some(u) = cx.try_global::<Updates>() else { return };
                let retry = u.retry_after.is_some_and(|when| Instant::now() >= when);
                let elapsed = u.last_lookup.map(|t| t.elapsed().as_secs()).unwrap_or(u64::MAX);
                if retry || (reconnect && elapsed >= 10) || elapsed >= 1800 {
                    check_quietly(cx);
                }
            });
        }
    }).detach();
    // the app may go away at any moment from here on: what is under way then goes on without it
    cx.on_app_quit(|cx| {
        finish_without_window(cx);
        std::future::ready(())
    })
    .detach();
    cx.spawn(async move |cx| {
        let tidy = store::settings_snapshot().delete_installer_after_update;
        let begun = blocking(move || {
            let dir = update_dir();
            let begun = load_job(&dir, current_version(), Install::current());
            if begun.is_none() && dir.exists() {
                // Keep the lock inode even when clearing obsolete downloads. A second process
                // may still own it, so never remove the whole directory.
                if let Ok(Some(_guard)) = try_lock(&dir) && load_job(&dir, current_version(), Install::current()).is_none() {
                    if tidy {
                        if let Ok(entries) = std::fs::read_dir(&dir) {
                            for entry in entries.flatten().filter(|e| e.file_name() != LOCK && !e.file_name().to_string_lossy().starts_with("update.json.new.")) {
                                let _ = std::fs::remove_file(entry.path());
                            }
                        }
                    } else {
                        let _ = std::fs::remove_file(dir.join(JOB));
                    }
                }
            }
            begun.map(|r| {
                let have = r.asset.as_ref().map_or(Have::Nothing, |a| Have::of(&dir, a));
                (r, have)
            })
        })
        .await;
        cx.background_executor().timer(Duration::from_millis(1500)).await;
        cx.update(|cx| {
            if !matches!(status(cx), Status::Idle) {
                return;
            }
            let skipped = |r: &Release| ["update_skip", "update_stopped"].iter().any(|key| store::kv_get(key).as_deref() == Some(r.tag.as_str()));
            match begun {
                Some((r, Have::All)) if !skipped(&r) => {
                    crate::notify::update(&r.tag, true, cx);
                    set_status(Status::Ready(r), cx);
                }
                Some((r, _)) if !skipped(&r) => {
                    set_status(Status::Available(r), cx);
                    fetch_quietly(cx);
                }
                _ => {}
            }
            if store::settings_snapshot().check_updates {
                check_now(false, cx);
            }
        });
    })
    .detach();
}

fn show_dialog(cx: &mut App) {
    if let Some(w) = cx.active_window().or_else(|| cx.windows().into_iter().next()) {
        let _ = w.update(cx, |_, window, cx| crate::ui::app::open_dialog(crate::ui::app::Dialog::Update, window, cx));
    }
}

pub fn skip(cx: &mut App) {
    if let Status::Available(r) | Status::Ready(r) = status(cx) {
        store::kv_set("update_skip", &r.tag);
        let _ = std::fs::remove_file(update_dir().join(JOB));
        // the top bar no longer asks for it either
        set_status(Status::Idle, cx);
    }
}

/// The app's own folder, not a predictable path in a shared temp folder.
fn update_dir() -> PathBuf {
    store::data_dir().join("update")
}

fn part_path(dir: &Path, asset: &Asset) -> PathBuf {
    // named after its content, so that it is never continued with another file
    dir.join(format!("{}.part", asset.sha256.as_deref().and_then(|h| h.get(..16)).unwrap_or("update")))
}

/// The update that was begun. It is there for as long as it is wanted: taking it away stops a
/// download, also one that goes on without the window.
const JOB: &str = "update.json";
/// Held by the one process that downloads.
const LOCK: &str = "lock";
/// The hidden argument of the copy that finishes a download after the app was closed.
pub const FINISH_ARG: &str = "--finish-update";

fn ensure_update_dir(dir: &Path) -> Result<()> {
    std::fs::create_dir_all(dir)?;
    anyhow::ensure!(dir.symlink_metadata()?.is_dir(), "unsafe update directory");
    Ok(())
}

fn save_job(dir: &Path, rel: &Release) -> Result<()> {
    use std::io::Write as _;
    ensure_update_dir(dir)?;
    let data = serde_json::to_vec(rel)?;
    anyhow::ensure!(data.len() as u64 <= MAX_JOB_SIZE, "update metadata is too large");
    static NEXT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
    let new = dir.join(format!("update.json.new.{}.{}", std::process::id(), NEXT.fetch_add(1, Ordering::Relaxed)));
    let mut file = std::fs::OpenOptions::new().create_new(true).write(true).open(&new)?;
    let written = file.write_all(&data).and_then(|_| file.sync_all());
    drop(file); // no open handles to the source before renaming on Windows
    let done = written.and_then(|_| std::fs::rename(&new, dir.join(JOB)));
    if done.is_err() { let _ = std::fs::remove_file(&new); }
    Ok(done?)
}

fn read_job(dir: &Path) -> Option<Release> {
    use std::io::Read as _;
    if !dir.symlink_metadata().ok()?.is_dir() { return None; }
    let path = dir.join(JOB);
    let meta = path.symlink_metadata().ok()?;
    if !meta.is_file() || meta.len() > MAX_JOB_SIZE { return None; }
    let mut bytes = Vec::new();
    std::fs::File::open(path).ok()?.take(MAX_JOB_SIZE + 1).read_to_end(&mut bytes).ok()?;
    if bytes.len() as u64 > MAX_JOB_SIZE { return None; }
    serde_json::from_slice(&bytes).ok()
}

/// The persisted descriptor can recover a download but is not an authority to install it.
fn load_job(dir: &Path, current: &str, kind: Install) -> Option<Release> {
    let mut rel = read_job(dir)?;
    let a = rel.asset.as_ref()?;
    if !kind.updates_itself() || rel.prerelease || !asset_matches_release(&rel.tag, a, kind)
        || !is_newer(&rel.tag, current) { return None; }
    rel.page = format!("{RELEASES_PAGE}/tag/{}", rel.tag);
    Some(rel)
}

/// Whether the update in `dir` is still this one and still wanted.
fn wanted(dir: &Path, asset: &Asset) -> bool {
    read_job(dir).and_then(|r| r.asset).is_some_and(|a| a == *asset)
}

/// The right to download, given back when it is dropped or its process ends in any way.
fn try_lock(dir: &Path) -> Result<Option<std::fs::File>> {
    ensure_update_dir(dir)?;
    let file = std::fs::OpenOptions::new().create(true).truncate(false).write(true).open(dir.join(LOCK))?;
    match file.try_lock() {
        Ok(()) => Ok(Some(file)),
        Err(std::fs::TryLockError::WouldBlock) => Ok(None),
        Err(std::fs::TryLockError::Error(e)) => Err(e.into()),
    }
}

/// [`fetch`] by one process at a time. While another one downloads, this one shows how far it is
/// and then takes what is there.
fn fetch_alone(dir: &Path, asset: &Asset, pauses: &[u64], cancel: &AtomicBool, progress: impl Fn(u64)) -> Result<Option<PathBuf>> {
    let started = Instant::now();
    let _alone = loop {
        if cancel.load(Ordering::SeqCst) { return Ok(None); }
        if started.elapsed() >= FINISH_WITHIN { anyhow::bail!("update download wait expired"); }
        if let Some(lock) = try_lock(dir)? {
            break lock;
        }
        if cancel.load(Ordering::SeqCst) {
            return Ok(None);
        }
        progress(std::fs::metadata(part_path(dir, asset)).map(|m| m.len()).unwrap_or(0));
        std::thread::sleep(Duration::from_millis(400));
    };
    fetch(dir, asset, pauses, cancel, progress)
}

/// How long the copy without a window goes on trying, and its pauses between tries in seconds.
const FINISH_WITHIN: Duration = Duration::from_secs(2 * 3600);
const FINISH_PAUSES: [u64; 7] = [5, 15, 30, 60, 120, 300, 600];

/// What the copy without a window does: finishes and checks the download that was begun, and
/// nothing else. It takes no address from outside, asks nobody and installs nothing.
pub fn finish_in_background() {
    let dir = update_dir();
    if let Err(e) = finish(&dir, current_version(), Install::current(), &FINISH_PAUSES, Duration::from_secs(60)) {
        eprintln!("bbm-tube: the update could not be finished: {e:#}");
    }
}

/// True when the whole, checked file is there. `patience` is how long to wait for the app, which is
/// just closing, to let go of the download.
fn finish(dir: &Path, current: &str, kind: Install, pauses: &[u64], patience: Duration) -> Result<bool> {
    let begun = Instant::now();
    let _alone = loop {
        if let Some(lock) = try_lock(dir)? {
            break lock;
        }
        if begun.elapsed() >= patience {
            return Ok(false); // another one sees to it
        }
        std::thread::sleep(Duration::from_millis(250));
    };
    let Some(asset) = load_job(dir, current, kind).and_then(|r| r.asset) else { return Ok(false) };
    let stop = Arc::new(AtomicBool::new(false));
    // stops when the update is no longer wanted, and after a while in any case
    let (watch, watched, looked_after) = (stop.clone(), dir.to_path_buf(), asset.clone());
    std::thread::spawn(move || {
        // the watcher is not needed any more when nobody else holds the flag
        while Arc::strong_count(&watch) > 1 {
            if begun.elapsed() >= FINISH_WITHIN || !wanted(&watched, &looked_after) {
                watch.store(true, Ordering::SeqCst);
                return;
            }
            std::thread::sleep(Duration::from_millis(500));
        }
    });
    Ok(fetch(dir, &asset, pauses, &stop, |_| {})?.is_some())
}

/// The program that finishes a download: the AppImage itself, as its mounted copy goes away with
/// this process, else this executable.
fn finisher(appimage: Option<PathBuf>, exe: PathBuf) -> std::process::Command {
    let in_mount = appimage.is_some();
    let mut c = std::process::Command::new(appimage.unwrap_or(exe));
    c.arg(FINISH_ARG);
    if in_mount {
        // these point into the mount of this run
        for v in ["APPIMAGE", "APPDIR", "LD_LIBRARY_PATH", "ARGV0"] {
            c.env_remove(v);
        }
    }
    // a program started here must not hold on to the folder the app was opened from
    c.current_dir(store::data_dir());
    c.stdin(std::process::Stdio::null()).stdout(std::process::Stdio::null()).stderr(std::process::Stdio::null());
    c
}

/// The app closes with a download under way: a copy without a window goes on with it.
fn finish_without_window(cx: &App) {
    static ONCE: AtomicBool = AtomicBool::new(false);
    if !matches!(status(cx), Status::Downloading(..)) || ONCE.swap(true, Ordering::SeqCst) {
        return;
    }
    #[cfg(target_os = "linux")]
    let image = appimage();
    #[cfg(not(target_os = "linux"))]
    let image = None;
    let Ok(exe) = std::env::current_exe() else { return };
    let mut c = finisher(image, exe);
    #[cfg(unix)]
    {
        // out of reach of a terminal that is closed
        use std::os::unix::process::CommandExt;
        c.process_group(0);
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const DETACHED_PROCESS: u32 = 0x0000_0008;
        const CREATE_NEW_PROCESS_GROUP: u32 = 0x0000_0200;
        const CREATE_BREAKAWAY_FROM_JOB: u32 = 0x0100_0000;
        // whoever started the app may have put it in a job that ends all of it together; not every job lets go
        c.creation_flags(DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP | CREATE_BREAKAWAY_FROM_JOB);
        if c.spawn().is_ok() {
            return;
        }
        c.creation_flags(DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP);
    }
    if let Err(e) = c.spawn() {
        // it goes on at the next start
        eprintln!("bbm-tube: the update waits for the next start: {e}");
    }
}

#[derive(Debug, PartialEq)]
enum Have {
    Nothing,
    Part,
    All,
}

impl Have {
    fn of(dir: &Path, asset: &Asset) -> Have {
        if verified(&dir.join(&asset.name), asset).is_ok() {
            Have::All
        } else if asset.sha256.is_some() && part_path(dir, asset).is_file() {
            Have::Part
        } else {
            Have::Nothing
        }
    }
}

/// Whether the file is exactly the one GitHub has on the release.
fn verified(path: &Path, asset: &Asset) -> Result<()> {
    let Some(want) = &asset.sha256 else { anyhow::bail!("GitHub gave no checksum for the file. Download it from the releases page") };
    let meta = path.symlink_metadata()?;
    anyhow::ensure!(meta.is_file(), "the download is not a regular file");
    anyhow::ensure!(asset.size > 0 && asset.size < MAX_ASSET_SIZE && meta.len() == asset.size, "the download is incomplete");
    if file_sha256(path)? != *want {
        anyhow::bail!("the download doesn't match the release's checksum");
    }
    Ok(())
}

/// Downloads the file in the background, going on after an interruption, and checks it.
/// `pauses` are the seconds before each new try. None when it was cancelled.
fn fetch(dir: &Path, asset: &Asset, pauses: &[u64], cancel: &AtomicBool, progress: impl Fn(u64)) -> Result<Option<PathBuf>> {
    if asset.sha256.as_deref().is_none_or(|h| h.len() != 64 || !h.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))) {
        anyhow::bail!("GitHub gave no checksum for the file. Download it from the releases page");
    }
    anyhow::ensure!(plain_name(&asset.name) && asset.size > 0 && asset.size < MAX_ASSET_SIZE, "invalid update file metadata");
    if cancel.load(Ordering::SeqCst) { return Ok(None); }
    ensure_update_dir(dir)?;
    let (path, part) = (dir.join(&asset.name), part_path(dir, asset));
    for p in [&path, &part] {
        match p.symlink_metadata() {
            Ok(m) => anyhow::ensure!(m.is_file(), "unsafe update file path"),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {},
            Err(e) => return Err(e.into()),
        }
    }
    let started = Instant::now();
    // Keep the previous cached installer while the replacement is incomplete.
    // Cleanup is best effort after a complete, verified file is available.
    let tidy = || {
        let kept = [&path, &part];
        if let Ok(entries) = std::fs::read_dir(dir) {
            for e in entries.flatten().filter(|e| !kept.iter().any(|p| **p == e.path())
                && e.file_name() != JOB && e.file_name() != LOCK
                && !e.file_name().to_string_lossy().starts_with("update.json.new")) {
                let _ = std::fs::remove_file(e.path());
            }
        }
    };
    if verified(&path, asset).is_ok() {
        if cancel.load(Ordering::SeqCst) { return Ok(None); }
        tidy();
        return Ok(Some(path));
    }
    let length = || std::fs::metadata(&part).map(|m| m.len()).unwrap_or(0);
    let (mut tries, mut damaged) = (0, false);
    loop {
        if cancel.load(Ordering::SeqCst) { return Ok(None); }
        anyhow::ensure!(started.elapsed() < FINISH_WITHIN, "update download timed out; partial saved");
        let before = length();
        let ended = http::download_resumed(&asset.url, &part, asset.size, |have| {
            progress(have);
            !cancel.load(Ordering::SeqCst) && started.elapsed() < FINISH_WITHIN
        });
        match ended {
            Ok(()) => match verified(&part, asset) {
                Ok(()) => {
                    if cancel.load(Ordering::SeqCst) { return Ok(None); }
                    let _ = std::fs::remove_file(&path);
                    std::fs::rename(&part, &path)?;
                    tidy();
                    return Ok(Some(path));
                }
                Err(e) => {
                    let _ = std::fs::remove_file(&part);
                    // once more from the start: a part can be damaged by a crash
                    if damaged {
                        return Err(e);
                    }
                    damaged = true;
                }
            },
            Err(Stopped::Cancelled) if started.elapsed() >= FINISH_WITHIN => anyhow::bail!("update download timed out; partial saved"),
            Err(Stopped::Cancelled) => return Ok(None),
            // trying again helps neither with a full disk nor with a file that was taken back
            Err(Stopped::Broken(e)) if hopeless(&e) => return Err(e),
            Err(Stopped::Broken(e)) => {
                // a slow line that keeps giving something isn't a reason to stop
                if length() > before {
                    tries = 0;
                }
                let Some(pause) = pauses.get(tries) else { return Err(e.context("download failed")) };
                tries += 1;
                for _ in 0..pause * 10 {
                    if cancel.load(Ordering::SeqCst) {
                        return Ok(None);
                    }
                    std::thread::sleep(std::time::Duration::from_millis(100));
                }
            }
        }
    }
}

fn hopeless(e: &anyhow::Error) -> bool {
    use std::io::ErrorKind::{PermissionDenied, ReadOnlyFilesystem, StorageFull};
    e.chain().filter_map(|c| c.downcast_ref::<std::io::Error>()).any(|io| matches!(io.kind(), StorageFull | PermissionDenied | ReadOnlyFilesystem))
        || ["HTTP 404", "HTTP 410"].iter().any(|gone| e.to_string().starts_with(gone))
}

/// Why an update didn't come and what helps, in words for everybody.
fn fetch_failed(e: &anyhow::Error) -> &'static str {
    use std::io::ErrorKind::{PermissionDenied, ReadOnlyFilesystem, StorageFull};
    let io = |kinds: &[std::io::ErrorKind]| e.chain().filter_map(|c| c.downcast_ref::<std::io::Error>()).any(|io| kinds.contains(&io.kind()));
    let said = format!("{e:#}");
    if io(&[StorageFull]) {
        t("There isn't enough free space for the update. Free some, then try again")
    } else if io(&[PermissionDenied, ReadOnlyFilesystem]) {
        t("1-play can't write to its own folder. Check its permissions, then try again")
    } else if said.contains("gave no checksum") {
        t("GitHub gave no checksum for the update, so it wasn't taken. Get it from the releases page")
    } else if said.contains("invalid update file metadata") || said.contains("invalid update metadata") || said.contains("unsafe update") {
        t("The update metadata was invalid, so the download was stopped")
    } else if said.contains("checksum") {
        t("The update arrived damaged and was thrown away. Try again")
    } else if said.contains("HTTP 404") || said.contains("HTTP 410") {
        t("This update was taken back. Check for updates again later")
    } else {
        t("The connection was lost. What has arrived is kept, and the update goes on from there")
    }
}

/// Downloads the new version in the background and checks it. Nothing is installed yet.
pub fn download(cx: &mut App) {
    store::kv_set("update_stopped", "");
    start_download(true, cx);
}

/// The same without having been asked: when it fails, the next check tries again and nobody is told.
fn fetch_quietly(cx: &mut App) {
    start_download(false, cx);
}

fn start_download(asked: bool, cx: &mut App) {
    let Status::Available(rel) = status(cx) else { return };
    let Some(asset) = rel.asset.clone().filter(|_| Install::current().updates_itself()) else {
        if !asked {
            return;
        }
        // no installer for this platform: the release page has the downloads
        let _ = open::that(&rel.page);
        return;
    };
    let cancel = Arc::new(AtomicBool::new(false));
    cx.default_global::<Updates>().cancel = cancel.clone();
    set_status(Status::Downloading(rel.clone(), 0.0), cx);
    let have = Arc::new(std::sync::atomic::AtomicU64::new(0));
    let (h2, size) = (have.clone(), asset.size.max(1));
    let job = rel.clone();
    let stopped = cancel.clone();
    let mut result = Box::pin(blocking(move || {
        let dir = update_dir();
        anyhow::ensure!(asset_matches_release(&job.tag, &asset, Install::current()), "invalid update metadata");
        if cancel.load(Ordering::SeqCst) { return Ok(None); }
        save_job(&dir, &job)?;
        if cancel.load(Ordering::SeqCst) {
            if wanted(&dir, &asset) { let _ = std::fs::remove_file(dir.join(JOB)); }
            return Ok(None);
        }
        fetch_alone(&dir, &asset, &[2, 5, 10, 20, 40, 60], &cancel, |n| h2.store(n, Ordering::Relaxed))
    }));
    cx.spawn(async move |cx| {
        let mut shown = 0;
        let res = loop {
            let tick = cx.background_executor().timer(std::time::Duration::from_millis(400));
            match futures::future::select(result, Box::pin(tick)).await {
                futures::future::Either::Left((r, _)) => break r,
                futures::future::Either::Right((_, still)) => result = still,
            }
            // drawn once for each whole per cent
            let percent = (have.load(Ordering::Relaxed).min(size) * 100 / size) as u32;
            if percent != shown {
                shown = percent;
                let rel = rel.clone();
                cx.update(|cx| set_status(Status::Downloading(rel, percent as f32 / 100.0), cx));
            }
        };
        cx.update(|cx| match res {
            _ if stopped.load(Ordering::SeqCst) => set_status(Status::Available(rel), cx),
            Ok(Some(_)) => {
                let tag = rel.tag.clone();
                set_status(Status::Ready(rel), cx);
                crate::notify::update(&tag, true, cx);
            }
            Ok(None) => set_status(Status::Available(rel), cx),
            Err(e) => {
                set_status(Status::Available(rel), cx);
                eprintln!("bbm-tube: the update did not come: {e:#}");
                if asked {
                    let again: Arc<dyn Fn(&mut Window, &mut App)> = Arc::new(|_, cx| download(cx));
                    crate::ui::toast_with_actions_for(cx, fetch_failed(&e), vec![(t("Try again").into(), again)], Duration::from_secs(10));
                }
            }
        });
    })
    .detach();
}

/// Stops the download, also in a copy without a window. What is there is kept until the app closes,
/// for when it is asked for again; by itself this version isn't fetched any more.
pub fn cancel(cx: &mut App) {
    if let Status::Downloading(r, _) = status(cx) {
        store::kv_set("update_stopped", &r.tag);
    }
    let _ = std::fs::remove_file(update_dir().join(JOB));
    if let Some(u) = cx.try_global::<Updates>() {
        u.cancel.store(true, Ordering::SeqCst);
    }
}

/// Installs the version that was downloaded. The app then opens again.
pub fn install(cx: &mut App) {
    let Status::Ready(rel) = status(cx) else { return };
    let Some(asset) = rel.asset.clone() else { return };
    set_status(Status::Installing(rel.clone()), cx);
    cx.spawn(async move |cx| {
        // Confirm against the live release before launching any executable. If the network
        // is unavailable, keep the verified download and leave the current app running.
        let requested = rel.clone();
        let checked = blocking(move || -> Result<Result<(PathBuf, std::fs::File)>> {
            release_still_published(&requested, current_version(), Install::current())?;
            let dir = update_dir();
            let guard = try_lock(&dir)?.ok_or_else(|| anyhow!("another process is still updating"))?;
            let path = dir.join(&asset.name);
            Ok(verified(&path, &asset).inspect_err(|_| {
                let _ = std::fs::remove_file(&path);
            }).map(|_| (path, guard)))
        })
        .await;
        cx.update(|cx| match checked {
            Ok(Ok((path, guard))) => run_installer(&path, rel, guard, cx),
            Err(e) => {
                eprintln!("bbm-tube: could not re-confirm the update with GitHub: {e:#}");
                set_status(Status::Ready(rel), cx);
                toast(cx, if e.to_string().contains("another process") { t("Another copy is still updating. Try again shortly") } else { t("Could not confirm the update with GitHub. Check your connection and try again") });
            }
            Ok(Err(e)) => {
                eprintln!("bbm-tube: the update is not the file that was checked: {e:#}");
                set_status(Status::Available(rel), cx);
                let again: Arc<dyn Fn(&mut Window, &mut App)> = Arc::new(|_, cx| download(cx));
                crate::ui::toast_with_actions_for(cx, t("The downloaded update was changed or removed, so it wasn't installed"), vec![(t("Download again").into(), again)], Duration::from_secs(10));
            }
        });
    })
    .detach();
}

fn installer_command(path: &std::path::Path, executable: Option<&std::path::Path>) -> std::process::Command {
    let mut command = std::process::Command::new(path);
    command.args(["/SP-", "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS", "/RESTARTAPPLICATIONS"]);
    if let Some(dir) = executable.and_then(portable_dir) {
        let mut destination = std::ffi::OsString::from("/DIR=");
        destination.push(dir);
        command.arg("/PORTABLEUPDATE=1").arg(destination);
    }
    command
}

fn portable_dir(executable: &std::path::Path) -> Option<&std::path::Path> {
    let dir = executable.parent()?;
    let name = executable.file_name()?.to_str()?;
    let portable = dir.join("bbm-tube.portable").is_file() || dir.join("README.md").is_file();
    ((name.eq_ignore_ascii_case("bbm-tube.exe") || name.eq_ignore_ascii_case("1-play.exe")) && portable && dir.join("libmpv-2.dll").is_file()).then_some(dir)
}

fn run_installer(path: &std::path::Path, rel: Release, guard: std::fs::File, cx: &mut App) {
    #[cfg(target_os = "linux")]
    {
        let path = path.to_path_buf();
        let Some(asset) = rel.asset.clone() else { return };
        cx.spawn(async move |cx| {
            let res = blocking(move || {
                let _guard = guard; // don't let a second app change the downloaded file during install
                linux::install(&path, &asset)
            }).await;
            cx.update(|cx| match res {
                Ok(program) => {
                    store::kv_set("update_skip", "");
                    crate::flush_watch_history(cx);
                    linux::reopen(&program);
                    cx.quit();
                }
                Err(e) => {
                    set_status(Status::Ready(rel), cx);
                    toast(cx, tf!("Update failed: {0}", format_args!("{e:#}")));
                }
            });
        })
        .detach();
    }
    #[cfg(not(target_os = "linux"))]
    {
        let _guard = guard;
        run_setup(path, rel, cx);
    }
}

#[cfg(target_os = "linux")]
mod linux {
    use super::{Asset, Install, appimage, verified};
    use anyhow::{Context as _, Result, anyhow, bail};
    use std::path::{Path, PathBuf};
    use std::process::Command;

    /// Puts the checked download in place and returns what to start.
    pub fn install(new: &Path, asset: &Asset) -> Result<PathBuf> {
        match Install::current() {
            Install::Deb => {
                // asks for the password in the desktop's own window; apt sees to
                // libraries a new version may need
                let out = Command::new("pkexec")
                    .args(["apt-get", "install", "-y", "-o", "DPkg::Lock::Timeout=120"])
                    .arg(new)
                    .output()
                    .context("pkexec, which asks for your password, isn't installed")?;
                match out.status.code() {
                    Some(0) => Ok(PathBuf::from("/usr/bin/bbm-tube")),
                    Some(126 | 127) => bail!("permission wasn't given"),
                    _ => {
                        let err = String::from_utf8_lossy(&out.stderr);
                        bail!("{}", err.lines().rev().find(|l| l.starts_with("E:")).unwrap_or("apt could not install the package"))
                    }
                }
            }
            Install::AppImage => {
                let current = appimage().ok_or_else(|| anyhow!("the AppImage has moved"))?;
                replace(new, &current, |copy| verified(copy, asset))?;
                Ok(current)
            }
            _ => bail!("this copy can't update itself"),
        }
    }

    /// Swaps in the new file in one step: whatever goes wrong, one whole version is left.
    /// The copy that takes its place is checked, not only the file it was made from.
    pub fn replace(new: &Path, current: &Path, check: impl Fn(&Path) -> Result<()>) -> Result<()> {
        use std::os::unix::fs::PermissionsExt;
        let part = current.with_extension("update-part");
        let done = std::fs::copy(new, &part)
            .and_then(|_| std::fs::File::open(&part)?.sync_all())
            .map_err(anyhow::Error::from)
            .and_then(|_| check(&part))
            .and_then(|_| Ok(std::fs::set_permissions(&part, std::fs::Permissions::from_mode(0o755))?))
            .and_then(|_| Ok(std::fs::rename(&part, current)?));
        if done.is_err() {
            let _ = std::fs::remove_file(&part);
        }
        done.with_context(|| format!("can't write to {}", current.display()))
    }

    /// Starts the new version once this one has let go of the profile.
    pub fn reopen(program: &Path) {
        let wait = "while kill -0 \"$1\" 2>/dev/null; do sleep 0.2; done; exec \"$2\"";
        let mut c = Command::new("sh");
        c.args(["-c", wait, "sh", &std::process::id().to_string()]).arg(program);
        // these point into the old AppImage, which is about to be unmounted
        for v in ["APPIMAGE", "APPDIR", "LD_LIBRARY_PATH", "ARGV0"] {
            c.env_remove(v);
        }
        c.stdin(std::process::Stdio::null());
        let _ = c.spawn();
    }
}

#[cfg_attr(target_os = "linux", allow(dead_code))]
fn run_setup(path: &std::path::Path, rel: Release, cx: &mut App) {
    let executable = std::env::current_exe().ok();
    let mut command = installer_command(path, executable.as_deref());
    match command.spawn() {
        Ok(_) => {
            store::kv_set("update_skip", "");
            crate::flush_watch_history(cx);
            cx.quit();
        }
        Err(e) => {
            set_status(Status::Ready(rel), cx);
            toast(cx, tf!("Could not start the installer: {0}", e));
        }
    }
}

/// The changes alone, from a release's Markdown, each as a title and a line about it: the points under
/// "What's new", or every point, or the lines as they are. Who made the app, download tables and other
/// parts of the page don't belong in the update window. The Android app reads them the same way.
pub fn changes(markdown: &str) -> Vec<(String, String)> {
    use regex::Regex;
    use std::sync::LazyLock;
    static CREDIT: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r"(?i)(developed|maintained|created|made|built|designed|released|published) (and \w+ )?by|copyright|\u{a9}|not affiliated|star(ring)? the repo").unwrap()
    });
    static LINK: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\[([^\]]+)\]\([^)]+\)").unwrap());
    static TAG: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"<[^>]+>").unwrap());
    static CUT: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[^.\d]([:.] +)\S").unwrap());
    let level = |l: &str| l.chars().take_while(|c| *c == '#').count();
    let point = |l: &str| ["- ", "* ", "\u{2022} "].iter().find_map(|m| l.strip_prefix(m)).map(|l| l.trim().to_string()).filter(|l| !l.is_empty());
    let lines: Vec<&str> = markdown.lines().map(str::trim).collect();
    let from = lines.iter().position(|l| l.trim_start_matches('#').trim().to_lowercase().replace('\u{2019}', "'").starts_with("what's new"));
    let part: Vec<&str> = match from {
        None => lines.clone(),
        Some(i) if level(lines[i]) == 0 => lines[i + 1..].iter().copied().take_while(|l| l.is_empty() || point(l).is_some()).collect(),
        Some(i) => lines[i + 1..].iter().copied().take_while(|l| level(l) == 0 || level(l) > level(lines[i])).collect(),
    };
    let mut points: Vec<String> = part.iter().filter_map(|l| point(l)).collect();
    if points.is_empty() {
        points = lines.iter().filter_map(|l| point(l)).collect();
    }
    if points.is_empty() {
        points = lines.iter().filter(|l| !l.is_empty() && !l.starts_with(['#', '|', '<', '>', '-'])).map(|l| l.to_string()).collect();
    }
    points
        .into_iter()
        .filter(|p| !CREDIT.is_match(p))
        .map(|p| {
            let plain = LINK.replace_all(&TAG.replace_all(&p, ""), "$1").replace("**", "").replace('`', "").trim().to_string();
            match CUT.captures(&plain).and_then(|c| c.get(1)).filter(|m| (3..=60).contains(&plain[..m.start()].chars().count())) {
                Some(m) => {
                    let rest = &plain[m.end()..];
                    let first = rest.chars().next().map(|c| c.to_uppercase().collect::<String>()).unwrap_or_default();
                    (plain[..m.start()].to_string(), first + rest.chars().next().map(|c| &rest[c.len_utf8()..]).unwrap_or(""))
                }
                None => (plain, String::new()),
            }
        })
        .filter(|(title, _)| !title.is_empty())
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    // not the one of the interface library
    use core::prelude::v1::test;
    use std::io::{BufRead, BufReader, Write};

    /// A server for one file: answers each request with the next of `answers`, given the range asked for.
    fn serve(answers: Vec<fn(&[u8], usize) -> (String, Vec<u8>)>, body: Vec<u8>) -> (String, std::thread::JoinHandle<Vec<usize>>) {
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/f", l.local_addr().unwrap());
        let h = std::thread::spawn(move || {
            answers
                .into_iter()
                .map(|answer| {
                    let (mut c, _) = l.accept().unwrap();
                    let mut from = 0;
                    for line in BufReader::new(c.try_clone().unwrap()).lines().map(Result::unwrap).take_while(|l| !l.is_empty()) {
                        if let Some(r) = line.to_lowercase().strip_prefix("range: bytes=") {
                            from = r.trim_end_matches('-').parse().unwrap();
                        }
                    }
                    let (head, data) = answer(&body, from);
                    let _ = c.write_all(head.as_bytes());
                    let _ = c.write_all(&data);
                    from
                })
                .collect()
        });
        (url, h)
    }

    fn whole(b: &[u8], _: usize) -> (String, Vec<u8>) {
        (format!("HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", b.len()), b.to_vec())
    }
    fn cut(b: &[u8], _: usize) -> (String, Vec<u8>) {
        (whole(b, 0).0, b[..b.len() / 3].to_vec())
    }
    fn rest(b: &[u8], from: usize) -> (String, Vec<u8>) {
        let head = format!("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {from}-{}/{}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", b.len() - 1, b.len(), b.len() - from);
        (head, b[from..].to_vec())
    }
    fn unavailable(_: &[u8], _: usize) -> (String, Vec<u8>) {
        ("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".into(), vec![])
    }
    fn wrong_range(b: &[u8], from: usize) -> (String, Vec<u8>) {
        (format!("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {from}-{}/{}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", b.len() - 1, b.len() + 1, b.len() - from), b[from..].to_vec())
    }
    fn none(_: &[u8], _: usize) -> (String, Vec<u8>) {
        ("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".into(), vec![])
    }

    fn file(name: &str) -> (PathBuf, Vec<u8>, Asset) {
        use sha2::{Digest, Sha256};
        let body: Vec<u8> = (0..600_000u32).map(|i| (i * 7 % 251) as u8).collect();
        let dir = crate::store::data_dir().join(name);
        let _ = std::fs::remove_dir_all(&dir);
        let sha = Sha256::digest(&body).iter().map(|b| format!("{b:02x}")).collect();
        let a = Asset { name: "bbm-tube-setup.exe".into(), url: String::new(), size: body.len() as u64, sha256: Some(sha) };
        (dir, body, a)
    }

    #[test]
    fn a_check_is_tried_again_and_its_failure_explained() {
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/r", l.local_addr().unwrap());
        let h = std::thread::spawn(move || {
            // the first connection is dropped, the second one answered
            drop(l.accept().unwrap());
            let (mut c, _) = l.accept().unwrap();
            for _ in BufReader::new(c.try_clone().unwrap()).lines().map(Result::unwrap).take_while(|l| !l.is_empty()) {}
            c.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n[]").unwrap();
        });
        assert_eq!(http::get_json_patiently(&url).unwrap(), serde_json::json!([]));
        h.join().unwrap();
        assert!(check_failed("HTTP 403").contains("busy"));
        assert!(!check_failed("GET https://api.github.com/x: io: timed out").contains("https"));
    }

    #[test]
    fn a_broken_download_goes_on_where_it_stopped() {
        let (dir, body, mut a) = file("resume test");
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("older-setup.exe"), "old").unwrap();
        let (url, server) = serve(vec![cut, rest], body.clone());
        a.url = url;
        let path = fetch(&dir, &a, &[0, 0], &AtomicBool::new(false), |_| {}).unwrap().unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), body);
        let asked = server.join().unwrap();
        assert_eq!(asked, [0, 200_000]);
        // the older version's file and the part are gone, and the file is found again
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 1);
        assert_eq!(Have::of(&dir, &a), Have::All);
        // no server any more: nothing is downloaded a second time
        assert!(fetch(&dir, &a, &[], &AtomicBool::new(false), |_| {}).unwrap().is_some());
        // changed on the disk: not installed
        std::fs::write(&path, vec![0; body.len()]).unwrap();
        assert!(verified(&path, &a).is_err());
        assert_eq!(Have::of(&dir, &a), Have::Nothing);
    }

    #[test]
    fn transient_errors_and_malformed_ranges_do_not_erase_the_partial() {
        for intermediate in [unavailable, wrong_range] {
            let (dir, body, mut a) = file("preserve update part test");
            let (url, server) = serve(vec![cut, intermediate, rest], body.clone());
            a.url = url;
            let path = fetch(&dir, &a, &[0, 0], &AtomicBool::new(false), |_| {}).unwrap().unwrap();
            assert_eq!(std::fs::read(path).unwrap(), body);
            assert_eq!(server.join().unwrap(), [0, 200_000, 200_000]);
        }
    }

    /// A begun update as the app leaves it behind when it is closed.
    fn begun(name: &str) -> (PathBuf, Vec<u8>, Release) {
        let (dir, body, mut a) = file(name);
        a.name = "1-play_9.0.0_amd64.deb".into();
        a.url = format!("https://github.com/{REPO}/releases/download/v9.0.0/{}", a.name);
        let rel = Release { tag: "v9.0.0".into(), name: "BBM-Tube 9.0.0".into(), notes: "- One".into(), page: format!("{RELEASES_PAGE}/tag/v9.0.0"), prerelease: false, asset: Some(a) };
        save_job(&dir, &rel).unwrap();
        (dir, body, rel)
    }

    #[test]
    fn a_begun_update_is_kept_for_the_next_start() {
        let (dir, body, rel) = begun("job test");
        assert_eq!(load_job(&dir, "2.0.11", Install::Deb).as_ref(), Some(&rel));
        // already there, or for another kind of install
        assert!(load_job(&dir, "9.0.0", Install::Deb).is_none());
        assert!(load_job(&dir, "2.0.11", Install::AppImage).is_none());
        assert!(load_job(&dir, "2.0.11", Install::Other).is_none());
        let a = rel.asset.clone().unwrap();
        std::fs::write(part_path(&dir, &a), &body[..1000]).unwrap();
        assert_eq!(Have::of(&dir, &a), Have::Part);
        assert!(wanted(&dir, &a));
        std::fs::remove_file(dir.join(JOB)).unwrap();
        assert!(!wanted(&dir, &a) && load_job(&dir, "2.0.11", Install::Deb).is_none());
        std::fs::write(dir.join(JOB), "{ not json").unwrap();
        assert!(load_job(&dir, "2.0.11", Install::Deb).is_none());
        let mut padded = rel.clone();
        padded.notes = "x".repeat(MAX_JOB_SIZE as usize);
        assert!(save_job(&dir, &padded).is_err());
        std::fs::write(dir.join(JOB), padded.notes.as_bytes()).unwrap();
        assert!(load_job(&dir, "2.0.11", Install::Deb).is_none());
    }

    #[test]
    fn a_begun_update_from_elsewhere_is_refused() {
        let (dir, _, rel) = begun("forged job test");
        let refused = |change: fn(&mut Asset)| {
            let mut forged = rel.clone();
            change(forged.asset.as_mut().unwrap());
            save_job(&dir, &forged).unwrap();
            load_job(&dir, "2.0.11", Install::Deb).is_none()
        };
        assert!(!refused(|_| {}));
        assert!(refused(|a| a.url = format!("https://example.com/{}", a.name)));
        assert!(refused(|a| a.url = format!("http://github.com/{REPO}/releases/download/v9.0.0/{}", a.name)));
        assert!(refused(|a| a.url = format!("https://github.com/{REPO}/releases/download/../../../../someone/else/{}", a.name)));
        assert!(refused(|a| a.url = format!("https://github.com/{REPO}/releases/download/v9.0.0/%2e%2e/{}", a.name)));
        assert!(refused(|a| a.url = format!("https://github.com/{REPO}@example.com/releases/download/v9.0.0/{}", a.name)));
        assert!(refused(|a| a.url = format!("https://github.com/{REPO}/releases/download/v9.0.0/other.deb")));
        assert!(refused(|a| a.name = "../bbm-tube_9.0.0_amd64.deb".into()));
        assert!(refused(|a| a.name = "evil.deb".into()));
        assert!(refused(|a| a.sha256 = None));
        assert!(refused(|a| a.sha256 = Some("abc".into())));
        assert!(refused(|a| a.size = 0));
    }

    #[test]
    fn one_at_a_time_and_the_other_takes_over() {
        let (dir, body, rel) = begun("lock test");
        let mut a = rel.asset.unwrap();
        let held = try_lock(&dir).unwrap().unwrap();
        assert!(try_lock(&dir).unwrap().is_none());
        // the copy without a window doesn't wait for ever
        assert!(!finish(&dir, "2.0.11", Install::Deb, &[], Duration::from_millis(10)).unwrap());
        // the app shows how far the other one is, and goes on from there once it has let go
        std::fs::write(part_path(&dir, &a), &body[..200_000]).unwrap();
        let (url, server) = serve(vec![rest], body.clone());
        a.url = url;
        let (seen, held) = (std::sync::Mutex::new(Vec::new()), std::sync::Mutex::new(Some(held)));
        let path = fetch_alone(&dir, &a, &[], &AtomicBool::new(false), |n| {
            seen.lock().unwrap().push(n);
            drop(held.lock().unwrap().take());
        });
        assert_eq!(std::fs::read(path.unwrap().unwrap()).unwrap(), body);
        assert_eq!(seen.lock().unwrap()[0], 200_000);
        assert_eq!(server.join().unwrap(), [200_000]);
        assert!(try_lock(&dir).unwrap().is_some(), "given back");
    }

    #[test]
    fn a_closed_app_leaves_a_finished_update() {
        let (dir, body, rel) = begun("finish test");
        let a = rel.asset.clone().unwrap();
        // all of it had arrived, and the app was closed before it was checked
        std::fs::write(part_path(&dir, &a), &body).unwrap();
        assert!(finish(&dir, "2.0.11", Install::Deb, &[], Duration::ZERO).unwrap());
        assert_eq!(Have::of(&dir, &a), Have::All);
        assert_eq!(load_job(&dir, "2.0.11", Install::Deb).as_ref(), Some(&rel), "offered at the next start");
        // again: nothing to do
        assert!(finish(&dir, "2.0.11", Install::Deb, &[], Duration::ZERO).unwrap());
        // taken back by the user, or installed meanwhile
        assert!(!finish(&dir, "9.0.0", Install::Deb, &[], Duration::ZERO).unwrap());
        std::fs::remove_file(dir.join(JOB)).unwrap();
        assert!(!finish(&dir, "2.0.11", Install::Deb, &[], Duration::ZERO).unwrap());
    }

    #[test]
    fn the_copy_without_a_window_gets_nothing_but_its_argument() {
        let c = finisher(None, "/usr/bin/bbm-tube".into());
        assert_eq!((c.get_program().to_str(), c.get_args().collect::<Vec<_>>()), (Some("/usr/bin/bbm-tube"), vec![std::ffi::OsStr::new(FINISH_ARG)]));
        let c = finisher(Some("/home/a/BBM-Tube.AppImage".into()), "/tmp/.mount_x/usr/bin/bbm-tube".into());
        assert_eq!(c.get_program(), "/home/a/BBM-Tube.AppImage");
        assert!(c.get_envs().any(|(k, v)| k == "APPDIR" && v.is_none()));
    }

    #[test]
    fn failures_are_said_in_plain_words() {
        let io = |k: std::io::ErrorKind| anyhow::Error::from(std::io::Error::from(k)).context("download failed");
        assert!(hopeless(&io(std::io::ErrorKind::StorageFull)) && fetch_failed(&io(std::io::ErrorKind::StorageFull)).contains("free space"));
        assert!(hopeless(&anyhow!("HTTP 404")) && !hopeless(&anyhow!("HTTP 503")));
        assert!(!hopeless(&io(std::io::ErrorKind::ConnectionReset)) && fetch_failed(&io(std::io::ErrorKind::ConnectionReset)).contains("connection was lost"));
        assert!(fetch_failed(&anyhow!("the download doesn't match the release's checksum")).contains("damaged"));
    }

    #[test]
    fn a_server_that_cant_resume_starts_over() {
        for second in [whole, none] {
            let (dir, body, mut a) = file("restart test");
            let (url, server) = serve(vec![cut, second, whole], body.clone());
            a.url = url;
            let path = fetch(&dir, &a, &[0, 0], &AtomicBool::new(false), |_| {}).unwrap().unwrap();
            assert_eq!(std::fs::read(path).unwrap(), body);
            let _ = std::net::TcpStream::connect(a.url[7..].trim_end_matches("/f")).map(|mut c| c.write_all(b"GET /f HTTP/1.1\r\n\r\n"));
            server.join().unwrap();
        }
    }

    #[test]
    fn a_wrong_file_is_refused_and_a_cancelled_one_kept() {
        let (dir, body, mut a) = file("wrong test");
        std::fs::create_dir_all(&dir).unwrap();
        let previous = dir.join("1-play-Setup-3.0.9.exe");
        std::fs::write(&previous, b"previous installer").unwrap();
        let (url, server) = serve(vec![whole, whole], body.iter().map(|b| b ^ 1).collect());
        a.url = url;
        assert!(fetch(&dir, &a, &[0], &AtomicBool::new(false), |_| {}).unwrap_err().to_string().contains("checksum"));
        server.join().unwrap();
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 1);
        assert_eq!(std::fs::read(&previous).unwrap(), b"previous installer");

        let (url, server) = serve(vec![whole], body);
        a.url = url;
        let stop = AtomicBool::new(false);
        assert!(fetch(&dir, &a, &[0], &stop, |n| if n > 0 { stop.store(true, Ordering::SeqCst) }).unwrap().is_none());
        drop(server);
        assert_eq!(Have::of(&dir, &a), Have::Part);
        a.sha256 = None;
        assert!(fetch(&dir, &a, &[], &stop, |_| {}).is_err());
    }

    #[test]
    fn only_the_changes_are_listed() {
        let titles = |t: &str| changes(t).into_iter().map(|c| c.0).collect::<Vec<_>>();
        let notes = "# App\r\n## What\u{2019}s New\r\n### Lists\r\n- **Sorting:** by name\r\n### Rings\r\n- Upload rings\r\n## Security\r\n- Signed\r\n\r\nIndependently developed and maintained by **Somebody**.";
        assert_eq!(changes(notes), [("Sorting".to_string(), "By name".to_string()), ("Upload rings".into(), String::new())]);
        assert_eq!(titles("Hello\n* One\n- Two"), ["One", "Two"]);
        assert_eq!(titles("- Works on Windows 10.0 and later"), ["Works on Windows 10.0 and later"]);
        assert_eq!(titles("Fixes\n\nIndependently developed and maintained by **Somebody**."), ["Fixes"]);
        assert!(changes("").is_empty());
    }

    #[test]
    fn portable_update_targets_the_running_copy() {
        let dir = crate::store::data_dir().join("Папка BBM-Tube");
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let executable = dir.join("bbm-tube.exe");
        let setup = std::path::Path::new("update-setup.exe");
        std::fs::write(dir.join("libmpv-2.dll"), []).unwrap();
        assert!(!installer_command(setup, Some(&executable)).get_args().any(|arg| arg == "/PORTABLEUPDATE=1"));

        // ZIPs released before the marker shipped include the README.
        std::fs::write(dir.join("README.md"), []).unwrap();
        let command = installer_command(setup, Some(&executable));
        let mut destination = std::ffi::OsString::from("/DIR=");
        destination.push(dir);
        assert!(command.get_args().any(|arg| arg == "/PORTABLEUPDATE=1"));
        assert!(command.get_args().any(|arg| arg == destination));
    }
    #[test]
    fn versions() {
        assert!(is_newer("v2.0.12", "2.0.11") && !is_newer("v2.0.11", "2.0.11"));
        assert!(is_newer("v0.1.0", "0.1.0-alpha"));
        assert!(is_newer("v0.1.0-beta", "0.1.0-alpha"));
        assert!(is_newer("v0.1.0-alpha.2", "0.1.0-alpha"));
        assert!(is_newer("v0.2.0-alpha", "0.1.0"));
        assert!(!is_newer("v0.1.0-alpha", "0.1.0-alpha"));
        assert!(!is_newer("v0.1.0-alpha", "0.1.0"));
    }

    fn asset(name: &str, repo: &str, tag: &str) -> serde_json::Value {
        serde_json::json!({ "name": name, "browser_download_url": format!("https://github.com/{repo}/releases/download/{tag}/{name}"), "size": 5, "digest": format!("sha256:{}", "AB".repeat(32)) })
    }

    #[test]
    fn assets_come_from_this_repo_with_a_checksum() {
        let deb = "bbm-tube_1.0.0_amd64.deb";
        let ok = pick_asset(&[asset(deb, super::REPO, "v1.0.0")], "v1.0.0", Install::Deb).unwrap();
        assert_eq!(ok.sha256.as_deref(), Some("ab".repeat(32).as_str()));
        // another repository, or a name that is a path
        assert!(pick_asset(&[asset(deb, "someone/else", "v1.0.0")], "v1.0.0", Install::Deb).is_none());
        assert!(pick_asset(&[asset(deb, &format!("{}-fork", super::REPO), "v1.0.0")], "v1.0.0", Install::Deb).is_none());
        assert!(pick_asset(&[asset(&format!("bbm-tube/../{deb}"), super::REPO, "v1.0.0")], "v1.0.0", Install::Deb).is_none());
    }

    #[test]
    fn asset_metadata_is_bound_to_the_published_tag_and_file() {
        let name = "1-play_3.1.0_amd64.deb";
        let mut v = asset(name, REPO, "v3.1.0");
        assert!(pick_asset(&[v.clone()], "v3.2.0", Install::Deb).is_none());
        let old_under_new_tag = asset("1-play_3.0.8_amd64.deb", REPO, "v3.1.0");
        assert!(pick_asset(&[old_under_new_tag], "v3.1.0", Install::Deb).is_none());
        assert!(pick_asset(&[v.clone()], "v3.1.0-rc1", Install::Deb).is_none());
        assert!(pick_asset(&[v.clone()], "v3.1.0", Install::Deb).is_some());
        v["name"] = serde_json::json!("1-play_other_amd64.deb");
        assert!(pick_asset(&[v.clone()], "v3.1.0", Install::Deb).is_none());
        v["name"] = serde_json::json!(name);
        for size in [0, MAX_ASSET_SIZE] {
            v["size"] = serde_json::json!(size);
            assert!(pick_asset(&[v.clone()], "v3.1.0", Install::Deb).is_none());
        }
        v["size"] = serde_json::json!(5);
        v["digest"] = Value::Null;
        assert!(pick_asset(&[v], "v3.1.0", Install::Deb).is_none());
    }

    #[test]
    fn cached_metadata_cannot_override_the_live_published_release() {
        let name = "1-play_3.1.0_amd64.deb";
        let mut fresh = serde_json::json!({"tag_name":"v3.1.0", "assets":[asset(name, REPO, "v3.1.0")], "draft":false, "prerelease":false});
        let rel = newest_release(&[fresh.clone()], "3.0.10", Install::Deb).unwrap();
        let a = rel.asset.as_ref().unwrap();
        assert!(published_asset_matches(&fresh, &rel, a, "3.0.10", Install::Deb));
        // Asset ordering may differ between GitHub's list and release-tag endpoints.
        fresh["assets"].as_array_mut().unwrap().insert(0, asset("bbm-tube_3.1.0_amd64.deb", REPO, "v3.1.0"));
        assert!(published_asset_matches(&fresh, &rel, a, "3.0.10", Install::Deb));
        fresh["assets"].as_array_mut().unwrap().remove(0);
        fresh["assets"][0]["digest"] = serde_json::json!(format!("sha256:{}", "CD".repeat(32)));
        assert!(!published_asset_matches(&fresh, &rel, a, "3.0.10", Install::Deb));
        fresh["assets"][0] = asset(name, REPO, "v3.1.0");
        fresh["draft"] = serde_json::json!(true);
        assert!(!published_asset_matches(&fresh, &rel, a, "3.0.10", Install::Deb));
        fresh["draft"] = Value::Null;
        assert!(!published_asset_matches(&fresh, &rel, a, "3.0.10", Install::Deb));
    }

    #[test]
    fn invalid_version_strings_are_not_updates() {
        for bad in ["v999", "v999.0.0.1", "v999.text.0", "v999.0.0-", "v999.0.0-cat", "v999.0.0-alpha-evil", " v999.0.0", "v999.0.0/../../"] {
            assert!(!is_newer(bad, "3.0.10"), "{bad}");
        }
        assert!(!is_newer("v3.1.0", "unknown"));
    }

    #[test]
    fn cancelled_update_does_not_open_or_create_files() {
        let (dir, _, a) = file("cancel before downloading test");
        let stop = AtomicBool::new(true);
        assert!(fetch(&dir, &a, &[], &stop, |_| {}).unwrap().is_none());
        assert!(!dir.exists());
    }

    #[cfg(unix)]
    #[test]
    fn update_cache_refuses_symlinks() {
        use std::os::unix::fs::symlink;
        let (dir, body, a) = file("symlink update test");
        std::fs::create_dir_all(&dir).unwrap();
        let target = dir.join("target");
        std::fs::write(&target, &body).unwrap();
        let path = dir.join(&a.name);
        symlink(&target, &path).unwrap();
        assert!(verified(&path, &a).is_err());
        assert!(fetch(&dir, &a, &[], &AtomicBool::new(false), |_| {}).is_err());
        assert_eq!(std::fs::read(&target).unwrap(), body);
    }

    #[test]
    fn stable_one_play_303_is_visible_to_300() {
        let names = ["1-play-Setup-3.0.3.exe", "1-play_3.0.3_amd64.deb", "1-play-3.0.3-x86_64.AppImage"];
        let mut release = serde_json::json!({"tag_name":"v3.0.3","draft":false,"prerelease":false,"assets":names.map(|n| asset(n, super::REPO, "v3.0.3"))});
        for (kind, name) in [Install::Windows, Install::Deb, Install::AppImage].into_iter().zip(names) {
            let list = std::slice::from_ref(&release);
            assert_eq!(newest_release(list, "3.0.0", kind).unwrap().asset.unwrap().name, name);
            assert!(newest_release(list, "3.0.3", kind).is_none());
        }
        release["draft"] = serde_json::json!(true);
        assert!(newest_release(&[release], "3.0.0", Install::Windows).is_none());
    }

    #[test]
    fn each_install_takes_its_own_kind_of_file() {
        let all = ["BBM-Tube-1.0.2-arm64-v8a.apk", "bbm-tube_1.0.2_amd64.deb", "BBM-Tube-1.0.2-x86_64.AppImage", "BBM-Tube-1.0.2-setup.exe"].map(|n| asset(n, super::REPO, "v1.0.2"));
        let name = |kind| pick_asset(&all, "v1.0.2", kind).unwrap().name;
        assert_eq!(name(Install::Deb), "bbm-tube_1.0.2_amd64.deb");
        assert_eq!(name(Install::AppImage), "BBM-Tube-1.0.2-x86_64.AppImage");
        assert_eq!(name(Install::Windows), "BBM-Tube-1.0.2-setup.exe");
    }

    #[test]
    fn a_release_without_a_file_for_this_system_is_no_update() {
        let release = |tag: &str, files: &[&str], pre: bool| {
            serde_json::json!({ "tag_name": tag, "draft": false, "prerelease": pre, "assets": files.iter().map(|f| asset(f, super::REPO, tag)).collect::<Vec<_>>() })
        };
        let list = [
            release("v1.0.4", &["bbm-tube_1.0.4_amd64.deb"], true),
            release("v1.0.3", &["BBM-Tube-1.0.3-arm64-v8a.apk"], false),
            release("v1.0.2", &["bbm-tube_1.0.2_amd64.deb"], false),
            release("v1.0.1", &["bbm-tube_1.0.1_amd64.deb"], false),
        ];
        assert_eq!(newest_release(&list, "1.0.1", Install::Deb).unwrap().tag, "v1.0.2");
        assert!(newest_release(&list, "1.0.2", Install::Deb).is_none());
        assert!(newest_release(&list, "1.0.1", Install::AppImage).is_none());
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn an_appimage_is_swapped_whole() {
        use std::os::unix::fs::PermissionsExt;
        let dir = crate::store::data_dir().join("swap test");
        std::fs::create_dir_all(&dir).unwrap();
        let (new, current) = (dir.join("new"), dir.join("BBM-Tube.AppImage"));
        std::fs::write(&new, "new").unwrap();
        std::fs::write(&current, "old").unwrap();
        assert!(super::linux::replace(&new, &current, |_| Err(anyhow!("not the release's file"))).is_err());
        assert_eq!(std::fs::read(&current).unwrap(), b"old");
        super::linux::replace(&new, &current, |copy| Ok(assert_eq!(std::fs::read(copy)?, b"new"))).unwrap();
        assert_eq!(std::fs::read(&current).unwrap(), b"new");
        assert_eq!(std::fs::metadata(&current).unwrap().permissions().mode() & 0o777, 0o755);
        assert!(super::linux::replace(&dir.join("missing"), &current, |_| Ok(())).is_err());
        assert_eq!(std::fs::read(&current).unwrap(), b"new");
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 2);
    }
}
