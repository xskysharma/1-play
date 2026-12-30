use crate::downloads::{Downloads, GRAPH_POINTS, Job, JobStatus};
use crate::i18n::{t, tf};
use crate::store;
use crate::ui::app::{Route, navigate};
use crate::ui::widgets::*;
use crate::ui::*;
use gpui_kit::component::input::{Input, InputEvent, InputState};

#[derive(Clone, Copy, PartialEq)]
enum Kind {
    All,
    Videos,
    Audio,
}

#[derive(Clone, Copy, PartialEq)]
enum Order {
    Newest,
    Largest,
    Name,
}

pub struct DownloadsPage {
    snapshot: Vec<Job>,
    retrying: bool,
    scroll: ScrollHandle,
    kind: Kind,
    order: Order,
    search: Entity<InputState>,
    _sub: Subscription,
}

impl DownloadsPage {
    pub fn new(window: &mut Window, cx: &mut Context<Self>) -> Self {
        let search = cx.new(|cx| InputState::new(window, cx).placeholder(t("Search downloads")));
        let _sub = cx.subscribe_in(&search, window, |_, _, ev: &InputEvent, _, cx| {
            if matches!(ev, InputEvent::Change) {
                cx.notify();
            }
        });
        Self { snapshot: Vec::new(), retrying: false, scroll: ScrollHandle::new(), kind: Kind::All, order: Order::Newest, search, _sub }
    }

    /// The jobs the search, the chips and the order leave, in the order they show in.
    fn shown<'a>(jobs: &'a [Job], kind: Kind, order: Order, query: &str) -> Vec<&'a Job> {
        let q = query.trim().to_lowercase();
        let mut list: Vec<&Job> = jobs
            .iter()
            .rev()
            .filter(|j| match kind {
                Kind::All => true,
                Kind::Videos => !j.is_audio(),
                Kind::Audio => j.is_audio(),
            })
            .filter(|j| q.is_empty() || j.video.title.to_lowercase().contains(&q) || j.video.channel_name.to_lowercase().contains(&q))
            .collect();
        match order {
            Order::Newest => {}
            Order::Largest => list.sort_by_key(|j| std::cmp::Reverse(j.bytes)),
            Order::Name => list.sort_by_cached_key(|j| j.video.title.to_lowercase()),
        }
        list
    }
}

/// "1.4 GB", with the decimals a glance needs.
pub(crate) fn size_label(bytes: u64) -> String {
    let b = bytes as f64;
    if b >= 1e9 {
        format!("{:.1} GB", b / 1e9)
    } else if b >= 1e6 {
        format!("{:.0} MB", b / 1e6)
    } else {
        format!("{:.0} KB", b / 1e3)
    }
}

pub(crate) fn rate_label(bytes_per_second: f64) -> String {
    if !bytes_per_second.is_finite() || bytes_per_second <= 0. {
        return "0 KB/s".to_string();
    }
    if bytes_per_second < 1e3 { format!("{:.0} B/s", bytes_per_second) }
    else if bytes_per_second < 1e6 { format!("{:.1} KB/s", bytes_per_second / 1e3) }
    else { format!("{:.1} MB/s", bytes_per_second / 1e6) }
}


/// Keep invalid or missing totals out of layout. A queued job has no filled portion.
fn fraction(value: f32) -> f32 {
    if value.is_finite() { value.clamp(0., 1.) } else { 0. }
}

/// Shared by the manager and compact download surfaces. Only progress events
/// change this element, so an idle transfer needs no animation or repaint timer.
pub(crate) fn progress_bar(progress: f32, paused: bool, cx: &App) -> Div {
    let p = pal(cx);
    let value = fraction(progress);
    div()
        .w_full()
        .h(px(6.))
        .flex_none()
        .rounded_full()
        .overflow_hidden()
        .bg(p.text.opacity(if p.dark { 0.14 } else { 0.10 }))
        .when(value > 0., |track| {
            track.child(
                div()
                    .w(relative(value))
                    .h_full()
                    .rounded_full()
                    .overflow_hidden()
                    .map(|fill| if paused { fill.bg(p.text3) } else { fill.bg(p.sheen()) })
                    .when(!paused, |fill| {
                        fill.child(div().w_full().h(px(2.)).bg(Hsla::from(rgb(0xffffff)).opacity(0.24)))
                    }),
            )
        })
}

