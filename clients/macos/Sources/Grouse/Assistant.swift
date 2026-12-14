import Foundation

// The Assistant's data on the Mac: the board the core sends on `onTasks`, parsed into
// plain values, plus the pure rules the board line and My Day are drawn from. The rules
// match the phone (AssistantBoard.kt, CloseItemDialog.kt) and the Linux desktop
// (AssistantBoard.qml, CloseItemDialog.qml); `docs/CARDS.md` and assistant-state are the
// sources of the field names.

/// The title the Assistant chat carries on every client (Android `ASSISTANT_TITLE`).
let assistantTitle = "Assistant"

struct DecisionOption: Equatable, Identifiable {
    let id: String
    let label: String
}

/// A question with answerable options. When present, its options ARE the row's actions.
struct Decision: Equatable {
    let id: String
    let question: String
    let options: [DecisionOption]
    let state: String
}

/// Work the assistant left on a row: a drafted reply, steps, or options.
struct Prepared: Equatable {
    let kind: String
    let title: String
    let body: String
    let hash: String
    let state: String
    let stale: Bool
    let canSend: Bool
    let sendTo: String
    let sendCc: String
    let sendSubject: String
}

/// One open loop on the board (assistant-state `item`).
struct TaskItem: Equatable, Identifiable {
    let id: String
    let kind: String
    let state: String
    let title: String
    let detail: String
    let dueAt: String
    let snoozeUntil: String
    let thread: String
    let waitingSince: String
    let decision: Decision?
    let prepared: Prepared?
}

/// Work handed over to the assistant (assistant-state `task`).
struct HandedTask: Equatable, Identifiable {
    let id: String
    let title: String
    let state: String
}

struct MyDayLists: Equatable {
    var open: [TaskItem] = []
    var handed: [HandedTask] = []
    var error: String = ""
    var cached = false

    /// The core's `onTasks` JSON: `{"open": [...], "done": [...], "tasks": [...],
    /// "errors": {...}, "cached": bool}`. A row without an id is dropped (it cannot be
    /// acted on), as on the other clients.
    static func parse(json: String) -> MyDayLists {
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return MyDayLists(error: "My Day: unreadable reply from the server")
        }
        var out = MyDayLists()
        out.open = (root["open"] as? [[String: Any]] ?? []).compactMap(item)
        out.handed = (root["tasks"] as? [[String: Any]] ?? []).compactMap { o in
            let id = str(o, "id")
            return id.isEmpty ? nil : HandedTask(id: id, title: str(o, "title"), state: str(o, "state"))
        }
        let errors = root["errors"] as? [String: Any] ?? [:]
        out.error = errors.keys.sorted().map { key in
            "\(key): \(errors[key] as? String ?? "failed")"
        }.joined(separator: "\n")
        out.cached = root["cached"] as? Bool ?? false
        return out
    }

    private static func str(_ o: [String: Any], _ key: String) -> String {
        o[key] as? String ?? ""
    }

    private static func item(_ o: [String: Any]) -> TaskItem? {
        let id = str(o, "id")
        guard !id.isEmpty else { return nil }
        var decision: Decision?
        if let d = o["decision"] as? [String: Any] {
            let options = (d["options"] as? [[String: Any]] ?? []).compactMap { opt -> DecisionOption? in
                let label = str(opt, "label")
                return label.isEmpty ? nil : DecisionOption(id: str(opt, "id"), label: label)
            }
            if !options.isEmpty {
                let state = str(d, "state")
                decision = Decision(id: str(d, "id"), question: str(d, "question"),
                                    options: options, state: state.isEmpty ? "open" : state)
            }
        }
        var prepared: Prepared?
        if let p = o["prepared"] as? [String: Any] {
            let body = str(p, "body"), hash = str(p, "hash")
            if !body.isEmpty && !hash.isEmpty {
                let send = p["send"] as? [String: Any] ?? [:]
                let state = str(p, "state")
                prepared = Prepared(kind: str(p, "kind"), title: str(p, "title"), body: body,
                                    hash: hash, state: state.isEmpty ? "ready" : state,
                                    stale: p["stale"] as? Bool ?? false,
                                    canSend: p["can_send"] as? Bool ?? false,
                                    sendTo: str(send, "to"), sendCc: str(send, "cc"),
                                    sendSubject: str(send, "subject"))
            }
        }
        return TaskItem(id: id, kind: str(o, "kind"), state: str(o, "state"),
                        title: str(o, "title"), detail: str(o, "detail"),
                        dueAt: str(o, "due_at"), snoozeUntil: str(o, "snooze_until"),
                        thread: str(o, "thread"), waitingSince: str(o, "waiting_since"),
                        decision: decision, prepared: prepared)
    }
}

