//! The client-visible surface, as DATA — the input to the parity ratchet
//! (`docs/PARITY.md`, `scripts/check-parity.py`).
//!
//! The inventory covers shared and opt-in client surfaces, including a record
//! field a client reads off `Item`, a variant of the transcript stream it must
//! render, a callback it must answer. The Rust compiler cannot check the other
//! side of that boundary — Kotlin reads these as uniffi records, QML as JSON —
//! so a field the core grows is silently invisible to a client that has never
//! heard of it. That is the defect class this module exists to make loud:
//! `Item::files` shipped on the phone and did not exist on the desktop for a
//! release, and nothing failed.
//!
//! The inventory is checked twice, and neither check is a promise:
//!
//! 1. **At compile time**, by an exhaustive destructuring pattern with no `..`
//!    rest. Adding a field to `Item`, a variant to `TranscriptOp`, or a variant
//!    to `ItemKind` breaks THIS build ("pattern does not mention field `foo`" /
//!    "non-exhaustive patterns: `Foo::Bar` not covered"), and the fix is to add
//!    it to the macro call below — which is the same list the CI checker reads.
//!    So the inventory cannot quietly fall behind the types.
//! 2. **In CI**, by `scripts/check-parity.py`: every id here must carry a
//!    disposition in `docs/PARITY.md` for every active client, and a `yes`
//!    disposition must point at a token that really exists in that client's
//!    source. An `excluded:` needs a reason and moves a pinned counter, so
//!    opting a client out is a visible act in a diff rather than an omission.
//!
//! The checker parses `CoreListener` and `GrouseUnstableListener` to verify the
//! signature lists below. The optional `ForkListener` uses a compile-time
//! implementation and a test matching its callback names to the ledger.
//!
//! Ids are the ledger's primary keys: append, never renumber.

/// A client-visible struct with a compile-time completeness guard.
/// Emits `PRE.id`, `PRE.field`, … in declaration order.
macro_rules! record_surface {
    ($ty:ident, $name:ident, $prefix:literal : $($field:ident),+ $(,)?) => {
        pub static $name: &[&str] = &[$(concat!($prefix, ".", stringify!($field))),+];

        // The guard. `let Item { a, b } = v;` with NO `..` rest fails to
        // compile the moment a field is added, which is what keeps `$name`
        // honest — the list and the pattern are written once, in one call.
        const _: () = {
            #[allow(dead_code, unused_variables)]
            fn exhaustive(v: &$ty) {
                let $ty { $($field),+ } = v;
            }
        };
    };
}

use crate::attachments::{FileEvent, UploadedFile};
use crate::fork::{
    AgentActivity, AgentTeam, AgentWorker, ComputeGpu, ComputeJob, ComputeSample, ComputeSnapshot,
    ForkListener, GoalCheckpoint, InterruptedRun, SessionControl, TimedGoal, ToolEffect,
};
use crate::{
    ActiveWork, AdvisorNote, Artifact, ConfigChoice, ConfigOption, Item, ItemKind,
    PermissionOption, PermissionRequest, ProjectSummary, PromptBlock, SessionOwner, SessionSummary,
    SlashCommand, SubagentStep, ToolCall, TranscriptOp,
};

/// The same for an enum whose variants all carry fields (`{ .. }` matches them).
macro_rules! struct_enum_surface {
    ($ty:ident, $name:ident, $prefix:literal : $($variant:ident),+ $(,)?) => {
        pub static $name: &[&str] = &[$(concat!($prefix, ".", stringify!($variant))),+];

        const _: () = {
            // No `_` arm: a new variant is a non-exhaustive match.
            #[allow(dead_code)]
            fn exhaustive(v: &$ty) {
                match v {
                    $($ty::$variant { .. } => {}),+
                }
            }
        };
    };
}

