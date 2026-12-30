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

//! Verified personal updates in a nonmodal panel, with installation deferred until playback is idle.
use super::{Host, gone};
use crate::{
    api::{self, services::PersonalUpdate as State},
    components::{
        button::{Button, ButtonKind},
        floating,
        progress::Progress,
        surface::Surface,
        text::Text,
    },
    t,
    theme::typography::Role,
    ui::session,
};
use gpui_kit::{prelude::FluentBuilder as _, *};
use std::{collections::HashSet, path::Path, time::Duration};

#[derive(Default)]
pub(super) struct AutomaticOffers(HashSet<String>);

impl AutomaticOffers {
    pub(super) fn take(
        &mut self,
        state: &State,
        enabled: bool,
        visible: bool,
        occupied: bool,
    ) -> bool {
        if !enabled
            || !visible
            || occupied
            || !matches!(state.phase.as_str(), "available" | "ready")
        {
            return false;
        }
        state
            .available_version
            .as_ref()
            .is_some_and(|version| self.0.insert(version.clone()))
    }
}

pub(super) fn idle(cx: &App) -> bool {
    cx.try_global::<session::Session>().is_some_and(|session| {
        session
            .playing
            .read(cx)
            .player
            .as_ref()
            .is_none_or(|player| !player.is_playing)
    })
}

pub(super) fn watch(cx: &mut Context<Host>) -> Task<()> {
    cx.spawn(async move |host, cx| {
        loop {
            let Some(client) = cx.update(|cx| session::client(cx)) else {
                cx.background_executor().timer(Duration::from_secs(2)).await;
                continue;
            };
            let status = api::services::personal_update(&client).await;
            if let Ok(state) = status
                && matches!(state.phase.as_str(), "available" | "ready")
                && let Ok(settings) = api::settings::read(&client, None).await
            {
                let _ = host.update(cx, |host, cx| {
                    let occupied = !host.open.is_empty()
                        || host.raised.any()
                        || host.logins.from_name.is_some();
                    if host.personal_offers.take(
                        &state,
                        settings.on(crate::models::settings::keys::AUTO_CHECK_FOR_UPDATES),
                        crate::platform::is_on_screen(cx),
                        occupied,
                    ) {
                        let view = cx.new(|cx| PersonalUpdate::offered(state, cx));
                        host.personal_panel = Some(view.entity_id());
                        host.open.push(view.into());
                        cx.notify();
                    }
                });
            }
            if cx.update(|cx| session::is_over(cx)) {
                return;
            }
            cx.background_executor().timer(Duration::from_secs(5)).await;
        }
    })
}

pub(super) struct PersonalUpdate {
    state: State,
    task: Option<Task<()>>,
    handed_off: bool,
}

impl PersonalUpdate {
    pub(super) fn new(cx: &mut Context<Self>) -> Self {
        let mut dialog = Self {
            state: State::default(),
            task: None,
            handed_off: false,
        };
        dialog.request(cx);
        dialog
    }

    pub(super) fn offered(state: State, cx: &mut Context<Self>) -> Self {
        let mut dialog = Self {
            state,
            task: None,
            handed_off: false,
        };
        if let Some(client) = session::client(cx) {
            dialog.follow_request(api::services::personal_update(&client), cx);
        }
        dialog
    }

    fn close(&mut self, cx: &mut Context<Self>) {
        if self.state.busy()
            && let Some(client) = session::client(cx)
        {
            cx.spawn(async move |_, _| {
                let _ = api::services::cancel_personal_update(&client).await;
            })
            .detach();
        }
        self.task = None;
        cx.notify();
        gone(cx.entity_id(), cx);
    }

    fn request(&mut self, cx: &mut Context<Self>) {
        let Some(client) = session::client(cx) else {
            self.state.phase = "error".into();
            self.state.error = Some("network_error".into());
            cx.notify();
            return;
        };
        self.state.phase = "checking".into();
        self.state.error = None;
        let request = api::services::check_personal_update(&client);
        self.follow_request(request, cx);
    }

