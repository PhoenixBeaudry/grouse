import AppKit
import SwiftUI

// The Assistant on the Mac: the slim board line above the Assistant chat, My Day (every
// open loop with its actions), and the sheets for closing, sending and filing. The same
// screens as the phone's AssistantBoard.kt / MyDayScreen.kt and the desktop's
// AssistantBoard.qml / MyDayPage.qml.

/// One line pinned above the Assistant chat: what needs you, what is in progress, what is
/// waiting on others, and "All". Clicking the line lists the top three that need you.
struct AssistantBoardBar: View {
    @EnvironmentObject private var bridge: CoreBridge
    @ObservedObject var store: AssistantStore
    @State private var expanded = false

    var body: some View {
        let summary = store.summary
        let needs = !summary.yourCall.isEmpty
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 8) {
                Button {
                    if needs { expanded.toggle() }
                } label: {
                    HStack(spacing: 6) {
                        Text(store.loaded ? Board.line(summary) : "Loading the board…")
                            .fontWeight(needs ? .semibold : .regular)
                            .foregroundStyle(needs ? .primary : .secondary)
                            .lineLimit(1)
                        if needs {
                            Image(systemName: expanded ? "chevron.up" : "chevron.down")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Spacer()
                Button("All") { bridge.showMyDay() }
                    .buttonStyle(.link)
            }
            if expanded {
                ForEach(summary.yourCall.prefix(3)) { item in
                    Button {
                        bridge.discussItem(item)
                    } label: {
                        Text(item.title)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .padding(.leading, 4)
                }
            }
        }
        .font(.callout)
        .padding(.horizontal, 12)
        .padding(.vertical, 7)
        .background(.quaternary.opacity(0.5), in: RoundedRectangle(cornerRadius: 8))
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .onAppear { bridge.refreshTasks() }
    }
}

/// What a close sheet is for: the item and Done (`done`) or Not real (`dropped`).
struct Closing: Identifiable {
    var id: String { item.id + state }
    let item: TaskItem
    let state: String
}

struct Sending: Identifiable {
    var id: String { item.id }
    let item: TaskItem
    let prepared: Prepared
}

/// Every open loop, the ones that need you first, with their actions.
struct MyDayView: View {
    @EnvironmentObject private var bridge: CoreBridge
    @ObservedObject var store: AssistantStore
    @State private var closing: Closing?
    @State private var sending: Sending?
    @State private var addingNew = false

    var body: some View {
        let now = Date()
        let awake = store.lists.open.filter { !Board.isSnoozed($0, now: now) }
        let needs = awake.filter { $0.waitingSince.isEmpty && Board.needsYou($0, today: now) }
        let waiting = awake.filter { !$0.waitingSince.isEmpty }
        let rest = awake.filter { $0.waitingSince.isEmpty && !Board.needsYou($0, today: now) }
        let snoozed = store.lists.open.filter { Board.isSnoozed($0, now: now) }
        let working = store.lists.handed.filter { $0.state == "running" || $0.state == "review" }

        ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                Text(Board.line(store.summary))
                    .font(.headline)
                    .foregroundStyle(.secondary)
                    .padding(.bottom, 4)
                section("Need you", needs)
                section("Waiting on others", waiting)
                section("Everything else", rest)
                if !working.isEmpty {
                    Text("In progress").font(.title3.weight(.semibold)).padding(.top, 8)
                    ForEach(working) { task in
                        HStack {
                            Image(systemName: task.state == "review" ? "eye" : "gearshape.2")
                                .foregroundStyle(.secondary)
                            Text(task.title)
                            Spacer()
                            Text(task.state).foregroundStyle(.secondary)
                        }
                        .padding(10)
                        .background(.quaternary.opacity(0.4), in: RoundedRectangle(cornerRadius: 10))
                    }
                }
                section("Snoozed", snoozed)
                if store.loaded && store.lists.open.isEmpty {
                    ContentUnavailableView("Nothing on the board", systemImage: "checkmark.circle",
                                           description: Text("The assistant adds things here as they come up."))
                }
            }
            .padding(20)
            .frame(maxWidth: 760, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .navigationTitle("Assistant")
        .toolbar {
            ToolbarItemGroup(placement: .primaryAction) {
                Button {
                    addingNew = true
                } label: {
                    Label("New…", systemImage: "plus")
                }
                .help("File something new in its own chat")
                Button {
                    bridge.refreshTasks()
                } label: {
                    Label("Refresh", systemImage: "arrow.clockwise")
                }
                .disabled(store.loading)
                Button {
                    bridge.openAssistant()
                } label: {
                    Label("Assistant chat", systemImage: "bubble.left.and.text.bubble.right")
                }
            }
        }
        .onAppear { bridge.refreshTasks() }
        .sheet(item: $closing) { c in
            CloseItemSheet(closing: c) { resolution in
                bridge.closeTask(id: c.item.id, state: c.state, resolution: resolution)
            }
        }
        .sheet(item: $sending) { s in
            SendSheet(sending: s) { bridge.sendPrepared(id: s.item.id, prepared: s.prepared) }
        }
        .sheet(isPresented: $addingNew) {
            NewIssueSheet { bridge.newIssue($0) }
        }
    }

    @ViewBuilder
    private func section(_ title: String, _ items: [TaskItem]) -> some View {
        if !items.isEmpty {
            Text("\(title) (\(items.count))").font(.title3.weight(.semibold)).padding(.top, 8)
            ForEach(items) { item in
                MyDayRow(item: item,
                         onClose: { closing = Closing(item: item, state: $0) },
                         onSend: { sending = Sending(item: item, prepared: $0) })
            }
        }
    }
}

/// One loop: what it is, then its actions. A decision's options ARE its actions.
struct MyDayRow: View {
    @EnvironmentObject private var bridge: CoreBridge
    let item: TaskItem
    let onClose: (String) -> Void
    let onSend: (Prepared) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(item.title).font(.body.weight(.medium)).textSelection(.enabled)
            if !item.detail.isEmpty {
                Text(item.detail).font(.callout).foregroundStyle(.secondary).lineLimit(3)
            }
            meta
            if let d = item.decision, d.state == "open" {
                if !d.question.isEmpty { Text(d.question).font(.callout) }
                HStack {
                    ForEach(d.options) { opt in
                        Button(opt.label) { bridge.answerDecision(id: item.id, option: opt.id) }
                    }
                }
            }
            if let p = item.prepared, p.state == "ready" {
                PreparedBlock(item: item, prepared: p, onSend: onSend)
            }
            HStack(spacing: 8) {
                Button("Discuss") { bridge.discussItem(item) }
                Button("Snooze") { bridge.snoozeTask(id: item.id) }
                    .help("Until tomorrow morning")
                Spacer()
                if item.decision?.state != "open" {
                    Button("Not real") { onClose("dropped") }
                    Button("Done") { onClose("done") }
                        .buttonStyle(.borderedProminent)
                }
            }
            .controlSize(.small)
        }
        .padding(12)
        .background(.quaternary.opacity(0.4), in: RoundedRectangle(cornerRadius: 10))
    }

