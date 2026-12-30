//! The one place for the look of the app's glass: its colours, radii, rims and the marks on it.
//! GPUI has no blur behind an element, so a pane that lies over a page is denser than one that
//! stands on the window's own backdrop.
use super::*;

/// Panes that hold a whole part of the window: the sidebar, dialogs.
pub const PANE_RADIUS: f32 = 20.;
/// Cards on a page, and lists that open over it.
pub const CARD_RADIUS: f32 = 22.;
/// What is chosen inside a pane.
pub const LENS_RADIUS: f32 = 12.;
/// Free space around a floating pane.
pub const GAP: f32 = 10.;
/// Height of the bar at the foot of a narrow window, as on the phone.
pub const BAR_HEIGHT: f32 = 52.;

/// Contrast of two solid colours, from 1 to 21.
pub fn contrast(a: Hsla, b: Hsla) -> f32 {
    let (a, b) = (luminance(a) + 0.05, luminance(b) + 0.05);
    a.max(b) / a.min(b)
}

/// `top` painted over `under`; unlike `Hsla::blend`, both may be see-through.
pub fn over(top: Hsla, under: Hsla) -> Hsla {
    let (t, u) = (Rgba::from(top), Rgba::from(under));
    let a = t.a + u.a * (1. - t.a);
    if a <= 0. {
        return hsla(0., 0., 0., 0.);
    }
    let mix = |t_: f32, u_: f32| (t_ * t.a + u_ * u.a * (1. - t.a)) / a;
    Rgba { r: mix(t.r, u.r), g: mix(t.g, u.g), b: mix(t.b, u.b), a }.into()
}

/// `c`, moved towards white or black just until it can be read on every one of `grounds`.
pub fn readable(c: Hsla, grounds: &[Hsla], towards: Hsla) -> Hsla {
    distinct(c, grounds, towards, 4.6)
}

fn distinct(c: Hsla, grounds: &[Hsla], towards: Hsla, least: f32) -> Hsla {
    let mut out = c;
    for _ in 0..80 {
        if grounds.iter().all(|g| contrast(out, *g) >= least) {
            break;
        }
        out = over(towards.opacity(0.04), out);
    }
    out
}

/// The brightest grey (in the dark theme) or the darkest (in the light one) that the picture
/// behind the sidebar's glass may have, so that every text on it stays readable.
pub fn glass_limit(dark: bool) -> Hsla {
    hsla(0., 0., if dark { 0.36 } else { 0.68 }, 1.)
}

/// A colour of that picture, brought within the limit.
pub fn within_glass([mut r, mut g, mut b]: [f32; 3], dark: bool) -> [f32; 3] {
    let limit = luminance(glass_limit(dark));
    for _ in 0..80 {
        let l = luminance(Rgba { r, g, b, a: 1. }.into());
        if if dark { l <= limit } else { l >= limit } {
            break;
        }
        let step = |v: f32| if dark { v * 0.95 } else { v + (1. - v) * 0.05 };
        (r, g, b) = (step(r), step(g), step(b));
    }
    [r, g, b]
}

/// How much of the glass's own colour lies over the picture.
pub fn veil_strength(look: &str) -> f32 {
    match look {
        "clear" => VEIL_CLEAR,
        "solid" => 0.91,
        _ => 0.72,
    }
}
const VEIL_CLEAR: f32 = 0.54;

fn edge(color: Hsla, x: f32, y: f32) -> BoxShadow {
    BoxShadow { color, offset: point(px(x), px(y)), blur_radius: px(0.), spread_radius: px(0.), inset: true }
}

/// The lower edge of the white pill, and what is written on it.
const PILL_LOW: Hsla = Hsla { h: 0., s: 0., l: 0.93, a: 1. };
pub(super) const PILL_TEXT: Hsla = Hsla { h: 0., s: 0., l: 0.07, a: 1. };

/// A line all around, `width` from the outside inwards.
fn ring(color: Hsla, width: f32) -> BoxShadow {
    BoxShadow { color, offset: point(px(0.), px(0.)), blur_radius: px(0.), spread_radius: px(width), inset: true }
}

fn soft(color: Hsla, y: f32, blur: f32, spread: f32) -> BoxShadow {
    BoxShadow { color, offset: point(px(0.), px(y)), blur_radius: px(blur), spread_radius: px(spread), inset: false }
}

