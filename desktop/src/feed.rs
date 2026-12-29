//! Subscription feed: parallel per-channel fetching with caching (like FreeTube's local feed).
use crate::api::types::*;
use crate::api::{innertube, services};
use crate::store::{self, Subscription};
use std::collections::HashMap;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};

pub const VIDEOS_TAB: &str = "EgZ2aWRlb3PyBgQKAjoA";
pub const SHORTS_TAB: &str = "EgZzaG9ydHPyBgUKA5oBAA==";
pub const LIVE_TAB: &str = "EgdzdHJlYW1z8gYECgJ6AA==";

pub fn cached_feed(channel_filter: Option<&[String]>) -> (Vec<VideoItem>, Option<i64>) {
    let subs = store::subscriptions();
    let mut all = Vec::new();
    let mut oldest: Option<i64> = None;
    for s in subs {
        if let Some(f) = channel_filter {
            if !f.contains(&s.channel_id) {
                continue;
            }
        }
        if let Some((vids, at)) = store::feed_cache_get(&s.channel_id) {
            oldest = Some(oldest.map_or(at, |o: i64| o.min(at)));
            all.extend(vids);
        }
    }
    sort_feed(&mut all);
    (all, oldest)
}

pub fn sort_feed(v: &mut Vec<VideoItem>) {
    v.sort_by(|a, b| b.published_ts.unwrap_or(0).cmp(&a.published_ts.unwrap_or(0)));
    let mut seen = std::collections::HashSet::new();
    v.retain(|x| seen.insert(x.id.clone()));
}

/// When each channel's newest video came out. Kept in memory: reading it from the saved lists
/// means parsing all of them, which the window waited for whenever the side menu changed.
static NEWEST: parking_lot::Mutex<Option<HashMap<String, i64>>> = parking_lot::Mutex::new(None);

/// Each channel's newest video, empty until [`load_newest`] is through.
pub fn newest() -> HashMap<String, i64> {
    NEWEST.lock().clone().unwrap_or_default()
}

/// Reads the saved lists once, away from the window.
pub fn load_newest() {
    std::thread::spawn(|| {
        note_newest(&cached_feed(None).0);
        store::bump_generation();
    });
}

fn note_newest(videos: &[VideoItem]) -> bool {
    let mut known = NEWEST.lock();
    let known = known.get_or_insert_default();
    let mut changed = false;
    for (id, at) in crate::ui::pages::channels::newest_videos(videos) {
        changed |= known.insert(id, at) != Some(at);
    }
    changed
}

/// New videos that a look for alerts found, in the order they came in, with a running number each:
/// an open Subscriptions page takes in what it hasn't had yet.
static FRESH: parking_lot::Mutex<(u64, Vec<(u64, VideoItem)>)> = parking_lot::Mutex::new((0, Vec::new()));
static FRESH_AT: AtomicU64 = AtomicU64::new(0);

/// A new video belongs in the feed at once, not only after the next full refresh.
pub fn add_fresh(videos: Vec<VideoItem>) {
    if videos.is_empty() {
        return;
    }
    let subs: HashMap<String, Option<String>> = store::subscriptions().into_iter().map(|s| (s.channel_id, s.avatar)).collect();
    let mut changed = false;
    let mut by_channel: HashMap<String, Vec<VideoItem>> = HashMap::new();
    let mut fresh = FRESH.lock();
    for mut v in videos {
        if fresh.1.iter().any(|(_, known)| known.id == v.id) {
            continue;
        }
        if let Some((id, avatar)) = v.channel_id.as_ref().and_then(|id| subs.get_key_value(id)) {
            if v.channel_avatar.is_none() {
                v.channel_avatar = avatar.clone();
            }
            by_channel.entry(id.clone()).or_default().push(v.clone());
        }
        fresh.0 += 1;
        let number = fresh.0;
        fresh.1.push((number, v));
    }
    let extra = fresh.1.len().saturating_sub(200);
    fresh.1.drain(..extra);
    FRESH_AT.store(fresh.0, Ordering::SeqCst);
    drop(fresh);
    for (id, list) in by_channel {
        store::feed_cache_add(&id, &list);
        let at = list.iter().filter_map(|v| v.published_ts).max().unwrap_or(0);
        let mut known = NEWEST.lock();
        let newest = known.get_or_insert_default().entry(id).or_insert(0);
        changed |= at > *newest;
        *newest = at.max(*newest);
    }
    if changed {
        store::bump_generation();
    }
}

