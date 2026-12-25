// SPDX-License-Identifier: AGPL-3.0-or-later

//! Following a turn this client did not start (grouse#62).
//! The facade, records and shared state stay in `lib.rs`; this module
//! contributes inherent `impl Core` methods only.
//!
//! The fork can hand a live HTTP run to the client that loads its chat.
//! Keep a run busy across transport loss until that rebind or a server probe
//! establishes what happened. Legacy servers and turns owned by another device
//! may only expose session/info. Follow those by polling and merging persisted
//! rows, without taking over the stream in a background refresh.

use super::*;

/// How often a followed run is asked about.
const FOLLOW_EVERY: std::time::Duration = std::time::Duration::from_secs(3);

/// One answer about a followed run.
struct RunProbe {
    /// The run the server reports for the chat; empty when it reports none.
    declared: String,
    updated_at: String,
    message_count: i64,
}

impl Core {
    /// A persisted crash marker is authoritative only for the matching run.
    /// A live id announced by a newer transport always wins.
    pub(crate) fn reconcile_interruption(&self, key: &str, value: &Value) {
        let mut state = self.inner.state.lock();
        if value.is_null() {
            state.interrupted_sessions.remove(key);
            return;
        }
        let Some(run) = value
            .get("runId")
            .and_then(Value::as_str)
            .filter(|id| !id.is_empty())
        else {
            return;
        };
        if !state.active_runs.contains_key(key) {
            state.interrupted_sessions.insert(key.to_string());
            return;
        }
        if state.unstreamed_runs.get(key).map(String::as_str) != Some(run) {
            return;
        }
        state.interrupted_sessions.insert(key.to_string());
        state.active_runs.remove(key);
        state.unstreamed_runs.remove(key);
        state.ended_runs.insert(key.to_string(), run.to_string());
        drop(state);
        self.inner
            .listener
            .on_active_run(key.to_string(), String::new());
        self.finish_turn(key, "interrupted", true);
    }

    /// A socket closing isn't a run end. An already acknowledged HTTP turn
    /// can be rebound, including one this client adopted on an earlier open.
    pub(crate) fn follow_disconnected_run(&self, key: &str) -> bool {
        if key.starts_with(crate::session::ROAM_PREFIX) {
            return false;
        }
        let run = {
            let state = self.inner.state.lock();
            if state.user_disconnect || state.advisor_followup.contains(key) {
                return false;
            }
            state.active_runs.get(key).cloned()
        };
        let Some(run) = run else { return false };
        self.follow_adopted_run(key, &run);
        true
    }

    /// Follow `run`, which a probe found running in `key`, until it ends.
    ///
    /// Only for a run nothing streams to this client. The first live row that
    /// arrives for `key` takes it off the list (`DispatchHost::accepts_chat`): a
    /// stream that reaches us ends with its own notification, and merging a
    /// replayed tail over rows that are still being written would cut off the
    /// message in progress (it is not on the server until it finishes).
    pub(crate) fn follow_adopted_run(&self, key: &str, run: &str) {
        {
            let mut state = self.inner.state.lock();
            if state.active_runs.get(key).map(String::as_str) != Some(run)
                || state.unstreamed_runs.get(key).map(String::as_str) == Some(run)
            {
                return;
            }
            state
                .unstreamed_runs
                .insert(key.to_string(), run.to_string());
        }
        self.note(format!(
            "run-follow {key} run={run}: no stream here, asking every {}s",
            FOLLOW_EVERY.as_secs()
        ));
        let core = self.clone();
        let key = key.to_string();
        let run = run.to_string();
        crate::roam::runtime().spawn(async move {
            core.follow_until_ended(&key, &run).await;
            let mut state = core.inner.state.lock();
            if state.unstreamed_runs.get(&key) == Some(&run) {
                state.unstreamed_runs.remove(&key);
            }
        });
    }

    /// Whether `key`'s turn is one being followed (it runs on another connection).
    pub(crate) fn follows_a_run(&self, key: &str) -> bool {
        self.inner.state.lock().unstreamed_runs.contains_key(key)
    }

    /// Whether a turn is being STREAMED into `key`'s store: the one state in
    /// which the store is newer than the server, so an open or a reload must
    /// keep it and only bind (`PaintPlan::bind_only`).
    ///
    /// A followed run is in flight but not streamed here. Its store holds
    /// nothing the server lacks, so it loads like any other chat. Treating it
    /// as streamed is what made a reload fetch nothing: found on a phone on
    /// 2026-12-09, where a roam chat that had adopted a run answered two
    /// reloads with "turn in flight — keeping the live store" and never showed
    /// the messages another client had sent.
    pub(crate) fn turn_streams_here(&self, key: &str) -> bool {
        let state = self.inner.state.lock();
        state.in_flight.contains(key) && !state.unstreamed_runs.contains_key(key)
    }

