// SPDX-License-Identifier: AGPL-3.0-or-later

//! Optional symbols. No slots are added to the ABI 32 listener table.

use super::*;
use crate::{AgentTeam, ForkListener, InterruptedRun, TimedGoal};
use serde_json::{json, Value};

type Callback = extern "C" fn(*mut c_void, *const c_char);
struct Subscriber {
    callback: Callback,
    user: *mut c_void,
}

// The same lifetime and worker-thread contract as CoreCallbackForwarder.
unsafe impl Send for Subscriber {}
unsafe impl Sync for Subscriber {}

impl Subscriber {
    fn emit(&self, event: Value) {
        unsafe { cb_str1(Some(self.callback), self.user, &event.to_string()) };
    }
}

impl ForkListener for Subscriber {
    fn on_goal(&self, session_id: String, goal: Option<TimedGoal>) {
        self.emit(json!({"event": "goal", "sessionId":session_id, "goal":goal}));
    }
    fn on_interrupted_run(&self, session_id: String, interruption: Option<InterruptedRun>) {
        self.emit(
            json!({"event":"interruptedRun","sessionId":session_id,"interruption":interruption}),
        );
    }
    fn on_team(
        &self,
        session_id: String,
        worker_id: Option<String>,
        team: Option<AgentTeam>,
        error: Option<String>,
    ) {
        self.emit(json!({"event":"team","sessionId":session_id,"workerId":worker_id,"team":team,"error":error}));
    }
    fn on_compute_cancel(&self, session_id: String, job_id: String, error: Option<String>) {
        self.emit(
            json!({"event":"computeCancel","sessionId":session_id,"jobId":job_id,"error":error}),
        );
    }
    fn on_worker_control(
        &self,
        session_id: String,
        worker_id: String,
        action: String,
        error: Option<String>,
    ) {
        self.emit(json!({"event":"workerControl","sessionId":session_id,"workerId":worker_id,"action":action,"error":error}));
    }
}

#[no_mangle]
pub extern "C" fn grouse_set_fork_listener(h: *mut c_void, callback: Callback, user: *mut c_void) {
    catch_unwind(AssertUnwindSafe(|| {
        handle(h)
            .core
            .set_fork_listener(Box::new(Subscriber { callback, user }))
    }))
    .ok();
}

#[no_mangle]
pub extern "C" fn grouse_get_team(h: *mut c_void, session: *const c_char, worker: *const c_char) {
    catch_unwind(AssertUnwindSafe(|| unsafe {
        if let Some(session) = c_param(session) {
            handle(h)
                .core
                .get_team(session.to_owned(), c_param(worker).map(str::to_owned));
        }
    }))
    .ok();
}

#[no_mangle]
pub extern "C" fn grouse_cancel_compute(
    h: *mut c_void,
    session: *const c_char,
    job: *const c_char,
) {
    catch_unwind(AssertUnwindSafe(|| unsafe {
        if let (Some(session), Some(job)) = (c_param(session), c_param(job)) {
            handle(h)
                .core
                .cancel_compute(session.to_owned(), job.to_owned());
        }
    }))
    .ok();
}

#[no_mangle]
pub extern "C" fn grouse_control_worker(
    h: *mut c_void,
    session: *const c_char,
    worker: *const c_char,
    action: *const c_char,
    instruction: *const c_char,
) {
    catch_unwind(AssertUnwindSafe(|| unsafe {
        if let (Some(session), Some(worker), Some(action)) =
            (c_param(session), c_param(worker), c_param(action))
        {
            handle(h).core.control_worker(
                session.to_owned(),
                worker.to_owned(),
                action.to_owned(),
                c_param(instruction).map(str::to_owned),
            );
        }
    }))
    .ok();
}