    fn follow_request(&mut self, request: api::Request<State>, cx: &mut Context<Self>) {
        self.task = Some(cx.spawn(async move |this, cx| {
            let mut answer = request.await;
            loop {
                let action = this
                    .update(cx, |this, cx| {
                        match answer {
                            Ok(state) => this.state = state,
                            Err(_) => {
                                this.state.phase = "error".into();
                                this.state.error = Some("network_error".into());
                            }
                        }
                        if matches!(this.state.phase.as_str(), "available" | "ready")
                            && let Some(version) = &this.state.available_version
                        {
                            super::host(cx).update(cx, |host, _| {
                                host.personal_offers.0.insert(version.clone());
                            });
                        }
                        let action = match this.state.phase.as_str() {
                            "available" => 1,
                            "ready" if !this.handed_off && this.state.error.is_none() => {
                                if crate::platform::is_on_screen(cx) && idle(cx) {
                                    if this.state.installer_path.is_some() {
                                        this.handed_off = true;
                                        2
                                    } else {
                                        0
                                    }
                                } else {
                                    0
                                }
                            }
                            _ => 0,
                        };
                        let keep_waiting =
                            this.state.busy() || (this.state.phase == "ready" && !this.handed_off);
                        cx.notify();
                        (action, keep_waiting)
                    })
                    .ok();
                let Some((action, waiting)) = action else {
                    break;
                };
                if action == 1 {
                    let Some(client) = cx.update(|cx| session::client(cx)) else {
                        break;
                    };
                    answer = api::services::download_personal_update(&client).await;
                    continue;
                }
                if action == 2 {
                    let Some(client) = cx.update(|cx| session::client(cx)) else {
                        break;
                    };
                    answer = api::services::install_personal_update(&client).await;
                    continue;
                }
                if !waiting {
                    break;
                }
                cx.background_executor()
                    .timer(Duration::from_millis(300))
                    .await;
                let Some(client) = cx.update(|cx| session::client(cx)) else {
                    break;
                };
                answer = api::services::personal_update(&client).await;
            }
        }));
        cx.notify();
    }

    fn message(&self) -> String {
        match self.state.phase.as_str() {
            "checking" | "idle" => t!(ag_update_checking).into(),
            "current" => t!(ag_update_current, self.state.current_version),
            "available" => {
                let available = self.state.available_version.as_deref().unwrap_or_default();
                if self.state.current_version.is_empty() {
                    t!(ag_update_available, available)
                } else {
                    t!(
                        ag_update_available_versions,
                        self.state.current_version,
                        available
                    )
                }
            }
            "downloading" => t!(
                ag_update_downloading,
                percent(self.state.downloaded, self.state.total)
            )
            .replace("%%", "%"),
            "verifying" => t!(ag_update_verifying).into(),
            "ready" if self.state.error.as_deref() == Some("install_failed") => {
                t!(ag_update_install_fallback).into()
            }
            "ready" => t!(ag_update_waiting_idle).into(),
            "installing" => t!(ag_update_installing).into(),
            "staged" => t!(ag_update_staged).into(),
            "installer_opened" => t!(ag_update_installer_opened).into(),
            "cancelled" => t!(ag_update_cancelled).into(),
            _ => match self.state.error.as_deref() {
                Some("not_configured") => t!(ag_update_not_configured),
                Some("invalid_feed") => t!(ag_update_invalid_feed),
                Some("invalid_package") => t!(ag_update_invalid_package),
                Some("timeout") => t!(ag_update_timeout),
                _ => t!(ag_update_network_error),
            }
            .into(),
        }
    }
}

