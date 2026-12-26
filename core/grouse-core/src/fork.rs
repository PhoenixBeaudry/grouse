// SPDX-License-Identifier: AGPL-3.0-or-later

//! Optional Phoenix Goose session extensions. A separate subscriber keeps the existing
//! CoreListener ABI unchanged for apps that don't present these controls.

use std::sync::Arc;

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

use crate::{session, spine::AcpError, Core};

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct GoalCheckpoint {
    pub round: i64,
    pub phase: String,
    pub at: i64,
    pub summary: String,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct TimedGoal {
    pub objective: String,
    pub status: String,
    pub phase: String,
    pub deadline: i64,
    pub duration_secs: i64,
    pub remaining_secs: i64,
    pub rounds: i64,
    pub checkpoints: Vec<GoalCheckpoint>,
    pub reason: Option<String>,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct InterruptedRun {
    pub run_id: String,
    pub started_at: i64,
    pub reason: String,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct AgentWorker {
    pub id: String,
    pub parent_id: String,
    pub title: String,
    pub role: String,
    pub acceptance: String,
    pub background: bool,
    pub external: bool,
    pub status: String,
    pub outcome: Option<String>,
    pub provider: String,
    pub model: String,
    pub created_at: String,
    pub updated_at: String,
    pub tokens: i64,
    pub tool_count: i64,
    pub active_tool: Option<String>,
    pub result: Option<String>,
    pub note: Option<String>,
    pub depends_on: Vec<String>,
    pub files: Vec<String>,
    pub can_cancel: bool,
    pub can_steer: bool,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct AgentActivity {
    pub id: String,
    pub kind: String,
    pub text: String,
    pub timestamp: String,
    pub tool_name: Option<String>,
    pub tool_call_id: Option<String>,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ComputeSample {
    #[serde(rename = "ramMiB")]
    pub ram_mib: i64,
    #[serde(rename = "vramMiB")]
    pub vram_mib: i64,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ComputeGpu {
    pub name: String,
    #[serde(rename = "totalMiB")]
    pub total_mib: i64,
    #[serde(rename = "usedMiB")]
    pub used_mib: i64,
    pub utilization_pct: f64,
    pub busy: bool,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ComputeJob {
    pub id: String,
    pub session_id: String,
    pub label: String,
    pub state: String,
    pub gpu: bool,
    #[serde(rename = "ramMiB")]
    pub ram_mib: i64,
    #[serde(rename = "vramMiB")]
    pub vram_mib: i64,
    #[serde(rename = "peakRamMiB")]
    pub peak_ram_mib: i64,
    #[serde(rename = "peakVramMiB")]
    pub peak_vram_mib: i64,
    #[serde(rename = "requestedRamMiB")]
    pub requested_ram_mib: i64,
    pub queued_at: i64,
    pub started_at: Option<i64>,
    pub ended_at: Option<i64>,
    pub position: Option<i64>,
    pub reason: Option<String>,
    pub log: Option<String>,
    #[serde(default)]
    pub history: Vec<ComputeSample>,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ComputeSnapshot {
    pub host: String,
    #[serde(rename = "ramTotalMiB")]
    pub ram_total_mib: i64,
    #[serde(rename = "ramAvailableMiB")]
    pub ram_available_mib: i64,
    #[serde(rename = "swapUsedMiB")]
    pub swap_used_mib: i64,
    pub pressure_pct: f64,
    pub gpu: Option<ComputeGpu>,
    #[serde(default)]
    pub jobs: Vec<ComputeJob>,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct SessionControl {
    pub mode: String,
    pub transfer_id: Option<String>,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ToolEffect {
    pub tool: String,
    pub call_id: String,
    pub state: String,
    pub job_id: Option<String>,
    pub worker_id: Option<String>,
}

#[derive(Clone, Debug, Deserialize, Serialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct AgentTeam {
    pub workers: Vec<AgentWorker>,
    pub activity: Vec<AgentActivity>,
    pub truncated: bool,
    #[serde(default, deserialize_with = "optional_compute")]
    pub compute: Option<ComputeSnapshot>,
    pub control: Option<SessionControl>,
    #[serde(default)]
    pub effects: Vec<ToolEffect>,
    #[serde(default)]
    pub worker_total: u64,
    #[serde(default)]
    pub roster_truncated: bool,
    #[serde(default)]
    pub activity_truncated: bool,
}

// An incompatible optional extension must not disable the agent roster.
fn optional_compute<'de, D: serde::Deserializer<'de>>(
    data: D,
) -> Result<Option<ComputeSnapshot>, D::Error> {
    let raw = Option::<Value>::deserialize(data)?;
    Ok(raw.and_then(|v| serde_json::from_value(v).ok()))
}

#[uniffi::export(callback_interface)]
pub trait ForkListener: Send + Sync {
    fn on_control(&self, session_id: String, control: SessionControl);
    fn on_withdrawn(&self, session_id: String, ids: Vec<String>);
    fn on_goal(&self, session_id: String, goal: Option<TimedGoal>);
    fn on_interrupted_run(&self, session_id: String, interruption: Option<InterruptedRun>);
    /// A missing team without an error indicates a server without session/team.
    fn on_team(
        &self,
        session_id: String,
        worker_id: Option<String>,
        team: Option<AgentTeam>,
        error: Option<String>,
    );
    fn on_compute_cancel(&self, session_id: String, job_id: String, error: Option<String>);
    fn on_worker_control(
        &self,
        session_id: String,
        worker_id: String,
        action: String,
        error: Option<String>,
    );
}

pub(crate) fn publish_metadata(listener: &dyn ForkListener, key: &str, goose: &Value) {
    // Notifications are patches. Only an explicit null clears a previously known value.
    if let Some(value) = goose.get("control") {
        if let Ok(control) = SessionControl::deserialize(value) {
            listener.on_control(key.to_owned(), control);
        }
    }
    if let Some(value) = goose.get("withdrawnApprovalIds") {
        if let Ok(ids) = Vec::<String>::deserialize(value) {
            listener.on_withdrawn(key.to_owned(), ids);
        }
    }
    if let Some(value) = goose.get("goal") {
        if let Ok(goal) = Option::<TimedGoal>::deserialize(value) {
            listener.on_goal(key.to_owned(), goal);
        }
    }
    if let Some(value) = goose.get("interruptedRun") {
        if let Ok(interruption) = Option::<InterruptedRun>::deserialize(value) {
            listener.on_interrupted_run(key.to_owned(), interruption);
        }
    }
}

const TEAM: &str = "_goose/unstable/session/team";
const CANCEL_COMPUTE: &str = "_goose/unstable/session/compute/cancel";
const CONTROL: &str = "_goose/unstable/session/team/control";

fn parse_team(reply: Result<Value, AcpError>) -> Result<Option<AgentTeam>, String> {
    match reply {
        Ok(data) => serde_json::from_value(data)
            .map(Some)
            .map_err(|e| format!("Invalid team response: {e}")),
        Err(e) if e.code == AcpError::method_not_found().code => Ok(None),
        Err(e) => Err(e.to_string()),
    }
}

fn cancel_params(job_id: &str) -> Result<Value, String> {
    if job_id.trim().is_empty() {
        return Err("Select an experiment.".into());
    }
    Ok(json!({"jobId": job_id}))
}

fn worker_params(worker: &str, action: &str, instruction: Option<&str>) -> Result<Value, String> {
    if worker.trim().is_empty() {
        return Err("Select a worker.".into());
    }
    let mut params = json!({"workerId": worker, "action": action});
    match action {
        "cancel" => {}
        "steer" => {
            let text = instruction
                .map(str::trim)
                .filter(|t| !t.is_empty())
                .ok_or("Enter an instruction for this worker.")?;
            params["instruction"] = json!(text);
        }
        _ => return Err("Unsupported worker action.".into()),
    }
    Ok(params)
}

impl Core {
    fn team_request(
        &self,
        id: String,
        method: &'static str,
        mut params: Value,
        reply: impl FnOnce(Result<Value, AcpError>) + Send + 'static,
    ) {
        // Capture the owner now. A queued control must never follow a switch to a new host.
        let owner = self.owner_for(&id);
        if method != TEAM {
            if let Some(run) = self.inner.state.lock().active_runs.get(&id) {
                params["expectedRunId"] = json!(run);
            }
        }
        let core = self.clone();
        crate::roam::runtime().spawn(async move {
            let Some(owner) = owner else {
                return reply(Err(AcpError::internal_error().data("Session is offline")));
            };
            let current = || {
                core.inner.hub.displayed_key().as_deref() == Some(&id)
                    && core.owner_for(&id).is_some_and(|o| Arc::ptr_eq(&o, &owner))
            };
            if !current() {
                return reply(Err(AcpError::internal_error().data("Session changed")));
            }
            params["sessionId"] = Value::String(owner.wire_id(&id));
            let result = session::request(owner.as_ref(), method, params).await;
            if current() {
                reply(result);
            }
        });
    }
}

#[uniffi::export]
impl Core {
    pub fn set_fork_listener(&self, listener: Box<dyn ForkListener>) {
        *self.inner.fork_listener.write() = Some(Arc::from(listener));
    }

    pub fn take_control(&self, session_id: String, transfer_id: Option<String>) {
        if self.inner.hub.is_displayed(&session_id) {
            self.resync_with_intent(&session_id, session::ReplayIntent::Transfer(transfer_id));
        }
    }

    pub fn get_team(&self, session_id: String, worker_id: Option<String>) {
        let Some(listener) = self.inner.fork_listener.read().clone() else {
            return;
        };
        let mut params = json!({});
        if let Some(id) = &worker_id {
            params["workerId"] = json!(id);
        }
        self.team_request(session_id.clone(), TEAM, params, move |reply| {
            let (team, error) = match parse_team(reply) {
                Ok(team) => (team, None),
                Err(e) => (None, Some(e)),
            };
            listener.on_team(session_id, worker_id, team, error);
        });
    }

    pub fn cancel_compute(&self, session_id: String, job_id: String) {
        let Some(listener) = self.inner.fork_listener.read().clone() else {
            return;
        };
        let params = match cancel_params(&job_id) {
            Ok(params) => params,
            Err(e) => return listener.on_compute_cancel(session_id, job_id, Some(e)),
        };
        self.team_request(session_id.clone(), CANCEL_COMPUTE, params, move |reply| {
            listener.on_compute_cancel(session_id, job_id, reply.err().map(|e| e.to_string()));
        });
    }

    pub fn control_worker(
        &self,
        session_id: String,
        worker_id: String,
        action: String,
        instruction: Option<String>,
    ) {
        let Some(listener) = self.inner.fork_listener.read().clone() else {
            return;
        };
        let params = match worker_params(&worker_id, &action, instruction.as_deref()) {
            Ok(p) => p,
            Err(e) => return listener.on_worker_control(session_id, worker_id, action, Some(e)),
        };
        self.team_request(session_id.clone(), CONTROL, params, move |reply| {
            listener.on_worker_control(
                session_id,
                worker_id,
                action,
                reply.err().map(|e| e.to_string()),
            );
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_unsupported_methods_disable_the_panel() {
        assert!(matches!(
            parse_team(Err(AcpError::method_not_found())),
            Ok(None)
        ));
        assert!(parse_team(Err(AcpError::internal_error())).is_err());
        assert!(parse_team(Ok(json!({"workers":[]}))).is_err());
    }

    #[test]
    fn team_preserves_partial_results_dependencies_and_tool_ids() {
        let team = parse_team(Ok(json!({
            "workers":[{
                "id":"w1", "parentId":"root", "title":"Review", "role":"Reviewer",
                "acceptance":"Reproduce the result", "background":true, "external":false,
                "status":"completed","outcome":"partial", "provider":"host", "model":"other",
                "createdAt":"t0", "updatedAt":"t1", "tokens":4000000000_i64, "toolCount":2,
                "dependsOn":["w0"], "files":["report.md"], "canCancel":false, "canSteer":false
            }],
            "activity":[{"id":"event","kind":"tool","text":"Build","timestamp":"t1","toolCallId":"c1"}],
            "truncated":true
        }))).unwrap().unwrap();
        let worker = &team.workers[0];
        assert_eq!(worker.status, "completed");
        assert_eq!(worker.outcome.as_deref(), Some("partial"));
        assert_eq!(worker.depends_on, ["w0"]);
        assert_eq!(worker.tokens, 4000000000);
        assert_eq!(team.activity[0].tool_call_id.as_deref(), Some("c1"));
        assert!(team.truncated);
    }

    #[test]
    fn coordinator_jobs_survive_without_a_worker_and_round_trip_units() {
        let compute = json!({
            "host": "test-host", "ramTotalMiB":64000, "ramAvailableMiB":4000,
            "swapUsedMiB":221, "pressurePct":2.5,
            "gpu":{"name":"GPU", "totalMiB":24000, "usedMiB":2048, "utilizationPct":12, "busy":true},
            "jobs":[{
                "id":"j1","sessionId":"s","label":"Evaluate","state":"running","gpu":true,
                "ramMiB":17,"vramMiB":128,"peakRamMiB":30,"peakVramMiB":256,"requestedRamMiB":32,
                "queuedAt":1888888800,"startedAt":1888888801,"reason":null,"log":"running",
                "history":[{"ramMiB":10,"vramMiB":128}]
            }]
        });
        let team = parse_team(Ok(
            json!({"workers":[],"activity":[],"truncated":false,"compute":compute}),
        ))
        .unwrap()
        .unwrap();
        let usage = team.compute.unwrap();
        assert_eq!(usage.pressure_pct, 2.5);
        assert_eq!(usage.jobs[0].ended_at, None);
        assert_eq!(usage.jobs[0].history[0].vram_mib, 128);
        assert_eq!(
            serde_json::to_value(&usage).unwrap()["gpu"]["totalMiB"],
            24000
        );
        assert_eq!(cancel_params("j1").unwrap(), json!({"jobId":"j1"}));
        assert!(cancel_params(" ").is_err());
    }

    #[test]
    fn old_and_incompatible_extensions_leave_team_operational() {
        let mut value = json!({"workers":[],"activity":[],"truncated":false});
        for compute in [None, Some(Value::Null), Some(json!({"version": 9}))] {
            if let Some(compute) = compute {
                value["compute"] = compute;
            }
            assert!(parse_team(Ok(value.clone()))
                .unwrap()
                .unwrap()
                .compute
                .is_none());
        }
    }

    #[test]
    fn controls_validate_the_target_and_never_send_draft_text_on_cancel() {
        assert_eq!(
            worker_params("w", "steer", Some("  review  ")).unwrap(),
            json!({"workerId":"w","action":"steer","instruction":"review"})
        );
        assert_eq!(
            worker_params("w", "cancel", Some("draft")).unwrap(),
            json!({"workerId":"w","action":"cancel"})
        );
        assert!(worker_params("w", "steer", Some(" ")).is_err());
        assert!(worker_params("", "cancel", None).is_err());
        assert!(worker_params("w", "other", None).is_err());
    }

    #[derive(Default)]
    struct Recorder(parking_lot::Mutex<Vec<Value>>);

    impl ForkListener for Recorder {
        fn on_control(&self, id: String, control: SessionControl) {
            self.0.lock().push(json!([id, control]));
        }
        fn on_withdrawn(&self, id: String, ids: Vec<String>) {
            self.0.lock().push(json!([id, ids]));
        }
        fn on_goal(&self, id: String, goal: Option<TimedGoal>) {
            self.0.lock().push(json!([id, goal]));
        }
        fn on_interrupted_run(&self, id: String, run: Option<InterruptedRun>) {
            self.0.lock().push(json!([id, run]));
        }
        fn on_team(&self, _: String, _: Option<String>, _: Option<AgentTeam>, _: Option<String>) {
            unreachable!()
        }
        fn on_compute_cancel(&self, _: String, _: String, _: Option<String>) {
            unreachable!()
        }
        fn on_worker_control(&self, _: String, _: String, _: String, _: Option<String>) {
            unreachable!()
        }
    }

    #[test]
    fn control_and_withdrawals_keep_the_display_key_and_stay_out_of_unrelated_patches() {
        let recorder = Recorder::default();
        let control = json!({"mode":"observer","transferId":"nonce"});
        let key = "roam:office:session";
        publish_metadata(&recorder, key, &json!({"control":control}));
        publish_metadata(&recorder, key, &json!({"activeRunId":null}));
        publish_metadata(&recorder, key, &json!({"withdrawnApprovalIds":["tool"]}));
        assert_eq!(
            *recorder.0.lock(),
            [json!([key, control]), json!([key, ["tool"]])]
        );
        let data = json!({"workers":[],"activity":[],"truncated":true,"control":control,
        "workerTotal":21,"rosterTruncated":true, "effects":[
            {"tool":"shell","callId":"c","jobId":"j","state":"running"}
        ]});
        let team = parse_team(Ok(data)).unwrap().unwrap();
        assert_eq!(team.control.unwrap().transfer_id.as_deref(), Some("nonce"));
        assert_eq!(team.worker_total, 21);
        assert!(team.roster_truncated && !team.activity_truncated);
        assert_eq!(team.effects[0].job_id.as_deref(), Some("j"));
    }

    #[test]
    fn partial_updates_cannot_erase_goals_or_interruption_evidence() {
        let recorder = Recorder::default();
        let id = "roam:office:root";
        let goal = json!({"objective":"Measure efficiency", "status":"paused", "phase":"Review",
            "deadline":5000, "remainingSecs":30, "durationSecs":60, "rounds":1,
            "checkpoints":[{"round":1,"phase":"Explore","at":4950,"summary":"Measured"}],"reason":null});
        let run = json!({"runId":"r","startedAt":4800,"reason":"out_of_memory"});
        publish_metadata(&recorder, id, &json!({"goal":goal,"interruptedRun":run}));
        publish_metadata(&recorder, id, &json!({"activeRunId":"r2"}));
        publish_metadata(&recorder, id, &json!({"goal":{"bad":true}}));
        publish_metadata(&recorder, id, &json!({"goal":null}));
        assert_eq!(
            *recorder.0.lock(),
            [json!([id, goal]), json!([id, run]), json!([id, null])]
        );
    }
}
