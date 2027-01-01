/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file). In short:
 * - Do not use this code in closed-source or non-GPL software. Any software
 *   that includes it and is distributed must be released, with its full
 *   source code, under the GPL v3.
 * - Keep this notice intact and show "Based on SimpMusic by maxrave-dev"
 *   in the app's About or Credits screen.
 * - Give modified versions a different name, application ID and icon, and do
 *   not use the SimpMusic name or logo.
 * - Do not use this code to train, fine-tune or evaluate AI models.
 *
 * Violations will be reported, including DMCA takedown notices to the
 * hosting service or app store.
 */

/// The two covers of a crossfade, outgoing and incoming, held from its announcement to its end
/// (CrossfadeEffects.kt, rememberCrossfadeCovers).
///
/// A crossfade is announced while the outgoing song is still on screen and the song changes a moment later, so what
/// is incoming is first the song after the one on screen, and then the one on screen.
#[derive(Default)]
pub struct Covers {
    pub pair: [Option<String>; 2],
    /// The song on screen before the crossfade, with its cover; None for a player opened during one.
    settled: Option<(Option<String>, Option<String>)>,
    announced: bool,
    seen: Option<(bool, Option<String>)>,
}

impl Covers {
    /// `cover` gives the cover of the song that many places from the one on screen.
    pub fn update(
        &mut self,
        crossfading: bool,
        video_id: Option<&str>,
        cover: impl Fn(isize) -> Option<String>,
    ) {
        let now = (crossfading, video_id.map(str::to_owned));
        if self.seen.as_ref() == Some(&now) {
            return;
        }
        if crossfading {
            self.pair = match &self.settled {
                Some((id, _)) if *id == now.1 => [cover(0), cover(1)],
                _ if self.announced => [self.pair[0].take(), cover(0)],
                Some((_, before)) => [before.clone().or_else(|| cover(-1)), cover(0)],
                None => [cover(-1), cover(0)],
            };
        } else {
            self.settled = Some((now.1.clone(), cover(0)));
        }
        self.announced = crossfading;
        self.seen = Some(now);
    }
}

use super::NowPlaying;
use crate::{
    artwork::{Lean, Picture},
    models::settings::keys,
    theme::{color::lerp, motion::fast_out_slow_in},
    ui::session,
};
use gpui_kit::{prelude::*, *};
use std::time::Instant;

const DECK_IN_S: f32 = 0.65;
const DECK_OUT_S: f32 = 0.75;
const MIX_DRIFT_S: f32 = 8.0;
const PARTICLE_COUNT: usize = 40;
const TILT_DEGREES: f32 = 3.0;
const COVER_CORNER: f32 = 14.0;

#[derive(Clone, Copy)]
struct Particle {
    from: f32,
    to: f32,
    lane: f32,
    speed: f32,
    phase: f32,
    size: f32,
    wobble: f32,
}

fn deterministic_particles() -> [Particle; PARTICLE_COUNT] {
    let mut seed: u64 = 0x51A7_9E37_79B9_7F4A;
    let mut next = || -> f32 {
        seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        ((seed >> 40) as u32) as f32 / ((1u32 << 24) as f32)
    };
    std::array::from_fn(|_| Particle {
        from: next() * 2. - 1.,
        to: next() * 2. - 1.,
        lane: next() * 2. - 1.,
        speed: 0.28 + next() * 0.30,
        phase: next(),
        size: 0.6 + next() * 0.8,
        wobble: next() * std::f32::consts::TAU,
    })
}

#[derive(Clone, Copy, Debug, PartialEq)]
struct DeckClock {
    active: bool,
    exiting: bool,
    started_at: Instant,
    clock_origin: Instant,
}

impl Default for DeckClock {
    fn default() -> Self {
        let now = Instant::now();
        Self {
            active: false,
            exiting: false,
            started_at: now,
            clock_origin: now,
        }
    }
}