    @ViewBuilder
    private var meta: some View {
        let parts = [
            item.dueAt.isEmpty ? "" : "due \(item.dueAt.prefix(10))",
            item.thread,
            item.waitingSince.isEmpty ? "" : "waiting on them since \(item.waitingSince.prefix(10))",
        ].filter { !$0.isEmpty }
        if !parts.isEmpty {
            Text(parts.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// A drafted reply, steps or options the assistant left on the row.
struct PreparedBlock: View {
    @EnvironmentObject private var bridge: CoreBridge
    let item: TaskItem
    let prepared: Prepared
    let onSend: (Prepared) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(prepared.title.isEmpty ? "Prepared" : prepared.title)
                    .font(.caption.weight(.semibold))
                if prepared.stale {
                    Text("written before the latest news").font(.caption).foregroundStyle(.orange)
                }
            }
            Text(prepared.body).font(.callout).textSelection(.enabled)
            HStack {
                Button("Copy") {
                    NSPasteboard.general.clearContents()
                    NSPasteboard.general.setString(prepared.body, forType: .string)
                    bridge.decidePrepared(id: item.id, hash: prepared.hash, verdict: "used")
                }
                if prepared.canSend {
                    Button("Send…") { onSend(prepared) }
                }
                Button("Dismiss") {
                    bridge.decidePrepared(id: item.id, hash: prepared.hash, verdict: "dismissed")
                }
            }
            .controlSize(.small)
        }
        .padding(10)
        .background(.background.opacity(0.6), in: RoundedRectangle(cornerRadius: 8))
    }
}

/// Closing needs no typing: Done closes on "Close it"; Not real closes on any reason or on
/// "Drop it". The note is optional, and the assistant learns from all of it.
struct CloseItemSheet: View {
    @Environment(\.dismiss) private var dismiss
    let closing: Closing
    let onClose: (String) -> Void
    @State private var note = ""