impl Pal {
    // Resolve translucent theme colours over the page before adding the bevel.
    // Both gradient stops also participate in the palette's text contrast checks.
    fn tile_face(&self) -> [Hsla; 2] {
        let ground = over(self.surface, self.bg);
        let shadow = if self.dark { black().opacity(0.08) } else { hsla(0.60, 0.28, 0.36, 0.04) };
        [over(white().opacity(if self.dark { 0.045 } else { 0.48 }), ground), over(shadow, ground)]
    }

    /// Raised matte surface. The light comes from the top left. Shadows
    /// paint outside the card without changing the virtual list's measurements.
    pub(super) fn relief<E: Styled>(&self, d: E) -> E {
        let highlight = white().opacity(if self.dark { 0.12 } else { 0.88 });
        let shade = if self.dark { black().opacity(0.46) } else { hsla(0.60, 0.28, 0.36, 0.23) };
        let [top, base] = self.tile_face();
        let d = d.bg(linear_gradient(155., linear_color_stop(top, 0.), linear_color_stop(base, 1.)));
        // Build only the rim on compact PCs. Most feed frames draw many tiles.
        if crate::memory::compact() {
            return d.shadow(vec![edge(highlight, 1., 1.)]);
        }
        d.shadow(vec![
            BoxShadow { offset: point(px(2.), px(4.)), ..soft(shade, 4., 9., -2.) },
            edge(highlight, 1., 1.),
            BoxShadow { offset: point(px(-2.), px(-3.)), ..soft(highlight, -3., 8., -2.) },
        ])
    }

    /// Opaque, rounded floating player with one short shadow. Do not tint the
    /// video itself, or add expensive shadows in compact mode.
    pub(super) fn floating_player<E: Styled>(&self, d: E) -> E {
        let base = over(self.surface, self.bg);
        let top = over(white().opacity(if self.dark { 0.06 } else { 0.42 }), base);
        let d = d.bg(linear_gradient(160., linear_color_stop(top, 0.), linear_color_stop(base, 1.)))
            .border_1().border_color(self.border);
        if crate::memory::compact() { d } else {
            d.shadow(vec![soft(black().opacity(if self.dark { 0.42 } else { 0.19 }), 5., 14., -3.), edge(white().opacity(if self.dark { 0.2 } else { 0.8 }), 1., 1.)])
        }
    }

    fn ink(&self) -> Hsla {
        if self.dark { white() } else { black() }
    }

    /// Light caught by the rim at two corners, and the shadow the pane throws.
    pub(super) fn depth(&self, deep: bool) -> Vec<BoxShadow> {
        let (lit, low) = if self.dark { (0.26, 0.12) } else { (0.95, 0.55) };
        let mut all = vec![edge(white().opacity(lit), 1., 1.), edge(white().opacity(low), -1., -1.)];
        let k = if self.dark { 0.42 } else { 0.13 };
        if deep {
            all.push(soft(black().opacity(k), 14., 38., -6.));
        } else {
            all.push(soft(black().opacity(k * 0.6), 4., 14., -3.));
        }
        all
    }