/// The backend's phase text can say "Audio, 5%" when the whole file is
/// already over 90% complete. Use the same overall value as the meter.
pub(crate) fn transfer_label(j: &Job) -> String {
    let value = fraction(j.progress);
    let percent = (value * 100.).floor() as u32;
    match j.status {
        JobStatus::Queued => return t("Queued").to_string(),
        JobStatus::Paused if value == 0. => return t("Paused").to_string(),
        JobStatus::Paused => return format!("{} {percent}%", t("Paused")),
        JobStatus::Running => {}
        _ => return j.detail.clone(),
    }
    if j.detail == t("Finishing…") || value == 1. {
        return t("Finishing…").to_string();
    }
    if value == 0. && !j.detail.contains('%') {
        return if j.detail.is_empty() { t("Starting…").to_string() } else { j.detail.clone() };
    }
    if j.speed.is_finite() && j.speed > 0. {
        let speed = rate_label(j.speed);
        if j.bytes > 0 {
            let seconds = (j.bytes as f64 * (1. - value as f64) / j.speed).ceil();
            if seconds.is_finite() && seconds <= u32::MAX as f64 {
                let remaining = crate::api::json::format_duration(seconds as u64);
                return tf!("{0}{1}%, {2}, {3} left", "", percent, speed, remaining);
            }
        }
        return format!("{percent}%  \u{00b7}  {speed}");
    }
    if !j.detail.is_empty() && !j.detail.contains('%') {
        return format!("{percent}%  \u{00b7}  {}", j.detail);
    }
    format!("{percent}%")
}

