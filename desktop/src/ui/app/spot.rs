//! Search, in the manner of the Mac's Spotlight: one floating bar over the dimmed page, with recent
//! searches, suggestions and the app's own places under it. The title bar only shows what was
//! searched for, and opens this.
use super::*;

/// Something the bar offers.
#[derive(Clone, PartialEq, Debug)]
pub(super) enum Find {
    Past(String),
    Words(String),
    Place(&'static str, &'static str, Route),
}

impl Find {
    fn head(&self) -> &'static str {
        match self {
            Find::Past(_) => "Recent searches",
            Find::Words(_) => "Suggestions",
            Find::Place(..) => "Go to",
        }
    }
}

fn places(shorts: bool) -> Vec<Find> {
    [
        ("Home", "house", Route::Home),
        ("Shorts", "zap", Route::Shorts(None)),
        ("Subscriptions", "tv", Route::Subscriptions),
        ("Downloads", "download", Route::Downloads),
        ("History", "history", Route::History),
        ("You", "circle-user", Route::Library),
        ("Settings", "settings", Route::Settings),
    ]
    .into_iter()
    .filter(|(name, ..)| shorts || *name != "Shorts")
    .map(|(name, icon, route)| Find::Place(name, icon, route))
    .collect()
}

/// What to show for `q`: with nothing typed the last searches and every place, else at most two
/// places whose name begins with it, then the words.
fn finds(q: &str, past: &[String], words: &[String], shorts: bool) -> Vec<Find> {
    let q = q.trim().to_lowercase();
    let mut out = Vec::new();
    let mut all = places(shorts);
    if !q.is_empty() {
        all.retain(|f| matches!(f, Find::Place(name, ..) if q.chars().count() > 1 && (name.to_lowercase().starts_with(&q) || t(name).to_lowercase().starts_with(&q))));
        all.truncate(2);
        out.append(&mut all);
    }
    out.extend(past.iter().take(if q.is_empty() { 5 } else { 3 }).cloned().map(Find::Past));
    out.extend(words.iter().filter(|w| !past.contains(w)).take(7).cloned().map(Find::Words));
    out.append(&mut all);
    out
}

impl AppView {
    pub(super) fn finds(&self, cx: &App) -> Vec<Find> {
        // while the arrows walk through the list the field shows the chosen words, but the list stays
        let q = if self.sel_suggestion.is_some() { self.asked.clone() } else { self.search.read(cx).value().to_string() };
        finds(&q, &self.history_suggestions, &self.suggestions, !store::settings_snapshot().hide_shorts)
    }

    pub(super) fn take_find(&mut self, find: Find, window: &mut Window, cx: &mut Context<Self>) {
        match find {
            Find::Past(q) | Find::Words(q) => self.submit_search(q, window, cx),
            Find::Place(_, _, route) => {
                // the name of a place is not a search that should stay in the title bar
                self.search.update(cx, |s, cx| s.set_value("", window, cx));
                self.close_spot(window, cx);
                self.go(route, window, cx);
            }
        }
    }

    pub(super) fn close_spot(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.show_suggestions = false;
        self.sel_suggestion = None;
        window.focus(&self.focus, cx);
        cx.notify();
    }

    /// The arrow keys: words also go into the field, so they can be changed before Enter.
    pub(super) fn step_find(&mut self, down: bool, window: &mut Window, cx: &mut Context<Self>) {
        let all = self.finds(cx);
        let n = all.len();
        if n == 0 {
            return;
        }
        if self.sel_suggestion.is_none() {
            self.asked = self.search.read(cx).value().to_string();
        }
        let to = match (self.sel_suggestion, down) {
            (None, true) => 0,
            (None, false) => n - 1,
            (Some(i), true) => (i + 1) % n,
            (Some(i), false) => (i + n - 1) % n,
        };
        self.sel_suggestion = Some(to);
        let text = match &all[to] {
            Find::Past(q) | Find::Words(q) => q.clone(),
            Find::Place(..) => self.asked.clone(),
        };
        if *self.search.read(cx).value() != *text {
            self.ignore_search_change = true;
            self.search.update(cx, |s, cx| s.set_value(text, window, cx));
        }
        cx.notify();
    }

