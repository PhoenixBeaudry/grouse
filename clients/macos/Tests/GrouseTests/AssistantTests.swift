import Foundation
import Testing
@testable import Grouse

// The Mac's Assistant rules must say what the phone and the desktop say: the same JSON,
// the same "needs you", the same line, the same close resolution.

private let utc = { () -> Calendar in
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "UTC")!
    return c
}()
private let today = utc.date(from: DateComponents(year: 2026, month: 12, day: 13, hour: 12))!

private func item(_ id: String, due: String = "", waiting: String = "", snooze: String = "",
                  decision: Decision? = nil, prepared: Prepared? = nil) -> TaskItem {
    TaskItem(id: id, kind: "obligation", state: "open", title: id, detail: "", dueAt: due,
             snoozeUntil: snooze, thread: "", waitingSince: waiting, decision: decision,
             prepared: prepared)
}

private func draft(stale: Bool) -> Prepared {
    Prepared(kind: "reply", title: "", body: "Hi", hash: "h", state: "ready", stale: stale,
             canSend: false, sendTo: "", sendCc: "", sendSubject: "")
}

@Test func theCoreBoardJSONIsReadIntoRows() {
    let json = """
    {"open":[{"id":"itm_a","kind":"question","state":"open","title":"Pick a date",
      "due_at":"2026-12-15","thread":"travel",
      "decision":{"id":"d1","question":"Which?","options":[{"id":"a","label":"Mon"},{"id":"b","label":""}]},
      "prepared":{"kind":"reply","title":"Reply","body":"Sure","hash":"h1","stale":false,
        "can_send":true,"send":{"to":"pat@example.com","cc":"","subject":"Re: dates"}}},
      {"title":"no id, dropped"}],
     "tasks":[{"id":"tsk_1","title":"Review","state":"review"}],
     "errors":{"done":"timed out"},"cached":true}
    """
    let lists = MyDayLists.parse(json: json)
    #expect(lists.open.count == 1)
    let a = lists.open[0]
    #expect(a.dueAt == "2026-12-15")
    #expect(a.thread == "travel")
    #expect(a.decision?.options.map(\.label) == ["Mon"])
    #expect(a.decision?.state == "open")
    #expect(a.prepared?.canSend == true)
    #expect(a.prepared?.sendTo == "pat@example.com")
    #expect(a.prepared?.state == "ready")
    #expect(lists.handed.map(\.state) == ["review"])
    #expect(lists.error == "done: timed out")
    #expect(lists.cached)
    #expect(MyDayLists.parse(json: "not json").error.contains("unreadable"))
}

@Test func onlyRowsThatNeedHimNowAreHisCall() {
    let open = Decision(id: "d", question: "?", options: [DecisionOption(id: "a", label: "A")], state: "open")
    #expect(Board.needsYou(item("decision", decision: open), today: today, calendar: utc))
    #expect(Board.needsYou(item("draft", prepared: draft(stale: false)), today: today, calendar: utc))
    #expect(!Board.needsYou(item("stale", prepared: draft(stale: true)), today: today, calendar: utc))
    #expect(Board.needsYou(item("soon", due: "2026-12-16"), today: today, calendar: utc))
    #expect(Board.needsYou(item("yesterday", due: "2026-12-12T09:00:00Z"), today: today, calendar: utc))
    #expect(!Board.needsYou(item("long-overdue", due: "2026-11-01"), today: today, calendar: utc))
    #expect(!Board.needsYou(item("far-off", due: "2027-01-30"), today: today, calendar: utc))
    #expect(!Board.needsYou(item("undated"), today: today, calendar: utc))
}

@Test func theLineCountsGroupsAndLeavesOutEmptyOnes() {
    var lists = MyDayLists()
    lists.open = [item("soon", due: "2026-12-14"), item("waiting", due: "2026-12-14", waiting: "2026-12-10"),
                  item("asleep", due: "2026-12-14", snooze: "2027-01-01T00:00:00Z"), item("undated")]
    lists.handed = [HandedTask(id: "t1", title: "x", state: "running"), HandedTask(id: "t2", title: "y", state: "done")]
    let s = Board.summary(lists, now: today, calendar: utc)
    #expect(s.yourCall.map(\.id) == ["soon"])
    #expect(Board.line(s) == "1 need you · 1 in progress · 1 waiting on others")
    #expect(Board.line(Board.summary(MyDayLists(), now: today, calendar: utc)) == "Nothing needs you")
}

@Test func aChipANoteOrBothBecomeTheResolution() {
    #expect(CloseReasons.resolution(chip: nil, note: "  ") == "")
    #expect(CloseReasons.resolution(chip: "Just a notification", note: "") == "Just a notification")
    #expect(CloseReasons.resolution(chip: nil, note: " they paid it ") == "they paid it")
    #expect(CloseReasons.resolution(chip: "Not mine", note: "Sam has it") == "Not mine — Sam has it")
    #expect(CloseReasons.notReal == ["Not mine", "Already handled", "Just a notification", "Spam or marketing"])
}
