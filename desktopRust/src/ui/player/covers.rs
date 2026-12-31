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
    models::settings::keys,
    ui::session,
};
use gpui_kit::{prelude::*, *};

/// Full-size side-by-side dual-cover overlay inspired by Nhac Nheo (baotrq/project-2b).
/// Driven by real audio blend progress (0..1) and gated by `keys::CROSSFADE_COVER_UI`.
pub(super) fn hero_overlay(now: &Entity<NowPlaying>, width: f32, cx: &mut App) -> Option<AnyElement> {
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
    let split = if p < 0.22 {
        p / 0.22
    } else if p > 0.78 {
        ((1. - p) / 0.22).clamp(0., 1.)
    } else {
        1.
    };
    let side = (width * 0.42).clamp(110., 190.);
    let gap = 16. * split;
    let out_alpha = (1. - ((p - 0.55) / 0.45).clamp(0., 1.)).clamp(0., 1.);
    let in_alpha = (0.4 + 0.6 * p).clamp(0., 1.);
    let art = session::artwork(cx);
    let accent = state.accent();
    let cover_card = |id: &'static str, url: String, size: f32, alpha: f32| {
        crate::components::now_playing::cover(
            id,
            Picture::Remote(art.clone(), url.into()),
            size,
            crate::components::now_playing::Sleeve::Square,
            accent,
        )
        .opacity(alpha)
    };
    Some(
        div()
            .absolute()
            .top(px(72.))
            .left_0()
            .right_0()
            .h(px(side + 48.))
            .flex()
            .items_center()
            .justify_center()
            .child(
                div()
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(gap))
                    .child(
                        div()
                            .absolute()
                            .inset_0()
                            .rounded(px(32.))
                            .bg(accent.opacity(0.30 * split)),
                    )
                    .child(cover_card(
                        "crossfade-hero-outgoing",
                        outgoing,
                        side * (0.9 + 0.1 * (1. - p)),
                        out_alpha,
                    ))
                    .child(
                        div()
                            .size(px(12. + 10. * split))
                            .rounded_full()
                            .bg(accent.opacity(0.75 * split)),
                    )
                    .child(cover_card(
                        "crossfade-hero-incoming",
                        incoming,
                        side * (0.85 + 0.2 * p),
                        in_alpha,
                    )),
            )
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
