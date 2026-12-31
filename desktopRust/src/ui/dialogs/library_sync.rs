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

//! "Library sync" (LibrarySync.jvm.kt with LibrarySyncHostViewModel).

use super::{
    action, gone, host,
    login_sync::{scan, waiting},
    tell,
};
use crate::{
    api::{self, Client, Request},
    components::{
        dialog::AlertDialog,
        sync::{OtherSettings, PeerRow, ProblemBox, sync_column},
        text::Text,
    },
    models::sync::{LibrarySync, Pairing, Peer, Problem},
    t,
    theme::typography::Role,
    ui::{
        pages::settings::{open_link, synced_ago},
        session,
    },
};
use gpui_kit::*;

const NETWORK_SETTINGS: &str = "ms-settings:network-status";

pub(super) struct PairedPhones {
    open: bool,
    state: LibrarySync,
    /// The phone about to be removed, and whether that is still being asked.
    removing: Option<(Peer, bool)>,
    remote: Option<api::sync::RemotePlayback>,
    _remote_task: Task<()>,
}

impl PairedPhones {
    pub(super) fn new(cx: &mut Context<Self>) -> Self {
        let host = host(cx);
        cx.observe(&host, |dialog, host, cx| {
            let state = &host.read(cx).library_sync;
            if dialog.open && dialog.state != *state {
                dialog.state = state.clone();
                cx.notify();
            }
        })
        .detach();
        let mut dialog = Self {
            open: true,
            state: host.read(cx).library_sync.clone(),
            removing: None,
            remote: None,
            _remote_task: Task::ready(()),
        };
        dialog.refresh_remote(cx);
        // It may take a while on Windows, and nothing waits for it.
        post(api::sync::check_network, cx);
        if dialog.state.peers.is_empty() {
            dialog.pair(cx);
        }
        dialog
    }

    fn refresh_remote(&mut self, cx: &mut Context<Self>) {
        let Some(client) = session::client(cx) else {
            return;
        };
        let client = client.clone();
        self._remote_task = cx.spawn(async move |this, cx| {
            loop {
                let alive = this
                    .read_with(cx, |dialog, _| dialog.open)
                    .unwrap_or(false);
                if !alive {
                    break;
                }
                let result = api::sync::remote_playback(&client).await;
                if let Ok(remote) = result {
                    let _ = this.update(cx, |dialog, cx| {
                        let next = (!remote.video_id.is_empty()).then_some(remote);
                        if dialog.remote != next {
                            dialog.remote = next;
                            cx.notify();
                        }
                    });
                }
                cx.background_executor()
                    .timer(std::time::Duration::from_secs(2))
                    .await;
            }
        });
    }

    fn pair(&self, cx: &mut Context<Self>) {
        tell(cx, api::sync::pair);
    }

    /// Back to the list; the code stops being valid.
    fn stop_pairing(&self, cx: &mut Context<Self>) {
        tell(cx, api::sync::stop_pairing);
    }

    fn close(&mut self, cx: &mut Context<Self>) {
        self.open = false;
        self.stop_pairing(cx);
        cx.notify();
    }

    /// Leaves the code for the list, or altogether while there is no list.
    fn cancel_pairing(&mut self, cx: &mut Context<Self>) {
        if self.state.peers.is_empty() {
            self.close(cx);
        } else {
            self.stop_pairing(cx);
        }
    }

    fn remove(&mut self, cx: &mut Context<Self>) {
        if let Some((peer, asked)) = &mut self.removing
            && std::mem::take(asked)
        {
            post(|client| api::sync::remove_phone(client, &peer.id), cx);
            cx.notify();
        }
    }

    fn keep(&mut self, cx: &mut Context<Self>) {
        if let Some((_, asked)) = &mut self.removing {
            *asked = false;
            cx.notify();
        }
    }

    /// Taken over, the settings start the server again, and this dialog with it.
    fn settle(&mut self, apply: bool, cx: &mut Context<Self>) {
        post(|client| api::sync::answer_settings(client, apply), cx);
        if apply {
            self.open = false;
            cx.notify();
        }
    }
}

/// What takes its time, or nobody waits for. Playback goes on meanwhile.
fn post(request: impl FnOnce(&Client) -> Request<()>, cx: &mut App) {
    let Some(client) = session::client(cx) else {
        return session::toast(t!(unavailable), cx);
    };
    let told = request(&client.patient());
    cx.spawn(async move |cx| {
        if let Err(error) = told.await {
            cx.update(|cx| session::fail(error, cx));
        }
    })
    .detach();
}

