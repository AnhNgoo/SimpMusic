use super::{Asked, LibraryPage};
use crate::{
    api,
    components::{
        icon_button::IconButton,
        media_row::{MediaRow, RowKind},
        text::Text,
        text_field::ListSearchField,
    },
    icons::Icon,
    models::track::Track,
    t,
    theme::{Theme, metrics::MINI_PLAYER_CLEARANCE},
    ui::session,
};
use gpui_kit::{base::TestSupportExt as _, prelude::*, *};
use std::rc::Rc;

fn matches(track: &Track, query: &str) -> bool {
    let query = query.trim().to_lowercase();
    query.is_empty()
        || track.title.to_lowercase().contains(&query)
        || track.artist_names().to_lowercase().contains(&query)
}

impl LibraryPage {
    fn shown_device_audio(&self) -> Vec<Track> {
        self.device_audio
            .iter()
            .flat_map(|tracks| tracks.iter())
            .filter(|track| matches(track, &self.device_audio_query))
            .cloned()
            .collect()
    }

    fn reset_device_audio_rows(&mut self) {
        self.device_audio_rows =
            ListState::new(self.shown_device_audio().len(), ListAlignment::Top, px(60.));
    }

    pub(super) fn read_device_audio(&mut self, cx: &mut Context<Self>) {
        self.device_audio = None;
        self.reset_device_audio_rows();
        self.ask(Asked::DeviceAudio, api::library::device_audio, cx, |page, result, cx| {
            page.device_audio = Some(Rc::new(match result {
                Ok(tracks) => tracks,
                Err(error) => {
                    session::fail(error, cx);
                    Vec::new()
                }
            }));
            page.reset_device_audio_rows();
            cx.notify();
        });
        cx.notify();
    }

    fn play_device_audio(&mut self, id: &str, cx: &mut Context<Self>) {
        let Some(client) = session::client(cx) else { return };
        let request = api::library::play_device_audio(&client, id, &self.device_audio_query);
        self.device_audio_playing = cx.spawn(async move |_, cx| {
            if let Err(error) = request.await {
                cx.update(|cx| session::fail(error, cx));
            }
        });
    }

    pub(super) fn device_audio_tab(&self, cx: &mut Context<Self>) -> AnyElement {
        let page = cx.weak_entity();
        let query = ListSearchField::new("device-audio-search", self.device_audio_query.clone())
            .on_change(move |query, _, cx| {
                let _ = page.update(cx, |page, cx| {
                    page.device_audio_query = query;
                    page.reset_device_audio_rows();
                    cx.notify();
                });
            });
        let toolbar = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .px(px(16.))
            .child(div().flex_1().min_w_0().child(query))
            .child(
                IconButton::new("device-audio-refresh", Icon::Refresh, t!(device_audio_refresh))
                    .on_click(cx.listener(|page, _, _, cx| page.read_device_audio(cx))),
            );
        let tracks = Rc::new(self.shown_device_audio());
        let body = if self.device_audio.is_none() {
            super::super::waiting("device-audio-loading", cx)
        } else if tracks.is_empty() {
            div()
                .p(px(24.))
                .child(Text::new(t!(device_audio_empty)).color(Theme::current(cx).scheme.on_surface))
                .into_any_element()
        } else {
            let page = cx.weak_entity();
            let playing = session::playing(cx)
                .read(cx)
                .player
                .as_ref()
                .filter(|player| player.is_playing)
                .and_then(|player| player.video_id.clone());
            list(self.device_audio_rows.clone(), move |index, _, _cx| {
                let Some(track) = tracks.get(index) else { return Empty.into_any_element() };
                let (id, page) = (track.video_id.clone(), page.clone());
                MediaRow::new(("device-audio-track", index), RowKind::Song, track.title.clone())
                    .position(index + 1)
                    .subtitle(track.artist_names())
                    .playing(playing.as_deref() == Some(&track.video_id))
                    .on_open(move |_, _, cx| {
                        let _ = page.update(cx, |page, cx| page.play_device_audio(&id, cx));
                    })
                    .into_any_element()
            })
            .size_full()
            .into_any_element()
        };
        div()
            .id("device-audio-tab")
            .test_support()
            .size_full()
            .pt(px(self.bar_height))
            .pb(px(MINI_PLAYER_CLEARANCE))
            .flex()
            .flex_col()
            .child(toolbar)
            .child(div().flex_1().min_h_0().child(body))
            .into_any_element()
    }
}