/// Preload both the current cover (-3°) and upcoming cover (+3°) tilted bitmaps + originals
/// so frame 0 of crossfade has ZERO decode latency or placeholder flash.
pub(super) fn preload_pair(
    now: &Entity<NowPlaying>,
    side: f32,
    window: &mut Window,
    cx: &mut App,
) {
    let enabled = crate::ui::pages::settings::store::store(cx)
        .read(cx)
        .settings
        .as_ref()
        .is_none_or(|settings| settings.on(keys::CROSSFADE_COVER_UI));
    if !enabled || side < 160. {
        return;
    }
    let state = now.read(cx);
    let current_url = state.cover(0);
    let next_url = state.cover(1);
    let card_base = (side * 0.78).min(side * 0.36).max(1.);
    let art = session::artwork(cx);
    art.update(cx, |a, cx| {
        if let Some(url) = current_url {
            a.original(&url, window, cx);
            // Cache straight (0°) cover too so frame 0 of crossfade never shows a blank tile.
            let _ = a.tilted(
                &url,
                card_base,
                Lean {
                    degrees: 0.0,
                    radius: COVER_CORNER,
                },
                window,
                cx,
            );
            let _ = a.tilted(
                &url,
                card_base,
                Lean {
                    degrees: -TILT_DEGREES,
                    radius: COVER_CORNER,
                },
                window,
                cx,
            );
        }
        if let Some(url) = next_url {
            a.original(&url, window, cx);
            let _ = a.tilted(
                &url,
                card_base,
                Lean {
                    degrees: 0.0,
                    radius: COVER_CORNER,
                },
                window,
                cx,
            );
            let _ = a.tilted(
                &url,
                card_base,
                Lean {
                    degrees: TILT_DEGREES,
                    radius: COVER_CORNER,
                },
                window,
                cx,
            );
        }
    });
}

/// True while the dual-cover deck is currently active or exiting (used to suppress pager swipe).
pub(super) fn is_deck_active(window: &mut Window, cx: &mut App) -> bool {
    window
        .use_keyed_state("nhac-nheo-crossfade-clock", cx, |_, _| DeckClock::default())
        .read(cx)
        .active
}