    /// A button cut from thick glass: light from above on its body, a bright upper edge, a dark
    /// lower one, a fine groove inside the rim, and a small shadow on the page.
    pub fn cut<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.surface2); }
        let [top, low] = self.cut_body();
        d.bg(linear_gradient(180., linear_color_stop(top, 0.), linear_color_stop(low, 1.))).shadow(self.cut_edges(false))
    }

    /// The same under the pointer: more light on it.
    pub(super) fn cut_lit<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.hover); }
        let [top, _] = self.cut_body();
        let glow = if self.light > 0. { self.hover } else { over(self.accent.opacity(0.06), self.hover) };
        d.bg(linear_gradient(180., linear_color_stop(if self.dark { glow } else { top }, 0.), linear_color_stop(glow, 1.))).shadow(self.cut_edges(true))
    }

    /// The same while it is held down: pressed into the page, dark where the light no longer reaches.
    pub(super) fn cut_in<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.pressed()); }
        let (deep, shallow) = if self.dark { (0.42, 0.12) } else { (0.13, 0.05) };
        d.bg(linear_gradient(180., linear_color_stop(black().opacity(deep), 0.), linear_color_stop(black().opacity(shallow), 1.))).shadow(self.engraved())
    }

    fn cut_body(&self) -> [Hsla; 2] {
        match (self.light > 0., self.dark) {
            (true, true) => [hsla(0., 0., 1., 0.145), hsla(0., 0., 1., 0.05)],
            (true, false) => [white().opacity(0.96), hsla(0.65, 0.12, 0.93, 0.80)],
            (false, true) => [over(white().opacity(0.055), self.chip), over(black().opacity(0.20), self.chip)],
            (false, false) => [white(), over(black().opacity(0.025), self.chip)],
        }
    }

    fn cut_edges(&self, lit: bool) -> Vec<BoxShadow> {
        let (up, down, groove, rim, below) = if self.dark {
            (if lit { 0.50 } else { 0.30 }, 0.42, 0.16, if lit { 0.13 } else { 0.08 }, 0.34)
        } else {
            (1., if lit { 0.22 } else { 0.15 }, 0.025, if lit { 0.12 } else { 0.075 }, 0.13)
        };
        vec![
            soft(black().opacity(below), 2., 5., -1.),
            ring(black().opacity(groove), 2.),
            ring(self.ink().opacity(rim), 1.),
            edge(black().opacity(down), 0., -1.),
            edge(white().opacity(up), 0., 1.),
        ]
    }

    /// The solid button of its row, such as Subscribe: the same cut in the page's strongest colour.
    pub(super) fn cut_solid<E: Styled>(&self, d: E, lit: bool) -> E {
        if self.light == 0. { return d.bg(self.solid_body(lit)[0]).text_color(self.chip_active_fg); }
        let [top, low] = self.solid_body(lit);
        d.bg(linear_gradient(180., linear_color_stop(top, 0.), linear_color_stop(low, 1.))).text_color(self.chip_active_fg).shadow(vec![
            soft(black().opacity(if self.dark { 0.38 } else { 0.24 }), 2., 6., -1.),
            edge(black().opacity(if self.dark { 0.30 } else { 0.55 }), 0., -1.),
            edge(white().opacity(if self.dark { 1. } else { 0.34 }), 0., 1.),
        ])
    }

    fn solid_body(&self, lit: bool) -> [Hsla; 2] {
        if self.dark {
            [white(), hsla(0.64, 0.10, if lit { 0.93 } else { 0.85 }, 1.)]
        } else {
            [hsla(0., 0., if lit { 0.30 } else { 0.22 }, 1.), hsla(0., 0., if lit { 0.12 } else { 0.05 }, 1.)]
        }
    }

    /// The light on something pressed in: a shadow under its upper edge, a glint on the lower one.
    pub(super) fn engraved(&self) -> Vec<BoxShadow> {
        let (shade, glint) = if self.dark { (0.55, 0.20) } else { (0.24, 0.95) };
        vec![
            BoxShadow { color: black().opacity(shade), offset: point(px(0.), px(2.)), blur_radius: px(4.), spread_radius: px(0.), inset: true },
            edge(white().opacity(glint), 0., -1.),
        ]
    }

    /// The shadow of a picture that is lifted a little off the page, under the pointer only.
    pub(super) fn lift(&self) -> Vec<BoxShadow> {
        let k = if self.dark { 0.55 } else { 0.26 };
        vec![soft(black().opacity(k), 9., 20., -7.), soft(self.accent.opacity(if self.dark { 0.20 } else { 0.14 }), 3., 14., -4.)]
    }

    /// The light along the upper edge of a chip or button.
    pub fn lit(&self) -> BoxShadow {
        edge(white().opacity(if self.dark { 0.12 } else { 0.7 }), 0., 1.)
    }

    fn glass_body(&self, tint: f32) -> Background {
        let base: Hsla = if self.dark { rgb(0x15161b).into() } else { rgb(0xf7f7fa).into() };
        let base = over(self.accent.opacity(0.04), base).opacity(tint);
        let sheen = white().opacity(if self.dark { 0.08 } else { 0.55 });
        linear_gradient(180., linear_color_stop(over(sheen, base), 0.), linear_color_stop(base, 0.7))
    }

    /// A pane that floats on the window's backdrop: the sidebar, the capsules of the top bar.
    pub fn pane<E: Styled>(&self, d: E, deep: bool) -> E {
        if self.light == 0. { return d.bg(self.surface).border_1().border_color(self.border); }
        let tint = if self.light == 0. { 1. } else { 0.82 };
        d.bg(self.glass_body(tint)).border_1().border_color(self.rim().opacity(0.7)).shadow(self.depth(deep))
    }

    /// A pane that floats over a page, whose pictures must not disturb what stands on it.
    pub fn float<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.surface).border_1().border_color(self.border); }
        d.bg(self.glass_body(if self.light == 0. { 1. } else { 0.96 })).border_1().border_color(self.rim()).shadow(self.depth(true))
    }

    /// The glass's own colour over the picture behind it.
    pub(super) fn veil<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.surface); }
        d.bg(self.glass_body(1.))
    }

    /// The light on that glass, which does not fade with its colour.
    pub(super) fn veil_rim<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d; }
        let mut rim = self.depth(false);
        rim.truncate(2);
        d.shadow(rim)
    }

    /// The solid mark of the chosen place in the sidebar, with dark writing in both themes.
    pub(super) fn pill<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(white()); }
        d.bg(linear_gradient(180., linear_color_stop(white(), 0.), linear_color_stop(PILL_LOW, 1.)))
            .shadow(vec![soft(black().opacity(if self.dark { 0.35 } else { 0.16 }), 3., 10., -2.), edge(white(), 0., 1.)])
    }

    /// The icon on it: the accent, dark enough to see.
    pub(super) fn pill_tint(&self) -> Hsla {
        distinct(self.accent, &[PILL_LOW], black(), 3.1)
    }

    /// For a pane over a page that holds small text of its own.
    pub(super) fn denser<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.surface); }
        d.bg(self.glass_body(if self.light == 0. { 1. } else { 0.975 }))
    }

    /// The mark of the chosen place: a neutral lens with a breath of the accent.
    pub fn lens<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.surface2); }
        let [top, low] = self.lens_colors();
        d.bg(linear_gradient(180., linear_color_stop(top, 0.), linear_color_stop(low, 1.)))
            .shadow(vec![edge(white().opacity(if self.dark { 0.22 } else { 0.8 }), 1., 1.), edge(self.ink().opacity(0.07), -1., -1.)])
    }

    pub fn lens_colors(&self) -> [Hsla; 2] {
        let ink = self.ink().opacity(if self.dark { 0.12 } else { 0.055 });
        [over(self.accent.opacity(if self.dark { 0.16 * (1. - 0.8 * luminance(self.accent)) } else { 0.24 }), ink), over(self.accent.opacity(if self.dark { 0. } else { 0.06 }), ink)]
    }

    /// A bead of the accent's own light: the microphone, and nothing else but what matters most.
    pub fn bead<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.fill).text_color(self.on_accent); }
        d.bg(self.sheen()).shadow(vec![
            edge(white().opacity(0.55), 1., 1.),
            edge(white().opacity(0.18), -1., -1.),
            soft(self.accent.opacity(if self.dark { 0.45 } else { 0.35 }), 2., 14., 0.),
        ])
    }

    /// The main button of a dialog or card.
    pub fn filled<E: Styled>(&self, d: E) -> E {
        if self.light == 0. { return d.bg(self.fill).text_color(self.on_accent); }
        d.bg(self.sheen()).text_color(self.on_accent).shadow(vec![edge(black().opacity(0.20), 0., -1.), edge(white().opacity(0.42), 0., 1.), soft(self.accent.opacity(0.28), 3., 12., -2.)])
    }

    /// A field one can write in, set into the glass.
    pub fn well(&self) -> Hsla {
        if self.light == 0. { return self.surface2; }
        if self.dark { black().opacity(0.26) } else { white().opacity(0.72) }
    }

    /// Everything that text can lie on, as solid colours, brightest and darkest spots included.
    pub fn grounds(&self) -> Vec<Hsla> {
        let lit = |c: Hsla| over(self.accent2.opacity(self.light * 0.85), over(self.accent.opacity(self.light), c));
        let base: Hsla = if self.dark { rgb(0x15161b).into() } else { rgb(0xf7f7fa).into() };
        let pages = if self.light == 0. { vec![self.bg] } else { vec![self.bg, lit(self.bg), lit(self.glow)] };
        let mut out = Vec::from(self.tile_face());
        if self.light > 0. {
            // the sidebar over its picture, at the clearest
            let veil = over(base.opacity(VEIL_CLEAR), glass_limit(self.dark));
            out.extend([veil, over(white().opacity(VEIL_CLEAR * if self.dark { 0.08 } else { 0.55 }), veil)]);
        }
        for page in pages {
            let card = over(self.surface, page);
            let pane = over(base.opacity(if self.light == 0. { 1. } else { 0.82 }), page);
            let sheet = over(self.surface2, page);
            let bright = over(white().opacity(if self.dark { 0.08 } else { 0.55 }), sheet);
            out.extend([page, card, pane, over(white().opacity(if self.dark { 0.08 } else { 0.55 }), pane), sheet, bright, over(self.chip, page), over(self.chip, sheet)]);
        }
        out
    }

    /// Whether the main text is easy to read on everything, chosen and hovered places included.
    pub(super) fn clear(&self) -> bool {
        let [top, low] = self.lens_colors();
        self.grounds().into_iter().all(|g| [top, low, self.hover].into_iter().all(|on| contrast(self.text, over(on, g)) >= 4.55))
    }

    /// Settles the colours of text once all others are known.
    pub(super) fn legible(mut self) -> Self {
        let towards = self.ink();
        let grounds = self.grounds();
        self.text2 = readable(self.text2, &grounds, towards);
        self.text3 = readable(self.text3, &grounds, towards);
        // links are the accent itself, light or dark enough to read; the icon on the lens is one too
        self.link = readable(self.accent, &grounds, towards);
        let lens: Vec<Hsla> = grounds.iter().map(|g| over(self.lens_colors()[0], *g)).collect();
        self.tint = distinct(self.accent, &lens, towards, 3.1);
        // text on the accent: white, with the accent a little deeper where that takes it, or dark on a bright one
        let dark_ink = hsla(0., 0., 0.05, 1.);
        self.on_accent = if contrast(white(), self.accent) >= 3.1 { white() } else { dark_ink };
        let away = if self.on_accent == white() { black() } else { white() };
        self.fill = readable_under(self.accent, self.on_accent, away);
        self.fill2 = readable_under(self.accent2, self.on_accent, away);
        self
    }
}

