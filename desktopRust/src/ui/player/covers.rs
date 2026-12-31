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
    theme::metrics::ARTWORK_RADIUS,
    ui::session,
};
use gpui_kit::{prelude::*, *};

/// Shared dual-cover crossfade stage inspired by Nhac Nheo (baotrq/project-2b) and Apple Music AutoMix.
/// Driven by real audio blend progress (0..1) and gated by `keys::CROSSFADE_COVER_UI`.
pub(super) fn hero_stage(now: &Entity<NowPlaying>, side: f32, cx: &mut App) -> Option<AnyElement> {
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
    let p = state.player.crossfade_progress.clamp(0., 1.);
    // Smooth open (0..0.22), hold/blend (0.22..0.78), settle back to center (0.78..1.0).
    let ease = |t: f32| {
        let t = t.clamp(0., 1.);
        t * t * (3. - 2. * t)
    };
    let split = if p < 0.22 {
        ease(p / 0.22)
    } else if p > 0.78 {
        ease((1. - p) / 0.22)
    } else {
        1.
    };
    let settle = if p > 0.78 { ease((p - 0.78) / 0.22) } else { 0. };
    let scrim_alpha = if p < 0.14 {
        ease(p / 0.14)
    } else if p > 0.88 {
        ease((1. - p) / 0.12)
    } else {
        1.
    };
    let side = side.max(160.);
    let card_out = side * (0.46 + 0.34 * (1. - split) * (1. - p));
    let card_in = side * (0.46 + 0.50 * settle);
    let spread = side * 0.24 * split * (1. - settle);
    let out_alpha = (1. - ((p - 0.50) / 0.38).clamp(0., 1.)).clamp(0., 1.);
    let in_alpha = (0.45 + 0.55 * ease(p)).clamp(0., 1.);
    let art = session::artwork(cx);
    let accent = state.accent();
    let light = crate::components::crossfade_label::light(accent);
    let back = backdrop_color();

    let cover_card = |id: &'static str, url: String, size: f32, alpha: f32, glow: Hsla| {
        div()
            .w(px(size))
            .h(px(size))
            .rounded(px(ARTWORK_RADIUS))
            .overflow_hidden()
            .shadow(vec![
                BoxShadow::new(px(0.), px(6.), black().opacity(0.55 * alpha)).blur_radius(px(18.)),
                BoxShadow::new(px(0.), px(0.), glow.opacity(0.45 * alpha)).blur_radius(px(14.)),
            ])
            .opacity(alpha)
            .child(Picture::Remote(art.clone(), url.into()).paint(id, ARTWORK_RADIUS))
    };

    // Five travelling light sparks flowing outgoing (left) -> incoming (right).
    let sparks = (0..5).map(|i| {
        let phase = (p * 1.45 + i as f32 * 0.2) % 1.;
        let wave = (phase * std::f32::consts::PI).sin().max(0.);
        let x = -side * 0.20 + side * 0.40 * phase;
        let y = ((phase * 2.5 + i as f32) * std::f32::consts::PI).sin() * (side * 0.08);
        let dot = 6. + 8. * wave;
        div()
            .absolute()
            .left(px(side / 2. + x - dot / 2.))
            .top(px(side / 2. + y - dot / 2.))
            .size(px(dot))
            .rounded_full()
            .bg(if wave > 0.65 {
                white().opacity(0.85 * wave * split)
            } else {
                light.opacity(0.80 * wave * split)
            })
            .shadow(vec![
                BoxShadow::new(px(0.), px(0.), light.opacity(0.65 * wave * split))
                    .blur_radius(px(8.)),
            ])
    });

    Some(
        div()
            .relative()
            .w(px(side))
            .h(px(side))
            .rounded(px(ARTWORK_RADIUS + 4.))
            .overflow_hidden()
            // Solid opaque backdrop so the static cover underneath NEVER peeks through.
            .bg(back.opacity(0.96 * scrim_alpha))
            .child(
                div()
                    .absolute()
                    .inset_0()
                    .bg(linear_gradient(
                        135.,
                        linear_color_stop(accent.opacity(0.32 * split), 0.),
                        linear_color_stop(back.opacity(0.15), 1.),
                    )),
            )
            // Soft horizontal glow bridge between outgoing and incoming covers.
            .child(
                div()
                    .absolute()
                    .left(px(side * 0.12))
                    .right(px(side * 0.12))
                    .top(px(side * 0.42))
                    .h(px(side * 0.16))
                    .rounded_full()
                    .bg(light.opacity(0.28 * split))
                    .shadow(vec![
                        BoxShadow::new(px(0.), px(0.), accent.opacity(0.55 * split))
                            .blur_radius(px(26.)),
                    ]),
            )
            .children(sparks)
            // Outgoing cover (left).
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
            // Incoming cover (right -> settles smoothly to full center).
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

/// Overlay fallback for non-Classic styles (Expressive, Apple Music, SoundCloud), with a dark scrim
/// centered over the artwork region so no underlying static cover peeks out.
pub(super) fn hero_overlay(now: &Entity<NowPlaying>, width: f32, cx: &mut App) -> Option<AnyElement> {
    let side = (width - 40.).clamp(200., 360.);
    let stage = hero_stage(now, side, cx)?;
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