/// The big card on top: how much is saved, the folder, and the speed while something runs.
fn hero(jobs: &[Job], graph: &[f64], dir: String, cx: &App) -> Div {
    let p = pal(cx);
    let done: Vec<&Job> = jobs.iter().filter(|j| matches!(j.status, JobStatus::Done(_))).collect();
    let sum = |audio: bool| done.iter().filter(|j| j.is_audio() == audio).map(|j| j.bytes).sum::<u64>();
    let (video, audio) = (sum(false), sum(true));
    let speed: f64 = jobs.iter().filter(|j| j.status == JobStatus::Running && j.speed.is_finite() && j.speed > 0.).map(|j| j.speed).sum();
    let top = graph.iter().copied().filter(|n| n.is_finite()).fold(1., f64::max);
    let legend = |color: Hsla, label: &str, n: u64| {
        div()
            .flex()
            .items_center()
            .gap_2()
            .text_xs()
            .text_color(p.text2)
            .child(div().size(px(9.)).rounded_full().bg(color))
            .child(t(label).to_string())
            .child(div().text_color(p.text).font_weight(FontWeight::SEMIBOLD).child(size_label(n)))
    };
    let whole = (video + audio).max(1) as f32;
    div()
        .flex()
        .flex_col()
        .gap_3()
        .p_4()
        .rounded_2xl()
        .bg(if p.light > 0. { p.wash(if p.dark { 0.14 } else { 0.08 }) } else { p.surface2.into() })
        .border_1()
        .border_color(p.rim())
        .child(
            div()
                .flex()
                .items_center()
                .gap_3()
                .flex_wrap()
                .child(liquid::navigation_chrome(div().flex().flex_none().items_center().justify_center().size(rems(3.25)), store::settings_snapshot().glass_theme, p.dark)
                    .rounded(rems(1.125)).child(icon("download").size(rems(1.6)).text_color(liquid::navigation_ink(p.dark))))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w_0()
                        .child(div().text_3xl().font_weight(FontWeight::EXTRA_BOLD).text_color(p.text).child(if video + audio > 0 { size_label(video + audio) } else { t("Nothing saved yet").to_string() }))
                        .child(div().text_sm().text_color(p.text2).child(if done.is_empty() { t("Videos and music you save stay on this computer").to_string() } else if done.len() == 1 { t("1 file on this computer").to_string() } else { tf!("{0} files on this computer", done.len()) })),
                )
                .when(!graph.is_empty() && jobs.iter().any(|j| j.status == JobStatus::Running), |d| {
                    d.child(
                        div()
                            .flex()
                            .flex_col()
                            .items_end()
                            .gap_1()
                            .child(div().text_xl().font_weight(FontWeight::BOLD).text_color(p.text).child(rate_label(speed)))
                            .child(
                                div().flex().items_end().justify_end().gap(px(2.)).h(px(46.)).w(px(GRAPH_POINTS as f32 * 5.)).children(graph.iter().map(|v| {
                                    let h = fraction((*v / top) as f32);
                                    div().w(px(3.)).h(px(3. + 43. * h)).rounded_full().bg(linear_gradient(0., linear_color_stop(p.accent2, 0.), linear_color_stop(p.accent, 1.)))
                                })),
                            ),
                    )
                }),
        )
        .when(video + audio > 0, |d| {
            d.child(
                div()
                    .flex()
                    .gap(px(3.))
                    .h(px(6.))
                    .w_full()
                    .rounded_full()
                    .overflow_hidden()
                    .when(video > 0, |d| d.child(div().h_full().w(relative(video as f32 / whole)).rounded_full().bg(p.accent)))
                    .when(audio > 0, |d| d.child(div().h_full().w(relative(audio as f32 / whole)).rounded_full().bg(p.accent2))),
            )
            .child(div().flex().gap_6().child(legend(p.accent, "Videos", video)).child(legend(p.accent2, "Audio", audio)))
        })
        .child(
            div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap_2()
                .child(icon("folder-open").size_5().text_color(p.text2))
                .child(selectable_text("dl-dir-info", if dir.is_empty() { t("The first download asks where to save").to_string() } else { dir }).flex_1().min_w(px(160.)).text_sm().text_color(p.text).truncate())
                .child(pill("dl-change", Some("folder-cog"), "Change folder", cx).on_click(|_, _, cx| {
                    let rx = cx.prompt_for_paths(PathPromptOptions { files: false, directories: true, multiple: false, prompt: Some(t("Save downloads here").into()) });
                    cx.spawn(async move |cx| {
                        if let Ok(Ok(Some(paths))) = rx.await {
                            if let Some(d) = paths.into_iter().next() {
                                store::update_settings(|s| {
                                    s.download_dir = d.to_string_lossy().into_owned();
                                    s.download_dir_chosen = true;
                                });
                                let _ = cx.update(|cx| cx.refresh_windows());
                            }
                        }
                    })
                    .detach();
                }))
                .child(pill("dl-folder", Some("folder-open"), "Open folder", cx).on_click(|_, _, cx| crate::ui::open_download_folder(cx))),
        )
}

/// Plays the saved file in the app, with no need for a connection.
fn play(id: &str, window: &mut Window, cx: &mut App) {
    crate::downloads::prefer_saved(id);
    navigate(Route::Watch { id: id.to_string(), playlist: None, start: None }, window, cx);
}