/// `c`, moved until `text` can be read on it.
fn readable_under(c: Hsla, text: Hsla, towards: Hsla) -> Hsla {
    readable(c, &[text], towards)
}

/// The polished edge of a picture: bright above, dark below. It lies over the picture and takes no
/// room. In a `group` it is brighter, in the accent, while the pointer is on the card, and turns
/// into an engraved one while the card is held down. Nothing here is blurred or animated, so a page
/// full of them costs no more to scroll than plain borders.
pub fn rim(radius: impl Into<AbsoluteLength>, group: Option<SharedString>, cx: &App) -> Stateful<Div> {
    let p = pal(cx);
    let edges = |up: f32, down: f32| vec![edge(black().opacity(down), 0., -1.), edge(white().opacity(up), 0., 1.)];
    let d = div()
        .id("rim")
        .absolute()
        .inset_0()
        .rounded(radius.into())
        .border_1()
        .border_color(if p.dark { white().opacity(0.10) } else { black().opacity(0.07) })
        .shadow(edges(if p.dark { 0.30 } else { 0.62 }, 0.34));
    match group {
        None => d,
        Some(group) => {
            let sheen = linear_gradient(180., linear_color_stop(white().opacity(0.13), 0.), linear_color_stop(white().opacity(0.), 0.42));
            d.group_hover(group.clone(), move |s| s.border_color(p.accent.opacity(0.75)).bg(sheen).shadow(edges(0.85, 0.45)))
                .group_active(group, move |s| s.border_color(p.accent.opacity(0.55)).bg(black().opacity(0.16)).shadow(p.engraved()))
        }
    }
}