/// The same for an enum of unit variants (the bare path is the pattern that is
/// valid for every one of them).
macro_rules! unit_enum_surface {
    ($ty:ident, $name:ident, $prefix:literal : $($variant:ident),+ $(,)?) => {
        pub static $name: &[&str] = &[$(concat!($prefix, ".", stringify!($variant))),+];

        const _: () = {
            #[allow(dead_code)]
            fn exhaustive(v: &$ty) {
                match v {
                    $($ty::$variant => {}),+
                }
            }
        };
    };
}

record_surface!(
    Item,
    ITEM_FIELDS,
    "item":
    id,
    kind,
    text,
    detail,
    output,
    status,
    app_key,
    calls,
    thought,
    summary,
    steps,
    attachments,
    files,
    images,
    message_id,
    seq,
    // The server's own creation instant: `seq` orders rows inside a chat, this
    // is the only clock that can place a chat row next to an event from elsewhere
    // (an area timeline's cards and actions).
    created,
    // A card a server posted into the chat (docs/CARDS.md).
    card,
);

record_surface!(
    ToolCall,
    CALL_FIELDS,
    "call":
    id,
    title,
    detail,
    output,
    status,
    thought,
    seq,
    steps,
);

record_surface!(
    SubagentStep,
    STEP_FIELDS,
    "step":
    name,
    detail,
);

record_surface!(
    ActiveWork,
    WORK_FIELDS,
    "work":
    id,
    title,
    detail,
    status,
    running,
    // A delegate's tool call reads `completed` the second it acks, so a client that
    // printed `status` said "done" for work that was still running (2026-11-13). This is
    // the field a client prints.
    outcome,
    subagent,
    steps,
);

record_surface!(
    UploadedFile,
    FILE_FIELDS,
    "file":
    name,
    mime,
    bytes,
    path,
    sha256,
);

// The sidebar, the connect/settings screens and the permission dialog read
// these records too. They crossed the boundary from day one and were missing
// from this inventory — which meant a field added to one of them could not
// break the ratchet. Guard them the same way as the transcript records.
record_surface!(
    SessionSummary,
    SESSION_FIELDS,
    "session":
    id,
    title,
    updated_at,
    last_message_snippet,
    project_id,
    message_count,
    model,
    has_recipe,
    has_new,
    mode,
    archived,
);

record_surface!(
    SessionOwner,
    OWNER_FIELDS,
    "owner":
    kind,
    label,
);

record_surface!(
    ConfigOption,
    CONFIG_FIELDS,
    "config":
    id,
    value,
    name,
    choices,
);

record_surface!(
    ConfigChoice,
    CHOICE_FIELDS,
    "choice":
    value,
    name,
);

record_surface!(
    PermissionRequest,
    PERMISSION_FIELDS,
    "permission":
    tool_call_id,
    title,
    detail,
    options,
    // Which chat and which wire asked for the approval. `owner` is a bare
    // label/"main" — not a SessionOwner record. Both are carried on the
    // request so no client re-parses `roam:<label>:<id>` for the prompt.
    session_id,
    owner,
);

record_surface!(
    PermissionOption,
    PERMISSION_OPTION_FIELDS,
    "permission_option":
    option_id,
    name,
    kind,
);

record_surface!(
    ProjectSummary,
    PROJECT_FIELDS,
    "project":
    path,
    name,
    description,
);

struct_enum_surface!(
    PromptBlock,
    PROMPT_BLOCK_VARIANTS,
    "prompt_block":
    Text,
    Image,
    Resource,
    Link,
);

struct_enum_surface!(
    FileEvent,
    FILE_EVENT_VARIANTS,
    "file_event":
    Progress,
    Saved,
    Failed,
);

/// The fields every `FileEvent` variant carries. The enum guard above only sees
/// variants, so the request correlation added at ABI 18 needs its own exhaustive
/// destructuring: omitting a variant or either field from all three arms is a
/// compile error. `..` is deliberate here — adding an UNRELATED variant field is
/// the enum guard's job, not this one's.
pub static FILE_EVENT_FIELDS: &[&str] = &["file_event.session_id", "file_event.request_id"];