    /// The capsule in the title bar.
    pub(super) fn render_search_capsule(&self, narrow: bool, cx: &mut Context<Self>) -> Div {
        let p = pal(cx);
        let asked = self.search.read(cx).value();
        let empty = asked.trim().is_empty();
        p.pane(div().flex().flex_1().h(rems(CAPSULE)).items_center().pr(rems(0.3125)).rounded_full(), false)
            .min_w_0()
            // nothing is cut off here: a cut is square, and the light of the bead is round
            .child(
                div()
                    .id("search-btn")
                    .flex()
                    .rounded_full()
                    .flex_1()
                    .min_w_0()
                    .h_full()
                    .items_center()
                    .gap_2p5()
                    .pl(rems(0.875))
                    .pr_2()
                    .cursor_pointer()
                    .hover(move |s| s.bg(p.hover))
                    .child(icon("search").size(rems(1.125)).flex_none().text_color(p.text2))
                    // a long query is cut here instead of widening the bar (#574)
                    .child(div().flex_1().min_w_0().truncate().text_sm().text_color(if empty { p.text2 } else { p.text }).child(if empty { t("Search or paste a YouTube link").into() } else { SharedString::from(asked) }))
                    .when(!narrow, |d| d.child(key_cap("Ctrl K", &p)))
                    .on_click(cx.listener(|this, _, window, cx| this.focus_search(window, cx))),
            )
            // the foot of a narrow window has it already
            .when(!narrow, |d| d.child(liquid::voice_bead("voice-btn", 2., cx).on_click(|_, window, cx| window.defer(cx, open_voice))))
    }