/// What came in after number `seen`, and the number to ask with next time.
pub fn fresh_since(seen: u64) -> Option<(u64, Vec<VideoItem>)> {
    let last = FRESH_AT.load(Ordering::SeqCst);
    (last > seen).then(|| (last, FRESH.lock().1.iter().filter(|(n, _)| *n > seen).map(|(_, v)| v.clone()).collect()))
}

/// `list` with the new videos in their places, or None when it has them all.
pub fn with_fresh(list: &[VideoItem], fresh: &[VideoItem], wanted: impl Fn(&VideoItem) -> bool) -> Option<Vec<VideoItem>> {
    let mut more: Vec<VideoItem> = fresh.iter().filter(|v| wanted(v) && !list.iter().any(|known| known.id == v.id)).cloned().collect();
    if more.is_empty() {
        return None;
    }
    more.extend_from_slice(list);
    sort_feed(&mut more);
    Some(more)
}

fn fetch_channel(sub: &Subscription, full: bool, shorts: bool, live: bool) -> Option<Vec<VideoItem>> {
    let mut out: Vec<VideoItem> = Vec::new();
    let mut ok = false;
    if full {
        if let Ok(p) = innertube::channel(&sub.channel_id, Some(VIDEOS_TAB)) {
            ok = true;
            // refresh name/avatar in subscription list
            if !p.info.name.is_empty() {
                store::update_channel(&sub.channel_id, &p.info.name, p.info.avatar.as_deref());
            }
            out.extend(p.page.items.into_iter().filter_map(|i| match i {
                Item::Video(v) => Some(v),
                _ => None,
            }));
            for (tab, flag) in [(SHORTS_TAB, shorts), (LIVE_TAB, live)] {
                if flag {
                    if let Ok(t) = innertube::channel(&sub.channel_id, Some(tab)) {
                        out.extend(t.page.items.into_iter().filter_map(|i| match i {
                            Item::Video(mut v) => {
                                if v.channel_name.is_empty() {
                                    v.channel_name = sub.name.clone();
                                }
                                v.channel_id.get_or_insert(sub.channel_id.clone());
                                // shorts lack dates; place them by fetch time ordering
                                if v.published_ts.is_none() {
                                    v.published_ts = Some(crate::api::json::now() - 7 * 86400);
                                }
                                Some(v)
                            }
                            _ => None,
                        }));
                    }
                }
            }
        }
    }
    if !ok {
        if let Ok((_, vids)) = services::channel_rss(&sub.channel_id) {
            ok = true;
            out = vids;
            if !shorts {
                out.retain(|v| !v.is_short);
            }
        }
    }
    if !ok {
        return None;
    }
    for v in out.iter_mut() {
        if v.channel_name.is_empty() {
            v.channel_name = sub.name.clone();
        }
        v.channel_id.get_or_insert(sub.channel_id.clone());
        if v.channel_avatar.is_none() {
            v.channel_avatar = sub.avatar.clone();
        }
    }
    Some(out)
}

/// Channels from an imported file come without a picture: finds them, one after the other.
pub fn find_pictures() {
    static BUSY: AtomicBool = AtomicBool::new(false);
    if BUSY.swap(true, Ordering::SeqCst) {
        return;
    }
    std::thread::spawn(|| {
        let mut found = 0;
        let mut failed = 0;
        for s in crate::store::subscriptions().into_iter().filter(|s| s.avatar.is_none()) {
            match crate::api::innertube::channel_avatar(&s.channel_id) {
                Ok(Some(url)) => {
                    crate::store::set_channel_picture(&s.channel_id, &url);
                    found += 1;
                    // a few at a time, so that the side menu isn't built anew for each
                    if found % 8 == 0 {
                        crate::store::bump_generation();
                    }
                }
                Ok(None) => {}
                Err(_) => {
                    failed += 1;
                    if failed >= 3 {
                        break; // no connection: the next refresh tries again
                    }
                }
            }
        }
        if found % 8 != 0 {
            crate::store::bump_generation();
        }
        BUSY.store(false, Ordering::SeqCst);
    });
}