/// Pure geometry + animation frame helper (exposed for headless video preview verification).
pub fn nhac_nheo_deck(
    outgoing: String,
    incoming: String,
    from_color: Hsla,
    to_color: Hsla,
    deck_t: f32,
    mix_t: f32,
    exiting: bool,
    seconds: f32,
    width: f32,
    height: f32,
    art: Entity<crate::artwork::Artwork>,
    window: &mut Window,
    cx: &mut App,
) -> AnyElement {
    let d = deck_t.clamp(0., 1.);
    let m = mix_t.clamp(0., 1.);
    let w = width.max(160.);
    let h = height.max(160.);
    let card_base = (h * 0.78).min(w * 0.36);
    let gap = w * 0.16;
    let cy = h / 2.;
    let left_cx = w / 2. - (card_base + gap) / 2.;
    let right_cx = w / 2. + (card_base + gap) / 2.;

    let lerp_f = |a: f32, b: f32, t: f32| a + (b - a) * t;
    let slot = |cx_f: f32, scale: f32| -> (f32, f32, f32) {
        let s = card_base * scale;
        (cx_f - s / 2., cy - s / 2., s)
    };
    let (lt_x, lt_y, lt_s) = slot(left_cx, 1. - 0.12 * m);
    let (l_x, l_y, l_s) = if !exiting {
        (lerp_f(0., lt_x, d), lerp_f(0., lt_y, d), lerp_f(w.min(h), lt_s, d))
    } else {
        let shift = -(lt_x + lt_s + card_base * 0.2) * (1. - d);
        (lt_x + shift, lt_y, lt_s)
    };

    let (rt_x, rt_y, rt_s) = slot(right_cx, 0.90 + 0.10 * m);
    let (r_x, r_y, r_s) = if !exiting {
        let shift = (w - rt_x + card_base * 0.2) * (1. - d);
        (rt_x + shift, rt_y, rt_s)
    } else {
        (lerp_f(0., rt_x, d), lerp_f(0., rt_y, d), lerp_f(w.min(h), rt_s, d))
    };

    let out_dim = 1. - 0.45 * m;
    let out_alpha = if exiting { out_dim * d } else { out_dim };
    let in_alpha = if exiting { 1. } else { d.max(0.001) };
    let particles = deterministic_particles();
    let vis = d * d;
    let time = seconds * (1. + 0.6 * m);

    // Paint the 40-particle glowing stream UNDERNEATH both covers so dots pour from behind left to right.
    let stream = canvas(
        |_, _, _| (),
        move |bounds, (), window, _| {
            let ox = f32::from(bounds.left());
            let oy = f32::from(bounds.top());
            let start_x = l_x + l_s * 0.75;
            let end_x = r_x + r_s * 0.25;
            if end_x <= start_x {
                return;
            }
            let from_half = l_s * 0.48;
            let to_half = r_s * 0.48;
            let bow_h = l_s.min(r_s) * 0.35;
            let l_cy = l_y + l_s / 2.;
            let r_cy = r_y + r_s / 2.;
            let base_r = 2.6;
            for pt in particles {
                let t = (pt.phase + time * pt.speed).rem_euclid(1.);
                let x = ox + start_x + (end_x - start_x) * t;
                let bow = (std::f32::consts::PI * t).sin();
                let y0 = l_cy + pt.from * from_half;
                let y1 = r_cy + pt.to * to_half;
                let y = oy
                    + y0
                    + (y1 - y0) * t
                    + pt.lane * bow_h * bow
                    + (pt.wobble + time * 3.).sin() * 3. * bow;
                let fade = (bow * 2.2).min(1.) * vis;
                if fade <= 0.01 {
                    continue;
                }
                let color = lerp(from_color, to_color, t);
                let radius = base_r * pt.size;
                // Concentric soft radial glow halo (matches Brush.radialGradient 4x radius).
                for (mult, alpha_m) in [(3.8, 0.10), (2.4, 0.18), (1.5, 0.28)] {
                    let hr = radius * mult;
                    window.paint_quad(
                        fill(
                            Bounds::new(point(px(x - hr), px(y - hr)), size(px(hr * 2.), px(hr * 2.))),
                            color.opacity(fade * alpha_m),
                        )
                        .corner_radii(px(hr)),
                    );
                }
                let core = lerp(color, white(), 0.55);
                window.paint_quad(
                    fill(
                        Bounds::new(
                            point(px(x - radius), px(y - radius)),
                            size(px(radius * 2.), px(radius * 2.)),
                        ),
                        core.opacity(fade),
                    )
                    .corner_radii(px(radius)),
                );
            }
        },
    )
    .absolute()
    .inset_0();

    // Tilted anti-aliased covers cached ONCE per song at fixed `card_base` & `±TILT_DEGREES`
    // so every animation frame scales smoothly at 60–120 FPS with zero cache thrashing or flicker.
    let render_cover = |id: &'static str,
                        url: String,
                        sz: f32,
                        fixed_deg: f32,
                        use_tilt: bool,
                        alpha: f32,
                        art: &Entity<crate::artwork::Artwork>,
                        window: &mut Window,
                        cx: &mut App| {
        let radius = COVER_CORNER * d;
        let tilt_deg = if use_tilt { fixed_deg } else { 0.0 };
        let tilted = art.update(cx, |a, cx| {
            a.tilted(
                &url,
                card_base.max(1.),
                Lean {
                    degrees: tilt_deg,
                    radius: COVER_CORNER,
                },
                window,
                cx,
            )
        });
        let el = if let Some(image) = tilted {
            img(image)
                .size(px(sz))
                .object_fit(ObjectFit::Contain)
                .into_any_element()
        } else {
            div()
                .size(px(sz))
                .rounded(px(radius))
                .overflow_hidden()
                .shadow(vec![
                    BoxShadow::new(px(0.), px(10.), black().opacity(0.45 * alpha))
                        .blur_radius(px(18.)),
                ])
                .child(
                    Picture::Remote(art.clone(), url.into())
                        .paint(id, radius)
                        .bare()
                        .fade(0.0),
                )
                .into_any_element()
        };
        div().opacity(alpha).child(el)
    };

    let use_tilt = d > 0.03;
    let left_el = render_cover(
        "crossfade-hero-outgoing",
        outgoing,
        l_s,
        -TILT_DEGREES,
        use_tilt,
        out_alpha,
        &art,
        window,
        cx,
    );
    let right_el = render_cover(
        "crossfade-hero-incoming",
        incoming,
        r_s,
        TILT_DEGREES,
        use_tilt,
        in_alpha,
        &art,
        window,
        cx,
    );

    div()
        .relative()
        .w(px(w))
        .h(px(h))
        .child(stream)
        .child(div().absolute().left(px(l_x)).top(px(l_y)).child(left_el))
        .child(div().absolute().left(px(r_x)).top(px(r_y)).child(right_el))
        .into_any_element()
}

