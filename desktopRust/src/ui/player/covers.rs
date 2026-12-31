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
    artwork::Picture,
    components::now_playing::backdrop_color,
    models::settings::keys,
    theme::{metrics::ARTWORK_RADIUS, motion::tween},
    ui::session,
};
use gpui_kit::{base::motion::transition, prelude::*, *};
use std::time::{SystemTime, UNIX_EPOCH};

/// Shared 60fps dual-cover crossfade stage inspired by Nhac Nheo (baotrq/project-2b) and Apple Music AutoMix.
/// Smoothly interpolates discrete SSE audio progress updates with `transition()` and drives continuous bokeh
/// sparks via `window.request_animation_frame()` while active.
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
    if !enabled || !state.player.is_crossfading || state.shows_video() {
        return None;
    }
    let [Some(outgoing), Some(incoming)] = state.covers.pair.clone() else {
        return None;
    };
    let target_p = state.player.crossfade_progress.clamp(0., 1.);
    let accent = state.accent();
    // Keep redrawing smoothly at display refresh rate while crossfade is active.
    window.request_animation_frame();
    let p = transition("crossfade-hero-p", target_p, tween(160, |t| t), window, cx).clamp(0., 1.);
    let flow = ((SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs_f64())
        / 2.4)
        .fract() as f32;
    // Smooth S-curve easing for seamless choreography.
    let ease = |t: f32| {
        let t = t.clamp(0., 1.);
        t * t * (3. - 2. * t)
    };
    let split = if p < 0.24 {
        ease(p / 0.24)
    } else if p > 0.72 {
        ease((1. - p) / 0.28)
    } else {
        1.
    };
    let settle = if p > 0.72 { ease((p - 0.72) / 0.28) } else { 0. };
    let scrim_alpha = if p < 0.10 {
        ease(p / 0.10)
    } else if p > 0.90 {
        ease((1. - p) / 0.10)
    } else {
        1.
    };
    let side = side.max(160.);
    let lerp_f = |a: f32, b: f32, t: f32| a + (b - a) * t;
    let card_out = side * lerp_f(0.96, 0.54, split) * lerp_f(1.0, 0.88, settle);
    let card_in = side * lerp_f(0.54, 0.98, settle);
    let spread = side * 0.23 * split;
    let out_alpha = (1. - ((p - 0.42) / 0.42).clamp(0., 1.)).clamp(0., 1.);
    let in_alpha = (0.35 + 0.65 * ease((p / 0.72).clamp(0., 1.))).clamp(0., 1.);
    let art = session::artwork(cx);
    let light = crate::components::crossfade_label::light(accent);
    let back = backdrop_color();

    let cover_card = |id: &'static str, url: String, size: f32, alpha: f32, glow: Hsla| {
        div()
            .w(px(size))
            .h(px(size))
            .rounded(px(ARTWORK_RADIUS))
            .overflow_hidden()
            .shadow(vec![
                BoxShadow::new(px(0.), px(8.), black().opacity(0.52 * alpha)).blur_radius(px(22.)),
                BoxShadow::new(px(0.), px(0.), glow.opacity(0.50 * alpha)).blur_radius(px(18.)),
            ])
            .opacity(alpha)
            .child(Picture::Remote(art.clone(), url.into()).paint(id, ARTWORK_RADIUS))
    };

    // Eight silky travelling bokeh sparks moving continuously by wall-clock phase.
    let sparks = (0..8).map(|i| {
        let phase = (flow + i as f32 * 0.125) % 1.;
        let wave = (phase * std::f32::consts::PI).sin().max(0.);
        let x = -side * 0.26 + side * 0.52 * phase;
        let y = ((phase * 2.2 + i as f32 * 0.7) * std::f32::consts::PI).sin() * (side * 0.11);
        let dot = 5. + 10. * wave;
        div()
            .absolute()
            .left(px(side / 2. + x - dot / 2.))
            .top(px(side / 2. + y - dot / 2.))
            .size(px(dot))
            .rounded_full()
            .bg(if wave > 0.6 {
                white().opacity(0.86 * wave * split)
            } else {
                light.opacity(0.78 * wave * split)
            })
            .shadow(vec![
                BoxShadow::new(px(0.), px(0.), light.opacity(0.72 * wave * split))
                    .blur_radius(px(10.)),
            ])
    });

    Some(
        div()
            .relative()
            .w(px(side))
            .h(px(side))
            .rounded(px(ARTWORK_RADIUS + 4.))
            .overflow_hidden()
            .opacity(scrim_alpha)
            // Seamless dual-tone ambient backdrop so the static cover never peeks through.
            .bg(back.opacity(0.95))
            .child(
                div()
                    .absolute()
                    .inset_0()
                    .bg(linear_gradient(
                        110.,
                        linear_color_stop(accent.opacity(0.42 * split), 0.),
                        linear_color_stop(light.opacity(0.32 * split), 1.),
                    )),
            )
            // Wide soft energy ribbon linking both covers.
            .child(
                div()
                    .absolute()
                    .left(px(side * 0.08))
                    .right(px(side * 0.08))
                    .top(px(side * 0.39))
                    .h(px(side * 0.22))
                    .rounded_full()
                    .bg(light.opacity(0.26 * split))
                    .shadow(vec![
                        BoxShadow::new(px(0.), px(0.), accent.opacity(0.62 * split))
                            .blur_radius(px(30.)),
                    ]),
            )
            // Bright flowing core streak.
            .child(
                div()
                    .absolute()
                    .left(px(side * 0.16))
                    .right(px(side * 0.16))
                    .top(px(side * 0.49))
                    .h(px(5.))
                    .rounded_full()
                    .bg(white().opacity(0.55 * split)),
            )
            .children(sparks)
            // Outgoing cover (glides smoothly left & shrinks gently).
            .child(
                div()
                    .absolute()
                    .left(px(side / 2. - card_out / 2. - spread))
                    .top(px(side / 2. - card_out / 2.))
                    .child(cover_card(
                        "crossfade-hero-outgoing",
                        outgoing,
                        card_out,
                        out_alpha,
                        accent,
                    )),
            )
            // Incoming cover (glides from right & expands smoothly to fill center).
            .child(
                div()
                    .absolute()
                    .left(px(side / 2. - card_in / 2. + spread))
                    .top(px(side / 2. - card_in / 2.))
                    .child(cover_card(
                        "crossfade-hero-incoming",
                        incoming,
                        card_in,
                        in_alpha,
                        light,
                    )),
            )
            .into_any_element(),
    )
}

/// Overlay fallback for non-Classic styles (Expressive, Apple Music, SoundCloud), with a soft scrim
/// centered over the artwork region so no underlying static cover peeks out.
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