/// Refreshes the feed for all (or filtered) subscriptions. `progress(done, total)` is called from worker threads.
pub fn refresh(channel_filter: Option<Vec<String>>, progress: impl Fn(usize, usize) + Send + Sync + 'static) -> (Vec<VideoItem>, usize) {
    let stamp = store::content_stamp();
    find_pictures();
    let s = store::settings_snapshot();
    let full = s.feed_source != "rss";
    let (shorts, live) = (s.feed_include_shorts && !s.hide_shorts, s.feed_include_live);
    let subs: Vec<Subscription> = store::subscriptions()
        .into_iter()
        .filter(|x| channel_filter.as_ref().map(|f| f.contains(&x.channel_id)).unwrap_or(true))
        .collect();
    let total = subs.len();
    let subs = Arc::new(subs);
    let next = Arc::new(AtomicUsize::new(0));
    let done = Arc::new(AtomicUsize::new(0));
    let failed = Arc::new(AtomicUsize::new(0));
    let changed = Arc::new(AtomicBool::new(false));
    let progress = Arc::new(progress);
    let workers = crate::memory::network_workers(8).min(total);
    let mut handles = Vec::new();
    for _ in 0..workers {
        let (subs, next, done, failed, changed, progress) = (subs.clone(), next.clone(), done.clone(), failed.clone(), changed.clone(), progress.clone());
        let stamp = stamp.clone();
        handles.push(std::thread::spawn(move || {
            loop {
                let i = next.fetch_add(1, Ordering::SeqCst);
                let Some(sub) = subs.get(i) else { break };
                if store::content_stamp() != stamp { break; }
                match fetch_channel(sub, full, shorts, live) {
                    Some(v) if store::content_stamp() == stamp => {
                        store::feed_cache_put(&sub.channel_id, &v, &stamp);
                        changed.fetch_or(note_newest(&v), Ordering::SeqCst);
                        crate::notify::note_channel(&sub.channel_id, &v);
                    }
                    _ => {
                        failed.fetch_add(1, Ordering::SeqCst);
                    }
                }
                let d = done.fetch_add(1, Ordering::SeqCst) + 1;
                progress(d, total);
            }
        }));
    }
    for h in handles {
        let _ = h.join();
    }
    if store::content_stamp() != stamp {
        return (Vec::new(), total);
    }
    if changed.load(Ordering::SeqCst) {
        // the side menu can be sorted by the newest video
        store::bump_generation();
    }
    if channel_filter.is_none() && failed.load(Ordering::SeqCst) < total {
        crate::notify::checked_now();
    }
    crate::notify::flush();
    let filter = channel_filter.as_deref();
    let (feed, _) = cached_feed(filter);
    (feed, failed.load(Ordering::SeqCst))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn video(id: &str, at: i64) -> VideoItem {
        VideoItem { id: id.into(), published_ts: Some(at), channel_id: Some(format!("of-{id}")), ..Default::default() }
    }

    #[test]
    fn a_new_video_takes_its_place_in_the_feed_once() {
        let list = [video("b", 20), video("a", 10)];
        let ids = |l: Vec<VideoItem>| l.into_iter().map(|v| v.id).collect::<Vec<_>>();
        let got = with_fresh(&list, &[video("n", 30), video("m", 15), video("a", 10)], |_| true).unwrap();
        assert_eq!(ids(got.clone()), ["n", "b", "m", "a"]);
        assert!(with_fresh(&got, &[video("n", 30)], |_| true).is_none());
        // a channel that this list isn't about
        assert!(with_fresh(&list, &[video("n", 30)], |v| v.channel_id.as_deref() == Some("other")).is_none());
    }

    #[test]
    fn an_open_page_asks_only_for_what_came_in_since() {
        let start = fresh_since(0).map_or(0, |f| f.0);
        add_fresh(vec![video("fresh-1", 1)]);
        let (seen, got) = fresh_since(start).unwrap();
        assert!(got.iter().any(|v| v.id == "fresh-1"));
        // the same again is no news
        add_fresh(vec![video("fresh-1", 1)]);
        assert!(fresh_since(seen).is_none_or(|(_, more)| more.iter().all(|v| v.id != "fresh-1")));
    }
}