impl Render for PairedPhones {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let (me, id) = (cx.weak_entity(), cx.entity_id());
        let act = |act: fn(&mut Self, &mut Context<Self>)| {
            let me = me.clone();
            move |_: &mut Window, cx: &mut App| {
                let _ = me.update(cx, act);
            }
        };
        let body = Body {
            state: self.state.clone(),
            remote: self.remote.clone(),
            dialog: cx.weak_entity(),
            now: jiff::Timestamp::now().as_millisecond(),
        };
        let mut dialog = AlertDialog::new("library-sync-dialog", t!(sync_devices_title))
            .open(self.open)
            .on_dismiss(act(Self::close))
            .on_closed(move |_, cx| gone(id, cx))
            .child(move || body.clone());
        let pair = act(|dialog, cx| dialog.pair(cx));
        dialog = match self.state.pairing {
            Pairing::NoNetwork | Pairing::Failed { .. } => {
                dialog.action(action(t!(login_sync_new_code), cx, pair))
            }
            Pairing::Idle => {
                let label = if self.state.peers.is_empty() {
                    t!(library_sync_pair_phone)
                } else {
                    t!(library_sync_pair_another)
                };
                dialog.action(action(label, cx, pair))
            }
            _ => dialog,
        };
        dialog = dialog.action(match self.state.pairing {
            Pairing::Paired { .. } => action(t!(ok), cx, act(|dialog, cx| dialog.stop_pairing(cx))),
            Pairing::Idle => action(t!(ok), cx, act(Self::close)),
            _ => action(t!(cancel), cx, act(Self::cancel_pairing)),
        });
        let removing = self.removing.as_ref().map(|(peer, asked)| {
            let name = peer.name.as_str();
            AlertDialog::new("library-sync-remove", t!(library_sync_remove_title, name))
                .open(*asked)
                .on_dismiss(act(Self::keep))
                .text(t!(library_sync_remove_message, name))
                .action(action(t!(cancel), cx, act(Self::keep)))
                .action(action(t!(library_sync_remove), cx, act(Self::remove)))
        });
        div().child(dialog).children(removing)
    }
}

#[derive(Clone, IntoElement)]
struct Body {
    state: LibrarySync,
    remote: Option<api::sync::RemotePlayback>,
    dialog: WeakEntity<PairedPhones>,
    now: i64,
}

impl RenderOnce for Body {
    fn render(self, window: &mut Window, _: &mut App) -> impl IntoElement {
        let line = |text: SharedString, role| Text::new(text).role(role);
        let column = sync_column(window);
        let blocked = (self.state.problem == Some(Problem::WindowsPublicNetwork)).then(|| {
            ProblemBox::new(t!(library_sync_windows_public))
                .action(t!(library_sync_open_network_settings), |_, cx| {
                    open_link(NETWORK_SETTINGS, cx)
                })
        });
        match &self.state.pairing {
            Pairing::Starting => column.child(waiting()),
            Pairing::Waiting { invite } => column
                .children(scan(
                    invite,
                    t!(library_sync_desktop_instructions).into(),
                    api::sync::select_pairing_address,
                ))
                .children(blocked),
            Pairing::NoNetwork => {
                column.child(line(t!(login_sync_no_network).into(), Role::BodyMedium))
            }
            Pairing::Failed { problem, message } => {
                column.child(ProblemBox::new(if *problem == Problem::PortInUse {
                    t!(library_sync_port_in_use).to_owned()
                } else {
                    t!(library_sync_failed, message.as_str())
                }))
            }
            Pairing::Paired { name } => column
                .child(line(
                    t!(library_sync_paired_with, name.as_str()).into(),
                    Role::BodyMedium,
                ))
                .child(line(
                    t!(library_sync_first_sync_desktop).into(),
                    Role::BodySmall,
                )),
            Pairing::Idle => self.list(column, blocked),
        }
    }
}