// MARK: - Board rules (pure)

enum Board {
    static let duePastDays = 2
    static let dueAheadDays = 3

    /// `due_at` as a calendar day: a bare date or the date part of an ISO datetime.
    static func dueDay(_ iso: String) -> DateComponents? {
        let parts = iso.prefix(10).split(separator: "-")
        guard parts.count == 3, let y = Int(parts[0]), let m = Int(parts[1]), let d = Int(parts[2]) else {
            return nil
        }
        return DateComponents(year: y, month: m, day: d)
    }

    static func isSnoozed(_ item: TaskItem, now: Date) -> Bool {
        guard !item.snoozeUntil.isEmpty,
              let until = ISO8601DateFormatter().date(from: item.snoozeUntil) else { return false }
        return until > now
    }

    /// A row needs him now when it asks him something (an open decision), has his reply
    /// ready (current prepared work), or falls due between two days ago and three ahead.
    static func needsYou(_ item: TaskItem, today: Date, calendar: Calendar = .current) -> Bool {
        if item.decision?.state == "open" { return true }
        if let p = item.prepared, p.state == "ready", !p.stale { return true }
        guard let due = dueDay(item.dueAt), let dueDate = calendar.date(from: due) else { return false }
        let start = calendar.startOfDay(for: today)
        let days = calendar.dateComponents([.day], from: start, to: dueDate).day ?? 0
        return days >= -duePastDays && days <= dueAheadDays
    }

    struct Summary: Equatable {
        let yourCall: [TaskItem]
        let working: Int
        let waiting: Int
    }

    static func summary(_ lists: MyDayLists, now: Date, calendar: Calendar = .current) -> Summary {
        let awake = lists.open.filter { !isSnoozed($0, now: now) }
        return Summary(
            yourCall: awake.filter { $0.waitingSince.isEmpty && needsYou($0, today: now, calendar: calendar) },
            working: lists.handed.filter { $0.state == "running" || $0.state == "review" }.count,
            waiting: awake.filter { !$0.waitingSince.isEmpty }.count
        )
    }

    /// The one line: only the groups that have something in them.
    static func line(_ s: Summary) -> String {
        var parts: [String] = []
        if !s.yourCall.isEmpty { parts.append("\(s.yourCall.count) need you") }
        if s.working > 0 { parts.append("\(s.working) in progress") }
        if s.waiting > 0 { parts.append("\(s.waiting) waiting on others") }
        return parts.isEmpty ? "Nothing needs you" : parts.joined(separator: " · ")
    }
}

// MARK: - Closing (pure)

enum CloseReasons {
    /// The chips under "Not real". Sent as-is; assistant-state `feedback.REASONS` counts them.
    static let notReal = ["Not mine", "Already handled", "Just a notification", "Spam or marketing"]

    /// The chip, the note, both joined by " — ", or nothing. The server reads the same
    /// separator back.
    static func resolution(chip: String?, note: String) -> String {
        let n = note.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let chip, !chip.isEmpty else { return n }
        return n.isEmpty ? chip : "\(chip) — \(n)"
    }
}

/// Tomorrow at 08:00 local, as the ISO instant `task_snooze` takes: "not now" means the
/// next time you look, the same default the phone uses.
func nextMorning(after now: Date = Date(), calendar: Calendar = .current) -> String {
    let start = calendar.startOfDay(for: now)
    let tomorrow = calendar.date(byAdding: .day, value: 1, to: start) ?? now
    let morning = calendar.date(bySettingHour: 8, minute: 0, second: 0, of: tomorrow) ?? tomorrow
    return ISO8601DateFormatter().string(from: morning)
}

// MARK: - Store

/// The board as the UI sees it. Written only on the main queue (CoreBridge.handleTasks).
final class AssistantStore: ObservableObject {
    @Published var lists = MyDayLists()
    @Published var loading = false
    @Published var loaded = false

    var summary: Board.Summary { Board.summary(lists, now: Date()) }
}