const _: () = {
    #[allow(dead_code, unused_variables)]
    fn exhaustive(v: &FileEvent) {
        match v {
            FileEvent::Progress {
                session_id,
                request_id,
                ..
            }
            | FileEvent::Saved {
                session_id,
                request_id,
                ..
            }
            | FileEvent::Failed {
                session_id,
                request_id,
                ..
            } => {
                let _ = (session_id, request_id);
            }
        }
    }
};

struct_enum_surface!(
    TranscriptOp,
    TRANSCRIPT_OPS,
    "op":
    Reset,
    Upsert,
    AppendText,
    AppendOutput,
    Remove,
    Window,
);

unit_enum_surface!(
    ItemKind,
    ITEM_KINDS,
    "kind":
    User,
    Agent,
    Thought,
    Tool,
    ToolGroup,
    Chart,
    McpApp,
    File,
    Error,
    // Appended, never reordered: the ids are the parity ledger's primary keys.
    Advisor,
);

/// Every [`crate::CoreListener`] callback, in trait order.
///
/// Hand-kept, because the trait's defaults mean an added `fn on_*` needs no
/// call-site change. `scripts/check-parity.py` parses the trait and fails if
/// this list and the trait disagree — so the list is a copy, not a second
/// source of truth.
/// One advisor note as both clients render it: severity decides the badge, text is the line.
pub static LISTENER_EVENTS: &[&str] = &[
    "listener.on_status",
    "listener.on_sessions",
    "listener.on_item",
    "listener.on_usage",
    "listener.on_run_ended",
    "listener.on_speak",
    "listener.on_config",
    "listener.on_permission_request",
    "listener.on_session_touched",
    "listener.on_projects",
    "listener.on_roam_peer_status",
    "listener.on_roam_sessions",
    "listener.on_peer_new_session",
    "listener.on_active_run",
    "listener.on_commands",
    "listener.on_session_open_failed",
    "listener.on_tasks",
    "listener.on_thread_ready",
    "listener.on_replay_progress",
    "listener.on_file",
    "listener.on_thread_timeline",
    "listener.on_sensitivity",
    "listener.on_advisor_report",
    "listener.on_session_opened",
];

// One advisor note as both clients render it: severity decides the badge, text is the line.
record_surface!(AdvisorNote, ADVISOR_NOTE_FIELDS, "note": severity, text);

// One slash command as both clients offer it: name, what it does, and the
// placeholder shown when it takes free text (recipe slash commands rely on it).
record_surface!(
    SlashCommand,
    SLASH_COMMAND_FIELDS,
    "slash_command": name, description, hint
);

// One shelf entry as both clients render it (gh#123): files and images from a chat's transcript.
record_surface!(
    Artifact,
    ARTIFACT_FIELDS,
    "artifact": name, mime, bytes, path, sha256, kind, item_id, seq, preview
);

record_surface!(
    GoalCheckpoint,
    GOAL_CHECKPOINT_FIELDS,
    "goal_checkpoint": round, phase, at, summary
);

record_surface!(
    TimedGoal,
    TIMED_GOAL_FIELDS,
    "timed_goal":
    objective,
    status,
    phase,
    deadline,
    duration_secs,
    remaining_secs,
    rounds,
    checkpoints,
    reason,
);

record_surface!(
    InterruptedRun,
    INTERRUPTED_RUN_FIELDS,
    "interrupted_run": run_id, started_at, reason
);

record_surface!(
    AgentWorker,
    AGENT_WORKER_FIELDS,
    "agent_worker":
    id,
    parent_id,
    title,
    role,
    acceptance,
    background,
    external,
    status,
    outcome,
    provider,
    model,
    created_at,
    updated_at,
    tokens,
    tool_count,
    active_tool,
    result,
    note,
    depends_on,
    files,
    can_cancel,
    can_steer,
);