impl Body {
    fn list(&self, column: Div, blocked: Option<ProblemBox>) -> Div {
        let peers = self.state.peers.iter().map(|peer| {
            let synced = match peer.last_sync_at {
                Some(at) => t!(
                    library_sync_peer_synced,
                    peer.os.as_str(),
                    synced_ago(at, self.now)
                ),
                None => t!(library_sync_peer_not_synced, peer.os.as_str()),
            };
            let (dialog, asked) = (self.dialog.clone(), peer.clone());
            PeerRow::new(
                format!("peer-{}", peer.id),
                peer.name.clone(),
                synced,
                move |_, cx| {
                    let _ = dialog.update(cx, |dialog, cx| {
                        dialog.removing = Some((asked.clone(), true));
                        cx.notify();
                    });
                },
            )
        });
        let settings = self.state.settings.as_ref().map(|settings| {
            let settle = |apply| {
                let dialog = self.dialog.clone();
                move |_: &mut Window, cx: &mut App| {
                    let _ = dialog.update(cx, |dialog, cx| dialog.settle(apply, cx));
                }
            };
            OtherSettings::new(
                settings.from_name.clone(),
                settings
                    .keys
                    .iter()
                    .map(|key| setting_label(key).into())
                    .collect(),
                settle(false),
                settle(true),
            )
        });
        let remote_card = self.remote.as_ref().map(|remote| {
            let track = crate::models::track::Track {
                album: None,
                artists: Some(
                    remote
                        .artists
                        .iter()
                        .map(|name| crate::models::track::Artist {
                            id: None,
                            name: name.clone(),
                        })
                        .collect(),
                ),
                duration: None,
                duration_seconds: Some((remote.duration_ms / 1000) as i32),
                is_available: true,
                is_explicit: false,
                like_status: None,
                thumbnails: remote.artwork_url.as_ref().map(|url| {
                    vec![crate::models::track::Thumbnail {
                        height: 544,
                        width: 544,
                        url: url.clone(),
                    }]
                }),
                title: remote.title.clone(),
                video_id: remote.video_id.clone(),
                video_type: None,
                category: None,
                feedback_tokens: None,
                result_type: None,
                year: None,
                views: None,
                queue_source: crate::models::track::QueueSource::default(),
                row_id: 0,
                row: None,
            };
            let artists = remote.artists.join(", ");
            let label = t!(sync_playback_listening_on, remote.device_name.as_str());
            let pos = crate::models::player::format_duration(remote.position_ms.max(0));
            let dur = crate::models::player::format_duration(remote.duration_ms.max(0));
            let status = if remote.is_playing {
                format!("{pos} / {dur}")
            } else {
                format!("{pos} / {dur} · ||")
            };
            let resume_ms = remote.position_ms;
            let dur_ms = remote.duration_ms;
            let dialog = self.dialog.clone();
            let send_cmd = |cmd: &'static str| {
                move |_: &ClickEvent, _: &mut Window, cx: &mut App| {
                    if let Some(client) = session::client(cx) {
                        api::sync::remote_command(&client, cmd, None);
                    }
                }
            };
            div()
                .w_full()
                .rounded(px(14.))
                .p(px(12.))
                .bg(rgba(0x1f2937aa))
                .flex()
                .flex_col()
                .gap(px(6.))
                .child(Text::new(label).role(Role::LabelLarge))
                .child(
                    Text::new(if artists.is_empty() {
                        remote.title.clone()
                    } else {
                        format!("{} — {artists}", remote.title)
                    })
                    .role(Role::BodyMedium),
                )
                .child(Text::new(status).role(Role::BodySmall))
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .child(
                            crate::components::button::Button::new("sync-remote-prev", "⏮")
                                .on_click(send_cmd("prev")),
                        )
                        .child(
                            crate::components::button::Button::new(
                                "sync-remote-play",
                                if remote.is_playing { "⏸" } else { "▶" },
                            )
                            .on_click(send_cmd("play_pause")),
                        )
                        .child(
                            crate::components::button::Button::new("sync-remote-next", "⏭")
                                .on_click(send_cmd("next")),
                        ),
                )
                .child(
                    crate::components::button::Button::new(
                        "sync-playback-continue",
                        t!(sync_playback_continue),
                    )
                    .on_click(move |_, _, cx| {
                        crate::ui::play::radio(track.clone(), cx);
                        if resume_ms > 1_000 && dur_ms > 0 {
                            let pct = ((resume_ms as f64 / dur_ms as f64) * 100.0)
                                .clamp(0.0, 100.0) as f32;
                            let video_id = Some(track.video_id.clone());
                            if let Some(client) = session::client(cx) {
                                let client = client.clone();
                                let timer = cx
                                    .background_executor()
                                    .timer(std::time::Duration::from_millis(900));
                                cx.spawn(async move |_| {
                                    timer.await;
                                    client.seek(pct, video_id);
                                })
                                .detach();
                            }
                        }
                        let _ = dialog.update(cx, |dialog, cx| dialog.close(cx));
                    }),
                )
        });
        column
            .children(remote_card)
            .children(peers)
            .children(settings)
            .children(blocked)
            .children(
                (self.state.problem == Some(Problem::PortInUse))
                    .then(|| ProblemBox::new(t!(library_sync_port_in_use))),
            )
            .child(Text::new(t!(sync_all_in_one_hint)).role(Role::BodySmall))
            .child(Text::new(t!(library_sync_desktop_footer)).role(Role::BodySmall))
    }
}

/// "lyrics_provider" as "Lyrics provider": the settings go by the names they are stored under, in every language.
fn setting_label(key: &str) -> String {
    let words = key.replace('_', " ");
    let mut letters = words.chars();
    letters.next().map_or_else(String::new, |first| {
        first.to_uppercase().chain(letters).collect()
    })
}

#[cfg(test)]
mod tests {
    use super::setting_label;

    #[test]
    fn a_stored_name_reads_as_words() {
        assert_eq!(setting_label("lyrics_provider"), "Lyrics provider");
        assert_eq!(setting_label("quality"), "Quality");
        assert_eq!(setting_label(""), "");
    }
}