    async fn follow_until_ended(&self, key: &str, run: &str) {
        // The message count the store was last brought up to.
        let mut seen: Option<i64> = None;
        loop {
            tokio::time::sleep(FOLLOW_EVERY).await;
            if !self.follows(key, run) {
                return;
            }
            // A reconnect's load hands off the stream before Ready. Let it
            // finish first, and never interpret a failed probe as a run end.
            if !key.starts_with(crate::session::ROAM_PREFIX) && !self.connected() {
                continue;
            }
            let Some(probe) = self.probe_run(key).await else {
                continue;
            };
            // A stream, or the run's end, may have arrived while we asked.
            if !self.follows(key, run) {
                return;
            }
            let held = *seen.get_or_insert_with(|| {
                let state = self.inner.state.lock();
                state.message_counts.get(key).copied().unwrap_or(probe.message_count)
            });
            let running = probe.declared == run;
            if probe.message_count != held || !running {
                if !self.merge_tail(key).await {
                    continue; // not caught up: ask again before ending anything
                }
                seen = Some(probe.message_count);
                self.record_probe(key, &probe);
            }
            if running {
                continue;
            }
            // Other probes may start a run and never end one, because their
            // snapshot can predate the notification that reported it. This one
            // was asked for AFTER the server itself reported `run`, so an answer
            // without it can only mean the run is over.
            if !self.follows(key, run) {
                return;
            }
            self.note(format!(
                "run-follow {key} run={run}: the server no longer reports it, ending the turn"
            ));
            crate::session::DispatchHost::active_run(self, key.to_string(), String::new());
            // Another run may already have taken its place.
            self.adopt_probed_run(key, Some(probe.declared));
            return;
        }
    }

    /// Whether `run` is still the run being followed in `key`.
    fn follows(&self, key: &str, run: &str) -> bool {
        let state = self.inner.state.lock();
        !state.user_disconnect
            && state.active_runs.get(key).map(String::as_str) == Some(run)
            && state.unstreamed_runs.get(key).map(String::as_str) == Some(run)
    }

    /// Ask the server about `key`. `None` when the link is down, the request
    /// failed, or this server does not report runs at all.
    async fn probe_run(&self, key: &str) -> Option<RunProbe> {
        let owner = self.owner_for(key)?;
        let params = json!({ "sessionId": owner.wire_id(key) });
        let reply =
            crate::session::request(owner.as_ref(), "_goose/unstable/session/info", params)
                .await
                .ok()?;
        if !self.current_owner(key, &owner) {
            return None;
        }
        let session = reply.get("session")?;
        Some(RunProbe {
            declared: crate::session::dispatch::declared_run_in_info(session)?,
            updated_at: session
                .get("updatedAt")
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string(),
            message_count: session
                .pointer("/_meta/messageCount")
                .and_then(Value::as_i64)
                .unwrap_or(-1),
        })
    }

    /// Fetch `key`'s recent tail and merge it into the rows already held: the
    /// stale-cache open's load, with nothing repainted first.
    async fn merge_tail(&self, key: &str) -> bool {
        let Some(owner) = self.owner_for(key) else {
            return false;
        };
        // The folder the open itself loaded this chat with (`session/load` rewrites
        // the session's folder from what it is sent, so this must not differ). A
        // peer knows its own; the main wire's rule is `resolve_cwd`, which can
        // block on a probe and so runs off the runtime's workers.
        let known = owner.session_cwd(key).filter(|cwd| !cwd.is_empty());
        let cwd = match known {
            Some(cwd) => cwd,
            None if key.starts_with(crate::session::ROAM_PREFIX) => return false,
            None => {
                let core = self.clone();
                let key = key.to_string();
                tokio::task::spawn_blocking(move || core.resolve_cwd(&key))
                    .await
                    .unwrap_or_default()
            }
        };
        if cwd.is_empty() || !self.follows_a_run(key) {
            return false;
        }
        owner.reset_replay_gates();
        let store = self.store_for(key);
        crate::session::replay_session(
            owner.as_ref(),
            self,
            &store,
            key,
            &cwd,
            crate::session::ReplayAsk::for_mode(false, true),
            crate::session::ReplayIntent::Observe,
        )
        .await
        .is_ok()
    }

    /// The store now holds what `probe` counted: the same bookkeeping the stamp
    /// probe does after a load (`Core::refresh_stamp`). Without the baseline, the
    /// touch the server sends for our own `session/load` reads as a remote change
    /// and the tail is fetched a second time.
    fn record_probe(&self, key: &str, probe: &RunProbe) {
        if probe.message_count < 0 {
            return;
        }
        let mut state = self.inner.state.lock();
        let token = crate::session::freshness_token(probe.message_count);
        if !token.is_empty() {
            state.session_freshness.insert(key.to_string(), token);
        }
        state.message_counts.insert(key.to_string(), probe.message_count);
        if !probe.updated_at.is_empty() {
            state
                .sync_stamps
                .insert(key.to_string(), (probe.updated_at.clone(), probe.message_count));
        }
    }
}