fn job_card(j: &Job, cx: &App) -> Div {
    let p = pal(cx);
    let id = j.id;
    let vid = j.video.id.clone();
    let radius = rems(1.125 * thumbnail_corner_scale());
    let running = matches!(j.status, JobStatus::Running | JobStatus::Queued);
    let paused = j.status == JobStatus::Paused;
    let (status, color): (String, Hsla) = match &j.status {
        JobStatus::Queued => (t("Queued").into(), p.text2),
        JobStatus::Running => (transfer_label(j), p.text),
        JobStatus::Paused => (transfer_label(j), p.text2),
        JobStatus::Done(path) => (path.clone(), p.text3),
        JobStatus::Failed(e) => (tf!("Failed: {0}", e), rgb(if p.dark { 0xff7a72 } else { 0xc62828 }).into()),
        JobStatus::Cancelled => (t("Cancelled").into(), p.text3),
    };
    let done_path = if let JobStatus::Done(path) = &j.status { Some(path.clone()) } else { None };
    let quality = if j.is_audio() { t("Audio").to_string() } else { crate::downloads::FORMATS.iter().find(|(f, ..)| *f == j.format).map_or(j.format.clone(), |(_, label, _)| t(label).to_string()) };
    let facts = [j.video.channel_name.clone(), quality, if j.bytes > 0 { size_label(j.bytes) } else { String::new() }].into_iter().filter(|s| !s.is_empty()).collect::<Vec<_>>().join("  •  ");
    div()
        .flex()
        .items_center()
        .gap_4()
        .p_3()
        .rounded_2xl()
        .border_1()
        .border_color(if running { p.accent.opacity(0.42) } else { p.rim() })
        .map(|d| if running { p.relief(d).bg(p.wash(0.14)) } else { p.relief(d) })
        .child(
            div()
                .id(SharedString::from(format!("dlt-{id}")))
                .flex_none()
                .w(px(144.))
                .h(px(81.))
                .relative()
                .group("card")
                .overflow_hidden()
                .cursor_pointer()
                .on_click(move |_, window, cx| play(&vid, window, cx))
                .child(img(SharedString::from(j.video.thumbnail.clone())).size_full().aspect_ratio(16. / 9.).rounded(radius).object_fit(ObjectFit::Cover))
                .child(liquid::rim(radius, Some("card".into()), cx)),
        )
        .child(
            div()
                .flex()
                .flex_col()
                .flex_1()
                .min_w_0()
                .gap_1p5()
                .child(selectable_text(SharedString::from(format!("dl-title-{id}")), j.video.title.clone()).text_base().font_weight(FontWeight::SEMIBOLD).text_color(p.text).truncate())
                .child(selectable_text(SharedString::from(format!("dl-meta-{id}")), facts).text_xs().text_color(p.text2).truncate())
                .when(running || paused, |d| {
                    d.child(progress_bar(j.progress, paused, cx).mt_1())
                })
                .child(
                    selectable_text(SharedString::from(format!("dl-status-{id}")), status)
                        .text_xs()
                        .text_color(color)
                        .when(running || paused, |d| d.font_weight(FontWeight::SEMIBOLD))
                        .truncate(),
                ),
        )
        .when(running, |d| {
            d.child(tip(download_control(p.dark, SharedString::from(format!("dlp-{id}")), "pause"), "Pause").on_click(move |_, _, cx| crate::downloads::pause(id, cx)))
                .child(tip(download_control(p.dark, SharedString::from(format!("dlc-{id}")), "x"), "Cancel").on_click(move |_, _, cx| crate::downloads::cancel(id, cx)))
        })
        .when(paused || matches!(j.status, JobStatus::Failed(_) | JobStatus::Cancelled), |d| {
            d.child(
                pill(SharedString::from(format!("dla-{id}")), Some(if paused { "play" } else { "rotate-cw" }), if paused { "Resume" } else { "Try again" }, cx)
                    .on_click(move |_, _, cx| crate::downloads::resume(id, cx)),
            )
        })
        .when_some(done_path, |d, path| {
            let (p2, vid) = (path.clone(), j.video.id.clone());
            // sound and transcripts open in the system's own app; a video plays right here
            let here = !j.is_audio() && !crate::downloads::TRANSCRIPTS.iter().any(|(f, _)| *f == j.format);
            let file = path.clone();
            d.child(pill(SharedString::from(format!("dlo-{id}")), Some("play"), if here { "Play" } else { "Open" }, cx).on_click(move |_, window, cx| {
                if here && std::path::Path::new(&file).is_file() { play(&vid, window, cx) } else { crate::downloads::open_file(&file, cx) }
            }))
                .when(here, |d| d.child(tip(download_control(p.dark, SharedString::from(format!("dle-{id}")), "external-link"), "Open in another player").on_click(move |_, _, cx| crate::downloads::open_file(&path, cx))))
                .child(tip(download_control(p.dark, SharedString::from(format!("dlf-{id}")), "folder-open"), "Show in folder").on_click(move |_, _, cx| crate::ui::app::reveal_in_folder(&p2, cx)))
                .child(tip(download_control(p.dark, SharedString::from(format!("dld-{id}")), "trash-2"), "Delete file").on_click(move |_, _, cx| crate::downloads::delete_file(id, cx)))
        })
        .when(!running, |d| d.child(tip(download_control(p.dark, SharedString::from(format!("dlr-{id}")), "x"), "Remove from the list").on_click(move |_, _, cx| crate::downloads::remove(id, cx))))
}