/// Dual-cover crossfade deck adapted from Nhac Nheo (`baotrq/project-2b`, GPL-3.0,
/// `AppleMusicCrossfadeDeck.kt`). Transparent over the player's own backdrop — NO dark box!
pub(super) fn hero_stage(
    now: &Entity<NowPlaying>,
    side: f32,
    window: &mut Window,
    cx: &mut App,
) -> Option<AnyElement> {
    let enabled = crate::ui::pages::settings::store::store(cx)
        .read(cx)
        .settings
        .as_ref()
        .is_none_or(|settings| settings.on(keys::CROSSFADE_COVER_UI));
    let state = now.read(cx);
    let is_crossfading = enabled && state.player.is_crossfading && !state.shows_video();
    let pair = state.covers.pair.clone();
    let accent = state.accent();
    let clock_state = window.use_keyed_state("nhac-nheo-crossfade-clock", cx, |_, _| DeckClock::default());
    let mut clock = *clock_state.read(cx);
    let instant_now = Instant::now();
    if is_crossfading {
        if !clock.active || clock.exiting {
            clock.active = true;
            clock.exiting = false;
            clock.started_at = instant_now;
            clock.clock_origin = instant_now;
            clock_state.update(cx, |c, _| *c = clock);
        }
    } else if clock.active && !clock.exiting {
        clock.exiting = true;
        clock.started_at = instant_now;
        clock_state.update(cx, |c, _| *c = clock);
    }

    if !clock.active {
        return None;
    }
    let elapsed = instant_now.duration_since(clock.started_at).as_secs_f32();
    let (deck_t, mix_t) = if !clock.exiting {
        let d = fast_out_slow_in((elapsed / DECK_IN_S).clamp(0., 1.));
        let raw_m = (elapsed / MIX_DRIFT_S).clamp(0., 1.);
        let m = 1. - (1. - raw_m).powi(3); // LinearOutSlowIn approximation
        (d, m)
    } else {
        let p = (elapsed / DECK_OUT_S).clamp(0., 1.);
        if p >= 1. {
            clock.active = false;
            clock.exiting = false;
            clock_state.update(cx, |c, _| *c = clock);
            return None;
        }
        (1. - fast_out_slow_in(p), 1.)
    };
    let [Some(outgoing), Some(incoming)] = pair else {
        return None;
    };
    window.request_animation_frame();
    let art = session::artwork(cx);
    let from_color = art
        .update(cx, |a, cx| a.original(&outgoing, window, cx))
        .map(|o| lerp(o.palette.accent(), white(), 0.30))
        .unwrap_or_else(|| lerp(accent, white(), 0.30));
    let to_color = art
        .update(cx, |a, cx| a.original(&incoming, window, cx))
        .map(|o| lerp(o.palette.accent(), white(), 0.30))
        .unwrap_or_else(|| lerp(crate::components::crossfade_label::light(accent), white(), 0.30));
    let seconds = instant_now.duration_since(clock.clock_origin).as_secs_f32();

    Some(nhac_nheo_deck(
        outgoing,
        incoming,
        from_color,
        to_color,
        deck_t,
        mix_t,
        clock.exiting,
        seconds,
        side,
        side,
        art,
        window,
        cx,
    ))
}

/// Overlay fallback for non-Classic styles (Expressive, Apple Music, SoundCloud), transparent over the artwork zone.
pub(super) fn hero_overlay(
    now: &Entity<NowPlaying>,
    width: f32,
    window: &mut Window,
    cx: &mut App,
) -> Option<AnyElement> {
    let side = (width - 40.).clamp(200., 360.);
    let stage = hero_stage(now, side, window, cx)?;
    Some(
        div()
            .absolute()
            .top(px(64.))
            .left_0()
            .right_0()
            .h(px(side + 24.))
            .flex()
            .items_center()
            .justify_center()
            .child(stage)
            .into_any_element(),
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The cover of song `at` places along "a b c d", as the player sees it from `playing`.
    fn covers(playing: usize) -> impl Fn(isize) -> Option<String> {
        move |by| {
            let at = playing.checked_add_signed(by)?;
            ["a", "b", "c", "d"].get(at).map(ToString::to_string)
        }
    }
    fn pair(covers: &Covers) -> String {
        covers.pair.iter().flatten().cloned().collect()
    }

    #[::core::prelude::v1::test]
    fn both_covers_stay_through_the_change_of_song() {
        let mut both = Covers::default();
        both.update(false, Some("a"), covers(0));
        both.update(true, Some("a"), covers(0));
        assert_eq!(pair(&both), "ab", "announced");
        both.update(true, Some("b"), covers(1));
        assert_eq!(pair(&both), "ab", "the song has changed");
        both.update(false, Some("b"), covers(1));
        both.update(true, Some("b"), covers(1));
        assert_eq!(pair(&both), "bc", "the next one");
    }

    #[::core::prelude::v1::test]
    fn a_song_that_changes_with_the_announcement_still_shows_the_one_before() {
        let mut both = Covers::default();
        both.update(false, Some("a"), covers(0));
        both.update(true, Some("b"), covers(1));
        assert_eq!(pair(&both), "ab");
        let mut opened = Covers::default();
        opened.update(true, Some("c"), covers(2));
        assert_eq!(pair(&opened), "bc", "opened during a crossfade");
    }
}