record_surface!(
    AgentActivity,
    AGENT_ACTIVITY_FIELDS,
    "agent_activity": id, kind, text, timestamp, tool_name, tool_call_id
);

record_surface!(
    ComputeSample,
    COMPUTE_SAMPLE_FIELDS,
    "compute_sample": ram_mib, vram_mib
);

record_surface!(
    ComputeGpu,
    COMPUTE_GPU_FIELDS,
    "compute_gpu": name, total_mib, used_mib, utilization_pct, busy
);

record_surface!(
    ComputeJob,
    COMPUTE_JOB_FIELDS,
    "compute_job": id, session_id, label, state, gpu, ram_mib, vram_mib, peak_ram_mib, peak_vram_mib, requested_ram_mib, queued_at, started_at, ended_at, position, reason, log, history
);

record_surface!(
    ComputeSnapshot,
    COMPUTE_SNAPSHOT_FIELDS,
    "compute_snapshot": host, ram_total_mib, ram_available_mib, swap_used_mib, pressure_pct, gpu, jobs
);

record_surface!(
    SessionControl,
    SESSION_CONTROL_FIELDS,
    "session_control": mode, transfer_id
);

record_surface!(
    ToolEffect,
    TOOL_EFFECT_FIELDS,
    "tool_effect": tool, call_id, state, job_id, worker_id
);

record_surface!(
    AgentTeam,
    AGENT_TEAM_FIELDS,
    "agent_team": workers, activity, truncated, compute, control, effects, worker_total, roster_truncated, activity_truncated
);

// The checker reads literal *_FIELDS arrays. These IDs are separate from the
// shared CoreListener events because the opt-in listener has no C ABI slots.
pub static FORK_LISTENER_FIELDS: &[&str] = &[
    "fork_listener.on_control",
    "fork_listener.on_withdrawn",
    "fork_listener.on_goal",
    "fork_listener.on_interrupted_run",
    "fork_listener.on_team",
    "fork_listener.on_compute_cancel",
    "fork_listener.on_worker_control",
];

// ForkListener has no defaults. Implementing it catches added methods and
// signature changes at compile time. Check the ledger names from that same impl.
macro_rules! guard_fork_listener {
    ($($method:ident($($arg:ty),+);)+) => {
        const _: () = {
            #[allow(dead_code)]
            struct Guard;
            impl ForkListener for Guard {
                $(fn $method(&self, $(_: $arg),+) {})+
            }
        };

        #[cfg(test)]
        const CHECKED_FORK_EVENTS: &[&str] = &[$(concat!("fork_listener.", stringify!($method))),+];
    };
}

guard_fork_listener! {
    on_control(String, SessionControl);
    on_withdrawn(String, Vec<String>);
    on_goal(String, Option<TimedGoal>);
    on_interrupted_run(String, Option<InterruptedRun>);
    on_team(String, Option<String>, Option<AgentTeam>, Option<String>);
    on_compute_cancel(String, String, Option<String>);
    on_worker_control(String, String, String, Option<String>);
}