// Adaptive compact controls use the page's glass setting; navigation glass is
// independent. Existing tooltips and callbacks are attached by the callers.
fn download_control(dark: bool, id: impl Into<ElementId>, name: &str) -> Stateful<Div> {
    let ink = liquid::navigation_ink(dark);
    // A standalone glass button needs only a border hover state. Do not use
    // navigation_button's group hover tint here: replacing a gradient would
    // erase its contrast and setting a second hover panics in GPUI debug builds.
    liquid::navigation_chrome(div().id(id.into()).flex().flex_none().items_center().justify_center()
        .size_10().cursor_pointer(), store::settings_snapshot().glass_theme, dark)
        .hover(move |s| s.border_color(ink.opacity(0.24))).active(move |s| s.border_color(ink.opacity(0.45)))
        .child(icon(name).text_color(ink))
}

fn tip(button: Stateful<Div>, text: &'static str) -> Stateful<Div> {
    button.tooltip(move |window, cx| component::tooltip::Tooltip::new(t(text)).build(window, cx))
}

impl Render for DownloadsPage {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let p = pal(cx);
        // read, not `default_global` (that counts as a change and redrew the
        // window on every frame while this page was open)
        let graph = cx.try_global::<Downloads>().map(|d| d.graph.iter().copied().collect::<Vec<_>>()).unwrap_or_default();
        let snapshot = cx.try_global::<Downloads>().and_then(|d| d.jobs.try_lock().map(|jobs| jobs.clone()));
        if let Some(jobs) = snapshot {
            self.snapshot = jobs;
        } else if !self.retrying && cx.try_global::<Downloads>().is_some() {
            self.retrying = true;
            cx.spawn(async move |this, cx| {
                cx.background_executor().timer(std::time::Duration::from_millis(100)).await;
                let _ = this.update(cx, |this, cx| { this.retrying = false; cx.notify(); });
            }).detach();
        }
        let jobs = &self.snapshot;
        let dir = store::settings_snapshot().download_dir.clone();
        let ytdlp = crate::downloads::ytdlp_there();
        let list = Self::shown(jobs, self.kind, self.order, &self.search.read(cx).value());
        let is = |f: fn(&JobStatus) -> bool| list.iter().copied().filter(|j| f(&j.status)).collect::<Vec<_>>();
        let active = is(|s| matches!(s, JobStatus::Queued | JobStatus::Running | JobStatus::Paused));
        let failed = is(|s| matches!(s, JobStatus::Failed(_) | JobStatus::Cancelled));
        let done = is(|s| matches!(s, JobStatus::Done(_)));
        let any_running = active.iter().any(|j| j.status != JobStatus::Paused);
        let any_paused = active.iter().any(|j| j.status == JobStatus::Paused);