    private var isDone: Bool { closing.state == "done" }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(isDone ? "Done: \(closing.item.title)" : "Not real: \(closing.item.title)")
                .font(.headline)
                .lineLimit(2)
            if !isDone {
                ForEach(CloseReasons.notReal, id: \.self) { chip in
                    Button {
                        finish(chip)
                    } label: {
                        Text(chip).frame(maxWidth: .infinity)
                    }
                    .controlSize(.large)
                }
            }
            TextField(isDone ? "What happened (optional)" : "Anything else (optional)", text: $note)
                .onSubmit { finish(nil) }
            Text("The assistant learns from this.").font(.caption).foregroundStyle(.secondary)
            HStack {
                Spacer()
                Button("Cancel", role: .cancel) { dismiss() }
                    .keyboardShortcut(.cancelAction)
                Button(isDone ? "Close it" : "Drop it") { finish(nil) }
                    .keyboardShortcut(.defaultAction)
            }
        }
        .padding(20)
        .frame(width: 420)
    }

    private func finish(_ chip: String?) {
        onClose(CloseReasons.resolution(chip: chip, note: note))
        dismiss()
    }
}

/// The one confirmation before a drafted reply is sent: who it goes to and under what
/// subject, from the mail's own record, never model text. A sent mail cannot be unsent.
struct SendSheet: View {
    @Environment(\.dismiss) private var dismiss
    let sending: Sending
    let onSend: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Send this reply?").font(.headline)
            Grid(alignment: .leading, horizontalSpacing: 10, verticalSpacing: 4) {
                GridRow { Text("To").foregroundStyle(.secondary); Text(sending.prepared.sendTo) }
                if !sending.prepared.sendCc.isEmpty {
                    GridRow { Text("Cc").foregroundStyle(.secondary); Text(sending.prepared.sendCc) }
                }
                if !sending.prepared.sendSubject.isEmpty {
                    GridRow { Text("Subject").foregroundStyle(.secondary); Text(sending.prepared.sendSubject) }
                }
            }
            ScrollView {
                Text(sending.prepared.body).frame(maxWidth: .infinity, alignment: .leading)
                    .textSelection(.enabled)
            }
            .frame(maxHeight: 220)
            HStack {
                Spacer()
                Button("Cancel", role: .cancel) { dismiss() }
                    .keyboardShortcut(.cancelAction)
                Button("Send") {
                    onSend()
                    dismiss()
                }
                .keyboardShortcut(.defaultAction)
            }
        }
        .padding(20)
        .frame(width: 480)
    }
}

/// One line, filed by the assistant in the issue chat it opens.
struct NewIssueSheet: View {
    @Environment(\.dismiss) private var dismiss
    let onFile: (String) -> Void
    @State private var text = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("New").font(.headline)
            TextField("What is it?", text: $text, axis: .vertical)
                .lineLimit(1...4)
                .onSubmit { file() }
            HStack {
                Spacer()
                Button("Cancel", role: .cancel) { dismiss() }
                    .keyboardShortcut(.cancelAction)
                Button("File it") { file() }
                    .keyboardShortcut(.defaultAction)
                    .disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
        .padding(20)
        .frame(width: 420)
    }

    private func file() {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return }
        onFile(t)
        dismiss()
    }
}