/// The same callbacks with their parameter types, for the signature check.
///
/// `LISTENER_EVENTS` alone cannot see a changed parameter type: the trait
/// still has `fn on_file`, so a C ABI trampoline built for the OLD event payload
/// keeps passing the parity check while reading the new one with the wrong
/// arity or shape. These signatures are hand-kept like the names; the checker
/// parses the trait and compares NORMALIZED signatures (no `&self`, no
/// parameter names, no whitespace) on both sides.
pub static LISTENER_SIGNATURES: &[&str] = &[
    "on_status(status: ConnectionStatus)",
    "on_sessions(sessions: Vec<SessionSummary>)",
    "on_item(op: TranscriptOp)",
    "on_usage(used: i64, size: i64, cost: f64, currency: String)",
    "on_run_ended(session_id: String, stop_reason: String)",
    "on_thread_timeline(label: String, rows: Vec<TimelineRow>)",
    "on_sensitivity(data: String)",
    "on_speak(text: String)",
    "on_config(options: Vec<ConfigOption>)",
    "on_permission_request(request: PermissionRequest)",
    "on_session_touched(session_id: String, title: String, updated_at: String)",
    "on_projects(projects: Vec<ProjectSummary>)",
    "on_roam_peer_status(label: String, status: String)",
    "on_roam_sessions(label: String, sessions: Vec<SessionSummary>)",
    "on_peer_new_session(label: String, session_id: String)",
    "on_active_run(session_id: String, run_id: String)",
    "on_commands(commands: Vec<SlashCommand>)",
    "on_session_open_failed(session_id: String, message: String)",
    "on_tasks(tasks: String)",
    "on_thread_ready(label: String, session_id: String)",
    "on_replay_progress(session_id: String, loaded: i64, total: i64, done: bool)",
    "on_file(event: crate::attachments::FileEvent)",
    "on_advisor_report(session_id: String, notes: Vec<AdvisorNote>)",
    "on_session_opened(session_id: String)",
];

/// The unstable callbacks' parameter types (the same normalization as above).
/// Kept even though these events are not ledger ids: the form callbacks gained
/// an owner and a request id in the same change as their C ABI slots, and a
/// trampoline still passing only the JSON form would answer the wrong request
/// (a roam peer's form could be answered on the main wire).
pub static UNSTABLE_LISTENER_SIGNATURES: &[&str] = &[
    "on_export(data: String)",
    // ABI 20: the owner is the SessionOwner record, not a label to re-parse.
    "on_recipe_params(owner: SessionOwner, request_id: String, parameters: String)",
    "on_elicitation(owner: SessionOwner, request_id: String, schema: String, session_id: String)",
    "on_compaction_status(message: String)",
    "on_usage(used: i64, size: i64, cost: f64)",
    "on_message_usage(output_tokens: u64, elapsed_ms: u64, time_to_first_token_ms: u64, cost: f64)",
    "on_app_resource(key: String, html: String)",
    "on_recipes(recipes: String)",
    "on_schedules(schedules: String)",
    "on_projects(projects: String)",
    "on_skills(skills: String)",
    "on_tools(session_id: String, tools: String)",
    "on_extensions(extensions: String)",
    "on_session_extensions(session_id: String, extensions: String)",
    "on_extension_catalog(session_id: String, extensions: String)",
    "on_config_value(key: String, value: String)",
    "on_supported_models(provider: String, models: String)",
    "on_providers(providers: String)",
    // ABI 26: one endpoint's inventory, for the per-endpoint advisor picker (grouse#49).
    "on_peer_providers(peer: String, providers: String)",
    "on_session_probe(session_id: String, updated_at: String, message_count: i64)",
    "on_context_report(session_id: String, report: String)",
    "on_tool_result(text: String, is_error: bool)",
    "on_dictation_config(providers: String)",
    "on_transcript(text: String)",
    "on_error(method: String, message: String)",
];