impl Render for PersonalUpdate {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let me = cx.weak_entity();
        let message = self.message();
        let phase = self.state.phase.clone();
        let busy = self.state.busy();
        let progress = percent(self.state.downloaded, self.state.total) as f32 / 100.;
        let retry = matches!(phase.as_str(), "cancelled" | "error");
        let open_installer = (phase == "installer_opened"
            || (phase == "ready" && self.state.error.as_deref() == Some("install_failed")))
            && self.state.installer_path.is_some();
        let close = me.clone();
        let try_again = me.clone();
        let install = me.clone();
        let width = (f32::from(window.viewport_size().width) - 32.).clamp(240., 440.);
        let left = (f32::from(window.viewport_size().width) - width - 16.).max(0.);
        floating(
            div()
                .absolute()
                .left(px(left))
                .top(px(64.))
                .occlude()
                .child(
                    Surface::new().radius(24.).elevation(3.).child(
                        div()
                            .flex()
                            .flex_col()
                            .gap_4()
                            .p_6()
                            .w(px(width))
                            .child(Text::new(t!(ag_update_title)).role(Role::TitleLarge))
                            .child(Text::new(message.clone()))
                            .when(busy, |view| {
                                view.child(if phase == "downloading" {
                                    Progress::linear("update-progress", t!(ag_update_title))
                                        .progress(progress)
                                } else {
                                    Progress::linear("update-progress", t!(ag_update_title))
                                })
                            })
                            .child(
                                div()
                                    .flex()
                                    .justify_end()
                                    .gap_2()
                                    .child(
                                        Button::new(
                                            "update-close",
                                            if busy { t!(cancel) } else { t!(ok) },
                                        )
                                        .kind(ButtonKind::Text)
                                        .on_click(
                                            move |_, _, cx| {
                                                let _ = close.update(cx, Self::close);
                                            },
                                        ),
                                    )
                                    .when(retry, |view| {
                                        view.child(
                                            Button::new("update-retry", t!(ag_update_retry))
                                                .on_click(move |_, _, cx| {
                                                    let _ = try_again.update(cx, Self::request);
                                                }),
                                        )
                                    })
                                    .when(open_installer, |view| {
                                        view.child(
                                            Button::new(
                                                "update-installer",
                                                t!(ag_update_open_installer),
                                            )
                                            .on_click(
                                                move |_, _, cx| {
                                                    let _ = install.update(cx, |this, cx| {
                                                        if let Some(path) =
                                                            &this.state.installer_path
                                                        {
                                                            cx.open_with_system(Path::new(path));
                                                        }
                                                    });
                                                },
                                            ),
                                        )
                                    }),
                            ),
                    ),
                ),
            100,
        )
    }
}

fn percent(downloaded: i64, total: i64) -> i64 {
    if total <= 0 {
        0
    } else {
        ((downloaded.max(0) as i128 * 100 / total as i128).min(100)) as i64
    }
}

#[cfg(test)]
mod tests {
    use super::{AutomaticOffers, State, percent};
    #[test]
    fn automatic_panel_waits_for_foreground_and_offers_each_release_once() {
        let mut offers = AutomaticOffers::default();
        let release = State {
            phase: "available".into(),
            available_version: Some("2.9.0.8".into()),
            ..State::default()
        };
        assert!(!offers.take(&release, false, true, false));
        assert!(!offers.take(&release, true, false, false));
        assert!(!offers.take(&release, true, true, true));
        assert!(offers.take(&release, true, true, false));
        assert!(!offers.take(&release, true, true, false));
        let newer = State {
            available_version: Some("2.9.0.9".into()),
            ..release
        };
        assert!(offers.take(&newer, true, true, false));
        let error = State {
            phase: "error".into(),
            available_version: Some("2.9.0.10".into()),
            ..State::default()
        };
        assert!(!offers.take(&error, true, true, false));
    }
    #[test]
    fn only_active_transfers_are_busy_and_progress_is_bounded() {
        for phase in ["checking", "downloading", "verifying", "installing"] {
            assert!(
                State {
                    phase: phase.into(),
                    ..State::default()
                }
                .busy()
            );
        }
        for phase in [
            "idle",
            "error",
            "cancelled",
            "available",
            "ready",
            "installer_opened",
            "current",
            "staged",
        ] {
            assert!(
                !State {
                    phase: phase.into(),
                    ..State::default()
                }
                .busy()
            );
        }
        assert_eq!(percent(50, 100), 50);
        assert_eq!(percent(8, 0), 0);
        assert_eq!(percent(-1, 100), 0);
        assert_eq!(percent(i64::MAX, 1), 100);
    }
}