/// The line icon for a place or a page of the settings. One calm style for all of them.
pub fn line_icon(name: &str) -> &'static str {
    match name {
        "home" => "house",
        "shorts" => "zap",
        "subscriptions" => "tv",
        "library" => "circle-user",
        "history" => "history",
        "playlists" => "list-video",
        "later" => "clock",
        "favorites" => "heart",
        "liked" => "thumbs-up",
        "downloads" => "download",
        "music" => "music",
        "gaming" => "gamepad-2",
        "news" => "newspaper",
        "sports" => "trophy",
        "live" => "radio",
        "fashion" => "shirt",
        "learning" => "graduation-cap",
        "settings" => "settings",
        "general" => "palette",
        "player" => "circle-play",
        "gestures" => "sliders-horizontal",
        "sponsorblock" => "skip-forward",
        "content" => "eye",
        "privacy" => "shield",
        "network" => "globe",
        "bells" => "bell",
        "updates" => "refresh-cw",
        "backup" => "arrow-left-right",
        "about" => "info",
        _ => "flame",
    }
}

/// A line icon in a small tile of the accent, for headings.
pub fn tile(name: &str, size: f32, cx: &App) -> Div {
    let p = pal(cx);
    p.filled(div().flex().flex_none().items_center().justify_center().size(rems(size)).rounded(rems(size * 0.3)))
        .child(icon(name).size(rems(size * 0.54)).text_color(p.on_accent))
}