/// Every id in the inventory, in one list. What the checker reads.
pub fn all() -> Vec<&'static str> {
    let mut out = Vec::new();
    for group in [
        ITEM_FIELDS,
        CALL_FIELDS,
        STEP_FIELDS,
        WORK_FIELDS,
        FILE_FIELDS,
        SESSION_FIELDS,
        OWNER_FIELDS,
        CONFIG_FIELDS,
        CHOICE_FIELDS,
        PERMISSION_FIELDS,
        PERMISSION_OPTION_FIELDS,
        PROJECT_FIELDS,
        PROMPT_BLOCK_VARIANTS,
        FILE_EVENT_VARIANTS,
        FILE_EVENT_FIELDS,
        TRANSCRIPT_OPS,
        ITEM_KINDS,
        LISTENER_EVENTS,
        ADVISOR_NOTE_FIELDS,
        SLASH_COMMAND_FIELDS,
        ARTIFACT_FIELDS,
        GOAL_CHECKPOINT_FIELDS,
        TIMED_GOAL_FIELDS,
        INTERRUPTED_RUN_FIELDS,
        AGENT_WORKER_FIELDS,
        AGENT_ACTIVITY_FIELDS,
        COMPUTE_SAMPLE_FIELDS,
        COMPUTE_GPU_FIELDS,
        COMPUTE_JOB_FIELDS,
        COMPUTE_SNAPSHOT_FIELDS,
        SESSION_CONTROL_FIELDS,
        TOOL_EFFECT_FIELDS,
        AGENT_TEAM_FIELDS,
        FORK_LISTENER_FIELDS,
    ] {
        out.extend_from_slice(group);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    /// One id per line, no duplicates, no empties. Cheap, but it is the shape
    /// the checker assumes and a duplicate would make a ledger row ambiguous.
    #[test]
    fn ids_are_unique_and_prefixed() {
        let ids = all();
        let mut seen = HashSet::new();
        for id in &ids {
            assert!(!id.is_empty());
            let (prefix, rest) = id.split_once('.').expect("an id is `group.name`");
            assert!(
                !prefix.is_empty() && prefix.bytes().all(|b| b.is_ascii_lowercase() || b == b'_')
            );
            assert!(!rest.is_empty(), "empty name in {id}");
            assert!(seen.insert(*id), "duplicate id: {id}");
        }
    }

    /// The groups the checker requires, so a rename of a const is caught here
    /// (in `cargo test`) rather than by a red CI job that has no compiler.
    #[test]
    fn the_groups_the_checker_knows_are_all_present() {
        let groups = [
            (ITEM_FIELDS, 18),
            (CALL_FIELDS, 8),
            (STEP_FIELDS, 2),
            (WORK_FIELDS, 8),
            (FILE_FIELDS, 5),
            (SESSION_FIELDS, 11),
            (OWNER_FIELDS, 2),
            (CONFIG_FIELDS, 4),
            (CHOICE_FIELDS, 2),
            (PERMISSION_FIELDS, 6),
            (PERMISSION_OPTION_FIELDS, 3),
            (PROJECT_FIELDS, 3),
            (PROMPT_BLOCK_VARIANTS, 4),
            (FILE_EVENT_VARIANTS, 3),
            (FILE_EVENT_FIELDS, 2),
            (TRANSCRIPT_OPS, 6),
            (ITEM_KINDS, 10),
            (LISTENER_EVENTS, 24),
            (ADVISOR_NOTE_FIELDS, 2),
            (SLASH_COMMAND_FIELDS, 3),
            (ARTIFACT_FIELDS, 9),
            (GOAL_CHECKPOINT_FIELDS, 4),
            (TIMED_GOAL_FIELDS, 9),
            (INTERRUPTED_RUN_FIELDS, 3),
            (AGENT_WORKER_FIELDS, 22),
            (AGENT_ACTIVITY_FIELDS, 6),
            (COMPUTE_SAMPLE_FIELDS, 2),
            (COMPUTE_GPU_FIELDS, 5),
            (COMPUTE_JOB_FIELDS, 17),
            (COMPUTE_SNAPSHOT_FIELDS, 7),
            (SESSION_CONTROL_FIELDS, 2),
            (TOOL_EFFECT_FIELDS, 5),
            (AGENT_TEAM_FIELDS, 9),
            (FORK_LISTENER_FIELDS, 7),
        ];
        for (group, n) in groups {
            assert_eq!(group.len(), n, "{} changed size: {:?}", group.len(), group);
        }
        assert_eq!(all(), groups.map(|(ids, _)| ids).concat());
        assert_eq!(LISTENER_SIGNATURES.len(), LISTENER_EVENTS.len());
        assert_eq!(UNSTABLE_LISTENER_SIGNATURES.len(), 25);
        assert_eq!(FORK_LISTENER_FIELDS, CHECKED_FORK_EVENTS);
    }
}
