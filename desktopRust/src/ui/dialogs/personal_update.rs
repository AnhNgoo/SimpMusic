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

//! The personal Windows channel. Installation always requires an explicit action.
use super::{action, gone};
use crate::{
    api::{self, services::PersonalUpdate as State},
    components::dialog::AlertDialog,
    t,
    ui::session,
};
use gpui_kit::*;
use std::{path::Path, time::Duration};

pub(super) struct PersonalUpdate {
    open: bool,
    state: State,
    task: Option<Task<()>>,
}

impl PersonalUpdate {
    pub(super) fn new(cx: &mut Context<Self>) -> Self {
        let mut dialog = Self {
            open: true,
            state: State::default(),
            task: None,
        };
        dialog.request(false, cx);
        dialog
    }

    fn close(&mut self, cx: &mut Context<Self>) {
        if self.state.busy() {
            self.cancel(cx);
        }
        self.open = false;
        self.task = None;
        cx.notify();
    }

    fn cancel(&mut self, cx: &mut Context<Self>) {
        let Some(client) = session::client(cx) else {
            return;
        };
        self.task = Some(cx.spawn(async move |this, cx| {
            let answer = api::services::cancel_personal_update(&client).await;
            let _ = this.update(cx, |this, cx| {
                if let Ok(state) = answer {
                    this.state = state;
                } else {
                    this.state.phase = "cancelled".into();
                }
                cx.notify();
            });
        }));
        cx.notify();
    }

    fn request(&mut self, download: bool, cx: &mut Context<Self>) {
        let Some(client) = session::client(cx) else {
            self.state.phase = "error".into();
            self.state.error = Some("network_error".into());
            cx.notify();
            return;
        };
        self.state.phase = if download { "downloading" } else { "checking" }.into();
        self.state.error = None;
        let request = if download {
            api::services::download_personal_update(&client)
        } else {
            api::services::check_personal_update(&client)
        };
        self.task = Some(cx.spawn(async move |this, cx| {
            let mut answer = request.await;
            loop {
                let busy = answer.as_ref().is_ok_and(State::busy);
                if this
                    .update(cx, |this, cx| {
                        match answer {
                            Ok(state) => this.state = state,
                            Err(_) => {
                                this.state.phase = "error".into();
                                this.state.error = Some("network_error".into());
                            }
                        }
                        cx.notify();
                    })
                    .is_err()
                    || !busy
                {
                    break;
                }
                cx.background_executor()
                    .timer(Duration::from_millis(300))
                    .await;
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
            "ready" => t!(ag_update_ready).into(),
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
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let (me, id) = (cx.weak_entity(), cx.entity_id());
        let act = |act: fn(&mut Self, &mut Context<Self>)| {
            let me = me.clone();
            move |_: &mut Window, cx: &mut App| {
                let _ = me.update(cx, act);
            }
        };
        let mut dialog = AlertDialog::new("personal-windows-update", t!(ag_update_title))
            .open(self.open)
            .text(self.message())
            .on_dismiss(act(Self::close))
            .on_closed(move |_, cx| gone(id, cx));
        if self.state.busy() {
            dialog = dialog.action(action(t!(cancel), cx, act(Self::cancel)));
        } else {
            dialog = dialog.action(action(t!(ok), cx, act(Self::close)));
            dialog = match self.state.phase.as_str() {
                "available" => dialog.action(action(
                    t!(download),
                    cx,
                    act(|this, cx| this.request(true, cx)),
                )),
                "ready" | "installer_opened" if self.state.installer_path.is_some() => dialog
                    .action(action(
                        t!(ag_update_open_installer),
                        cx,
                        act(|this, cx| {
                            if let Some(path) = &this.state.installer_path {
                                cx.open_with_system(Path::new(path));
                                this.state.phase = "installer_opened".into();
                                cx.notify();
                            }
                        }),
                    )),
                _ => dialog.action(action(
                    t!(ag_update_retry),
                    cx,
                    act(|this, cx| this.request(false, cx)),
                )),
            };
        }
        dialog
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
    use super::{State, percent};
    #[test]
    fn only_active_transfers_are_busy_and_progress_is_bounded() {
        for phase in ["checking", "downloading", "verifying"] {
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