/// Shared neutral backdrop for the dock, settings and downloads.
pub fn smoked<E: Styled>(d: E) -> E {
    d.rounded_full()
        .bg(linear_gradient(180.,
            linear_color_stop(Hsla::from(rgb(0x3e434c)).opacity(0.96), 0.),
            linear_color_stop(Hsla::from(rgb(0x252932)).opacity(0.90), 1.)))
        .border_1().border_color(white().opacity(0.24))
}

// GPUI does not expose framebuffer sampling. Keep the actual artwork in the
// compositor, with specular edges instead of a full-window copy/readback.
fn navigation_body(glass: bool, dark: bool) -> [Hsla; 2] {
    if glass {
        [white().opacity(0.085), white().opacity(0.)]
    } else if dark {
        [rgb(0x242429).into(), rgb(0x101014).into()]
    } else {
        [rgb(0xffffff).into(), rgb(0xf0f1f3).into()]
    }
}

pub fn on_backdrop(ground: Hsla) -> bool {
    contrast(white(), ground) >= contrast(black(), ground)
}

pub fn navigation_ink(dark: bool) -> Hsla {
    if dark { white() } else { black() }
}

/// Moving imagery has no stable background colour. A one-pixel opposing
/// contour keeps the path readable when it crosses from dark to bright.
pub fn search_orbit(size: f32) -> Div {
    div().relative().flex().flex_none().size(px(size)).rounded_full().items_center().justify_center()
        .border(px(1.)).border_color(rgb(0x78cfff))
        .child(div().size(px(size - 3.)).rounded_full().border(px(3.)).border_color(rgb(0x159ee0)))
        .child(div().absolute().top(px(1.)).left(px(size * 0.30)).w(px(size * 0.4))
            .h(px(1.5)).rounded_full().bg(white().opacity(0.84)))
}

/// Use opposing edges for the icon over a moving feed.
pub fn navigation_mark(name: &str, size: impl Into<Length> + Clone, dark: bool) -> Div {
    let ink = navigation_ink(dark);
    let rim = navigation_ink(!dark);
    let mut d = div().flex().relative().flex_none().size(size);
    for (x,y) in [(0., -1.), (1., 0.), (0., 1.), (-1., 0.)] {
        d = d.child(icon(name).absolute().left(px(x)).top(px(y)).size_full().text_color(rim));
    }
    d.child(icon(name).size_full().text_color(ink))
}

pub fn navigation_lens(dark: bool) -> Background {
    let ink = navigation_ink(dark);
    linear_gradient(180., linear_color_stop(ink.opacity(0.15), 0.), linear_color_stop(ink.opacity(0.085), 1.))
}

/// Independently toggle glass on the dock and top-right controls in any page theme.
pub fn navigation_chrome<E: Styled>(d: E, glass: bool, dark: bool) -> E {
    let [top, bottom] = navigation_body(glass, dark);
    let rim = navigation_ink(dark).opacity(if glass { 0.25 } else { 0.16 });
    let d = d.rounded_full().border_1()
        .bg(linear_gradient(180., linear_color_stop(top, 0.), linear_color_stop(bottom, 1.)))
        .border_color(rim).text_color(navigation_ink(dark));
    // One small zero-radius edge and a bounded shadow, no full-window blur. Compact
    // systems omit both shadows but retain the frosted stops and contrasting ink.
    if glass && !crate::memory::compact() {
        d.shadow(vec![edge(white().opacity(0.55), 0., 1.), edge(black().opacity(0.14), 0., -1.),
            soft(black().opacity(if dark { 0.22 } else { 0.12 }), 3., 8., -2.)])
    } else { d }
}

pub fn navigation_button(id: impl Into<ElementId>, name: &str, dark: bool) -> Stateful<Div> {
    let ink = navigation_ink(dark);
    div().id(id.into()).flex().flex_none().items_center().justify_center()
        .size_10().rounded_full().cursor_pointer().text_color(ink)
        .hover(move |s| s.bg(ink.opacity(0.11)))
        .active(move |s| s.bg(ink.opacity(0.12)))
        .child(icon(name).text_color(ink))
}