        let heading = |title: &str, n: usize| {
            div()
                .flex()
                .items_center()
                .gap_2()
                .pt_2()
                .child(div().text_lg().font_weight(FontWeight::BOLD).text_color(p.text).child(t(title).to_string()))
                .child(div().px_2().rounded_full().bg(p.chip).text_xs().text_color(p.text2).child(n.to_string()))
                .child(div().flex_1())
        };
        let kind_chip = |id: &'static str, label: &'static str, k: Kind, cx: &mut Context<Self>| {
            chip(id, t(label), self.kind == k, cx).on_click(cx.listener(move |this, _, _, cx| {
                this.kind = k;
                cx.notify();
            }))
        };
        let (order_icon, order_label) = match self.order {
            Order::Newest => ("clock", "Newest first"),
            Order::Largest => ("hard-drive", "Largest first"),
            Order::Name => ("arrow-down-a-z", "By name"),
        };
        let bar = div()
            .p_2()
            .rounded_2xl()
            .border_1()
            .border_color(p.rim())
            .bg(p.surface)
            .flex()
            .flex_wrap()
            .items_center()
            .gap_2()
            .child(kind_chip("dl-all", "All", Kind::All, cx))
            .child(kind_chip("dl-videos", "Videos", Kind::Videos, cx))
            .child(kind_chip("dl-audio", "Audio", Kind::Audio, cx))
            .child(pill("dl-order", Some(order_icon), order_label, cx).on_click(cx.listener(|this, _, _, cx| {
                this.order = match this.order {
                    Order::Newest => Order::Largest,
                    Order::Largest => Order::Name,
                    Order::Name => Order::Newest,
                };
                cx.notify();
            })))
            .child(
                div()
                    .flex()
                    .flex_1()
                    .min_w(px(180.))
                    .items_center()
                    .gap_2()
                    .px_3()
                    .h_9()
                    .rounded_full()
                    .border_1()
                    .border_color(p.border)
                    .bg(p.surface)
                    .child(icon("search").size_4().text_color(p.text2))
                    .child(div().flex_1().min_w_0().child(Input::new(&self.search).appearance(false).cleanable(true))),
            );

        let mut body = div().flex().flex_col().gap_3();
        if !active.is_empty() {
            body = body.child(
                heading("In progress", active.len())
                    .when(any_running, |d| d.child(pill("dl-pause-all", Some("pause"), "Pause all", cx).on_click(|_, _, cx| crate::downloads::pause_all(cx))))
                    .when(any_paused, |d| d.child(pill("dl-resume-all", Some("play"), "Resume all", cx).on_click(|_, _, cx| crate::downloads::resume_all(cx)))),
            );
            body = body.children(active.iter().map(|j| job_card(j, cx)));
        }
        if !failed.is_empty() {
            body = body.child(heading("Couldn't finish", failed.len())).children(failed.iter().map(|j| job_card(j, cx)));
        }
        if !done.is_empty() {
            body = body
                .child(heading("Saved", done.len()).child(pill("dl-clear", Some("list-x"), "Clear list", cx).on_click(|_, _, cx| crate::downloads::clear_history(cx))))
                .children(done.iter().map(|j| job_card(j, cx)));
        }
        if jobs.is_empty() {
            body = body.child(empty_state("download", "No downloads yet", t("Choose Download below a video or paste a link above. Saved videos play offline."), cx));
        } else if list.is_empty() {
            body = body.child(empty_state("search", "Nothing matches", "", cx));
        }
        page_scroll("dl-scroll", &self.scroll).child(
            div().flex().justify_center().px_6().pt_6().pb_24().child(
                div()
                    .w_full()
                    .max_w(px(1040.))
                    .flex()
                    .flex_col()
                    .gap_4()
                    .child(div().flex().flex_wrap().gap_2().items_center().justify_between()
                        .child(div().flex().gap_3().items_center()
                            .child(div().size(px(42.)).rounded(px(12.)).flex().items_center().justify_center()
                                .bg(linear_gradient(180., linear_color_stop(rgb(0x465565), 0.), linear_color_stop(rgb(0x20242b), 1.)))
                                .child(icon("download").size_6().text_color(white())))
                            .child(section_title(t("Downloads"), cx).text_2xl()))
                        .child(pill("download-link", Some("link"), "Download from link", cx)
                            .on_click(|_, window, cx| crate::ui::app::prompt_text("Download from link", "Public HTTPS video link", window, cx, |input, window, cx| {
                                let Some(link) = crate::downloads::public_video_link(&input) else {
                                    toast(cx, "Enter a public HTTPS video link without credentials.");
                                    return;
                                };
                                let video = match crate::ui::app::route_from_link(&link) {
                                    Some(Route::Watch { id, .. }) | Some(Route::Shorts(Some(id))) =>
                                        crate::api::types::VideoItem { thumbnail: crate::api::innertube::default_thumb(&id), id, title: "YouTube video".into(), ..Default::default() },
                                    _ => crate::api::types::VideoItem { title: url::Url::parse(&link).ok().and_then(|u| u.domain().map(str::to_owned)).unwrap_or_default(), id: link, ..Default::default() },
                                };
                                window.defer(cx, move |window, cx| crate::ui::app::open_download_dialog(video, window, cx));
                            }))))
                    .child(hero(&jobs, &graph, dir, cx))
                    .when(!ytdlp, |d| d.child(div().text_sm().text_color(p.text2).child(t("Without yt-dlp only 360p or audio can be saved. The first larger download offers to get it."))))
                    .when(!jobs.is_empty(), |d| d.child(bar))
                    .child(body),
            ),
        )
    }
}