    /// The bar itself and what it offers.
    pub(super) fn render_spot(&mut self, window: &mut Window, cx: &mut Context<Self>) -> Option<AnyElement> {
        if !self.show_suggestions {
            return None;
        }
        let p = pal(cx);
        let all = self.finds(cx);
        let sel = self.sel_suggestion;
        let vp = window.viewport_size();
        let mut rows: Vec<AnyElement> = Vec::new();
        let mut tiles: Vec<AnyElement> = Vec::new();
        let heading = |text: &'static str| div().px_4().pt_3().pb_1().text_xs().font_weight(FontWeight::SEMIBOLD).text_color(p.text2).child(t(text)).into_any_element();
        let mut under = "";
        let blank = self.asks_nothing(cx);
        for (i, find) in all.into_iter().enumerate() {
            let on = sel == Some(i);
            let take = find.clone();
            let head = find.head();
            // the places stand side by side while nothing is typed
            let tile = matches!(find, Find::Place(..)) && blank;
            if !tile && head != under {
                under = head;
                rows.push(heading(head));
            }
            let (icon_name, text): (&'static str, SharedString) = match &find {
                Find::Past(q) => ("history", q.clone().into()),
                Find::Words(q) => ("search", q.clone().into()),
                Find::Place(name, icon, _) => (*icon, t(name).into()),
            };
            let base = div()
                .id(SharedString::from(format!("find-{i}")))
                .cursor_pointer()
                .rounded(px(liquid::LENS_RADIUS))
                .map(|d| if on { p.lens(d) } else { d.hover(move |s| s.bg(p.hover)) })
                .on_mouse_down(MouseButton::Left, cx.listener(move |this, _, window, cx| this.take_find(take.clone(), window, cx)));
            if tile {
                tiles.push(
                    base.flex()
                        .flex_col()
                        .flex_1()
                        .min_w_0()
                        .items_center()
                        .gap_1p5()
                        .px_1()
                        .py_2p5()
                        .child(icon(icon_name).size(rems(1.375)).text_color(if on { p.tint } else { p.text }))
                        .child(div().w_full().truncate().text_center().text_xs().font_weight(FontWeight::MEDIUM).text_color(p.text).child(text))
                        .into_any_element(),
                );
                continue;
            }
            let past = if let Find::Past(q) = &find { Some(q.clone()) } else { None };
            rows.push(
                base.flex()
                    .flex_none()
                    .items_center()
                    .gap_3()
                    .h(rems(2.75))
                    .mx_2()
                    .px_3()
                    .child(icon(icon_name).size(rems(1.125)).flex_none().text_color(if on { p.tint } else { p.text2 }))
                    // one line, cut with "…", so long queries stay inside the list (#574)
                    .child(div().flex_1().min_w_0().truncate().text_color(p.text).font_weight(FontWeight::MEDIUM).child(text))
                    .when(on, |d| d.child(key_cap("↵", &p)))
                    .when_some(past, |d, q| {
                        d.child(
                            icon_button(SharedString::from(format!("find-x-{i}")), "x", cx)
                                .size(rems(1.75))
                                .tooltip(|window, cx| gpui_kit::component::tooltip::Tooltip::new(t("Remove")).build(window, cx))
                                .on_mouse_down(MouseButton::Left, cx.listener(move |this, _, _, cx| {
                                    cx.stop_propagation();
                                    store::search_history_remove(&q);
                                    this.sel_suggestion = None;
                                    let q = this.search.read(cx).value().to_string();
                                    this.update_suggestions(q, cx);
                                })),
                        )
                    })
                    .into_any_element(),
            );
        }
        let line = || liquid::groove(&p).mx_4();
        let more = !rows.is_empty();
        let bar = div()
            .flex()
            .flex_none()
            .items_center()
            .gap_2()
            .h(rems(4.))
            .pl(rems(1.25))
            .pr(rems(0.75))
            .child(icon("search").size(rems(1.5)).flex_none().text_color(p.text2))
            .child(div().flex_1().min_w_0().overflow_hidden().child(Input::new(&self.search).appearance(false).cleanable(true).text_size(rems(1.3125))))
            .child(liquid::voice_bead("spot-voice", 2.5, cx).on_mouse_down(MouseButton::Left, cx.listener(|this, _, window, cx| {
                this.close_spot(window, cx);
                window.defer(cx, open_voice);
            })));
        let pane = p
            .denser(p.float(div()))
            .id("spotlight")
            .occlude()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(700.))
            .max_h(vp.height * 0.74)
            .rounded(px(liquid::PANE_RADIUS))
            .overflow_hidden()
            .child(bar)
            .when(more, |d| d.child(line()).child(div().id("spot-list").flex().flex_col().flex_1().min_h_0().overflow_y_scroll().pb_2().children(rows)))
            .when(!tiles.is_empty() && vp.height >= px(420.), |d| d.child(line()).child(div().flex().flex_none().gap_1().p_2().children(tiles)))
            // the pointer never takes the focus out of the field
            .on_mouse_down(MouseButton::Left, |_, window, _| window.prevent_default());
        Some(
            deferred(
                div()
                    .id("spot-scrim")
                    .absolute()
                    .inset_0()
                    .occlude()
                    .flex()
                    .justify_center()
                    .items_start()
                    .px_4()
                    .pt(vp.height * if vp.height < px(560.) { 0.05 } else { 0.14 })
                    .on_mouse_down(MouseButton::Left, cx.listener(|this, _, window, cx| this.close_spot(window, cx)))
                    .child(div().w_full().flex().justify_center().relative().child(pane).with_animation(
                        "spot-in",
                        Animation::new(std::time::Duration::from_millis(240)).with_easing(ease_out_quint()),
                        |d, k| d.opacity(k).top(px(-14. * (1. - k))),
                    ))
                    .with_animation("spot-dim", Animation::new(std::time::Duration::from_millis(180)), {
                        let dark = p.dark;
                        move |d, k| d.bg(black().opacity(if dark { 0.56 } else { 0.30 } * k))
                    }),
            )
            .with_priority(4)
            .into_any_element(),
        )
    }

    fn asks_nothing(&self, cx: &App) -> bool {
        if self.sel_suggestion.is_some() { self.asked.trim().is_empty() } else { self.search.read(cx).value().trim().is_empty() }
    }
}

/// A key drawn as a small key.
fn key_cap(text: &'static str, p: &Pal) -> Div {
    div().flex_none().px_1p5().py_0p5().rounded(px(6.)).border_1().border_color(p.border).text_size(px(11.)).text_color(p.text2).child(text)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::prelude::v1::test;

    fn list(words: &[&str]) -> Vec<String> {
        words.iter().map(|w| w.to_string()).collect()
    }

    #[test]
    fn nothing_typed_shows_the_past_and_every_place() {
        let all = finds("", &list(&["a", "b"]), &[], true);
        assert_eq!(all[..2], [Find::Past("a".into()), Find::Past("b".into())]);
        assert_eq!(all.len(), 9);
        assert_eq!(finds("", &[], &[], false).len(), 6);
    }

    #[test]
    fn places_are_found_by_name_and_words_never_come_twice() {
        let all = finds("sett", &list(&["settlers"]), &list(&["settlers", "settle"]), true);
        assert!(matches!(all[0], Find::Place("Settings", ..)));
        assert_eq!(all[1..], [Find::Past("settlers".into()), Find::Words("settle".into())]);
        // one letter is not a name yet
        assert!(finds("s", &[], &[], true).is_empty());
    }
}