/// Independent rounded-square control over the page, with a constant-contrast material.
pub fn navigation_squircle(id: impl Into<ElementId>, name: &str, glass: bool, dark: bool) -> Stateful<Div> {
    let ink = navigation_ink(dark);
    navigation_chrome(div().id(id.into()).flex().flex_none().items_center().justify_center()
        .size(rems(3.)).cursor_pointer().text_color(ink), glass, dark)
        .rounded(rems(1.0))
        .hover(move |s| s.border_color(ink.opacity(0.24))).active(move |s| s.border_color(ink.opacity(0.45)))
        .child(if name == "search" { search_orbit(23.) } else { navigation_mark(name, rems(1.45), dark) })
}

pub fn glass_tile(name: &str, size: f32, _cx: &App) -> Div {
    smoked(div().flex().flex_none().items_center().justify_center().size(rems(size)))
        .child(icon(name).size(rems(size * 0.49)).text_color(white()))
}

/// A switch that slides and changes colour once, then rests. `k` is its size, 1 in the settings.
pub fn knob(on: bool, k: f32, cx: &App) -> Div {
    let p = pal(cx);
    let glide = |to: f32| SpringAnimation::new(SpringConfig::new(700., 48., 1.)).to(to).with_epsilon(0.004);
    let to = if on { 1. } else { 0. };
    div()
        .relative()
        .flex_none()
        .w(rems(3.125 * k))
        .h(rems(1.75 * k))
        .rounded_full()
        .bg(p.text.opacity(if p.dark { 0.24 } else { 0.22 }))
        .child(div().absolute().inset_0().rounded_full().bg(p.sheen()).with_spring("on", glide(to), |d, v| d.opacity(v.clamp(0., 1.))))
        .child(
            div()
                .absolute()
                .top(rems(0.1875 * k))
                .w(rems(1.5625 * k))
                .h(rems(1.375 * k))
                .rounded_full()
                .bg(white())
                .shadow_md()
                .with_spring("knob", glide(to), move |d, v| d.left(rems((0.1875 + 1.1875 * v) * k))),
        )
}

/// A part of a page that has just been opened: it rises into place, `nth` after the first.
/// It runs once; a page that stays open does not repeat it.
pub fn arrive(el: Div, id: impl Into<SharedString>, nth: u64) -> impl IntoElement {
    let (wait, run) = (30. * nth as f32, 220.);
    let whole = wait + run;
    el.relative().with_animation(id.into(), Animation::new(std::time::Duration::from_millis(whole as u64)), move |d, k| {
        let k = ease_out_quint()(((k * whole - wait) / run).clamp(0., 1.));
        d.opacity(k).top(px(8. * (1. - k)))
    })
}

/// The round button of the microphone.
pub fn voice_bead(id: &'static str, size: f32, cx: &App) -> Stateful<Div> {
    let p = pal(cx);
    div().id(id).flex().flex_none().items_center().justify_center().size(rems(size)).cursor_pointer()
        .hover(|s| s.opacity(0.9))
        .active(|s| s.opacity(0.75))
        .tooltip(|window, cx| gpui_kit::component::tooltip::Tooltip::new(crate::i18n::t("Search by voice")).build(window, cx))
        .child(icon("mic-wave").size(rems(size * 0.56)).text_color(p.text))
}

#[cfg(test)]
mod tests {
    use super::*;
    // GPUI has a `test` attribute too
    use std::prelude::v1::test;

    fn every_look(mut f: impl FnMut(&Pal, String)) {
        for dark in [true, false] {
            for look in ["clear", "balanced", "solid", "off"] {
                for accent in crate::ui::app_icon::ACCENTS.into_iter().chain([0xFFFFFF, 0x000000, 0xFFFF00]) {
                    let mut s = crate::store::Settings { accent, glass_theme: look != "off", ..Default::default() };
                    if look != "off" {
                        s.glass_look = look.into();
                    }
                    f(&Pal::from_settings(dark, &s), format!("dark {dark}, {look}, {accent:06x}"));
                }
            }
        }
    }

    #[test]
    fn titles_and_channel_labels_contrast_with_both_tile_stops() {
        every_look(|p, name| {
            for face in p.tile_face() {
                assert!(contrast(p.text, face) >= 4.5, "title ({name})");
                assert!(contrast(p.text2, face) >= 4.5, "channel ({name})");
            }
        });
    }