#[cfg(test)]
mod tests {
    use super::{DownloadsPage, Job, JobStatus, Kind, Order, size_label};

    #[test]
    fn slow_downloads_are_distinct_from_idle() {
        assert_eq!(super::rate_label(0.), "0 KB/s");
        assert_eq!(super::rate_label(400.), "400 B/s");
        assert_eq!(super::rate_label(12800.), "12.8 KB/s");
        assert_eq!(super::rate_label(2200000.), "2.2 MB/s");
    }

    fn job(id: u64, title: &str, format: &str, bytes: u64) -> Job {
        Job {
            id,
            video: crate::api::types::VideoItem { id: id.to_string(), title: title.into(), ..Default::default() },
            format: format.into(),
            status: JobStatus::Paused,
            progress: 0.,
            detail: String::new(),
            speed: 0.,
            bytes,
            cancel: Default::default(),
            pause: Default::default(),
        }
    }


    #[test]
    fn meters_clamp_missing_or_invalid_totals() {
        assert_eq!(super::fraction(f32::NAN), 0.);
        assert_eq!(super::fraction(f32::INFINITY), 0.);
        assert_eq!(super::fraction(-0.1), 0.);
        assert_eq!(super::fraction(0.625), 0.625);
        assert_eq!(super::fraction(1.1), 1.);
    }

    #[test]
    fn the_label_tracks_the_whole_job_across_phases() {
        let mut j = job(1, "One", "1080", 0);
        j.status = JobStatus::Running;
        j.progress = 0.925;
        j.detail = "Audio, 25%".into();
        assert_eq!(super::transfer_label(&j), "92%");
        j.progress = 0.;
        j.detail = "4.2 MB".into();
        assert_eq!(super::transfer_label(&j), "4.2 MB");
    }

    #[test]
    fn the_list_can_be_filtered_searched_and_ordered() {
        let jobs = [job(1, "Beta", "1080", 5), job(2, "alpha", "audio", 9), job(3, "Gamma", "mp4", 7)];
        let ids = |k, o, q: &str| DownloadsPage::shown(&jobs, k, o, q).iter().map(|j| j.id).collect::<Vec<_>>();
        assert_eq!(ids(Kind::All, Order::Newest, ""), [3, 2, 1]);
        assert_eq!(ids(Kind::All, Order::Largest, ""), [2, 3, 1]);
        assert_eq!(ids(Kind::All, Order::Name, ""), [2, 1, 3]);
        assert_eq!(ids(Kind::Videos, Order::Newest, ""), [3, 1]);
        assert_eq!(ids(Kind::Audio, Order::Newest, ""), [2]);
        assert_eq!(ids(Kind::All, Order::Newest, " ALPHA "), [2]);
        assert_eq!(size_label(1_400_000_000), "1.4 GB");
    }
}