    #[test]
    fn navigation_is_legible_on_both_page_themes() {
        for glass in [true, false] {
            for dark in [true, false] {
                let ink = navigation_ink(dark);
                if glass { assert_eq!(navigation_body(true, true), navigation_body(true, false)); }
                for behind in [white(), black(), rgb(0x808080).into(), rgb(0xff92bc).into(), rgb(0x08bde5).into()] {
                    for stop in navigation_body(glass, dark) {
                        assert_eq!(stop.a < 1., glass);
                        let ground = over(stop, behind);
                        // Include stacked gesture and hover tints, not just resting controls.
                        for tint in [0., 0.08, 0.11, 0.12, 0.15, 0.22] {
                            let active = over(ink.opacity(tint), ground);
                            let foreground = if glass { navigation_ink(on_backdrop(active)) } else { ink };
                            assert!(contrast(foreground, active) >= 4.5, "navigation glass={glass}, dark={dark}: {}", contrast(foreground, active));
                            assert!(contrast(ink, navigation_ink(!dark)) >= 20.);
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn all_text_is_easy_to_read_with_every_accent() {
        every_look(|p, name| {
            for g in p.grounds() {
                for (what, c) in [("text", p.text), ("text2", p.text2), ("text3", p.text3), ("link", p.link)] {
                    assert!(contrast(c, g) >= 4.5, "{what} on {g:?}: {} ({name})", contrast(c, g));
                }
                for (what, on) in [("lens", p.lens_colors()[0]), ("lens", p.lens_colors()[1]), ("hover", p.hover)] {
                    assert!(contrast(p.text, over(on, g)) >= 4.5, "text on {what} over {:?}: {} ({name})", Rgba::from(g), contrast(p.text, over(on, g)));
                }
                assert!(contrast(PILL_TEXT, PILL_LOW) >= 4.5 && contrast(p.pill_tint(), PILL_LOW) >= 3., "white pill ({name})");
                assert!(contrast(p.tint, over(p.lens_colors()[0], g)) >= 3., "icon on lens ({name})");
            }
        });
    }

    #[test]
    fn text_on_the_accent_is_easy_to_read() {
        every_look(|p, name| {
            for i in 0..=10 {
                let g = over(p.fill2.opacity(i as f32 / 10.), p.fill);
                assert!(contrast(p.on_accent, g) >= 4.5, "{i}: {} ({name})", contrast(p.on_accent, g));
            }
        });
    }

    #[test]
    fn buttons_of_cut_glass_stay_readable() {
        every_look(|p, name| {
            for g in p.grounds().into_iter().take(if p.light > 0. { 3 } else { 1 }) {
                for body in p.cut_body() {
                    assert!(contrast(p.text, over(body, g)) >= 4.5, "cut on {g:?}: {} ({name})", contrast(p.text, over(body, g)));
                }
            }
            for body in [true, false].into_iter().flat_map(|lit| p.solid_body(lit)) {
                assert!(contrast(p.chip_active_fg, body) >= 4.5, "solid ({name})");
            }
        });
    }

    #[test]
    fn panes_over_pictures_stay_readable() {
        every_look(|p, name| {
            for behind in [white(), black()] {
                let base: Hsla = if p.dark { rgb(0x15161b).into() } else { rgb(0xf7f7fa).into() };
                let g = over(p.lens_colors()[0], over(base.opacity(0.93), behind));
                assert!(contrast(p.text, g) >= 4.5, "bar over {behind:?} ({name})");
                assert!(contrast(p.text2, over(p.surface2, behind)) >= 4.5, "panel over {behind:?} ({name})");
            }
        });
    }

    #[test]
    fn every_place_has_its_line_icon() {
        use gpui_kit::AssetSource;
        for name in ["home", "shorts", "subscriptions", "library", "history", "playlists", "later", "favorites", "liked", "downloads", "music", "gaming", "news", "sports", "live", "fashion", "learning", "settings", "general", "player", "gestures", "sponsorblock", "content", "privacy", "network", "bells", "backup", "updates", "about", "other"] {
            let path = format!("icons/{}.svg", line_icon(name));
            assert!(crate::assets::Assets.load(&path).ok().flatten().is_some(), "{path}");
        }
    }

    #[test]
    fn colours_mix_like_paint() {
        let c = over(white().opacity(0.5), black());
        assert!((Rgba::from(c).r - 0.5).abs() < 0.01 && c.a == 1.);
        assert_eq!(over(white().opacity(0.), black().opacity(0.)).a, 0.);
        assert!((over(white().opacity(0.5), black().opacity(0.5)).a - 0.75).abs() < 0.001);
        assert!((contrast(white(), black()) - 21.).abs() < 0.1);
    }
}
