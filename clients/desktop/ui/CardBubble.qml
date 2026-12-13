// SPDX-License-Identifier: AGPL-3.0-or-later
import QtQuick
import QtQuick.Layouts
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami
import Grouse 1.0

// A card a server posted into a chat (docs/CARDS.md).
//
// Every button comes from the BOARD (`board`, Mgr.myDayOpen), never from the card:
// the card names issues by id, so a decision already answered or a draft already used
// shows its current state, and a card a model wrote by hand cannot carry an action of
// its own. A `call` card shows each issue with its actions; a briefing or an update
// lists its issues, each opening its conversation.
Rectangle {
    id: root
    property var card: ({})
    /// The message text with the card block removed; the heading when the card has none.
    property string fallbackText: ""
    /// The open board rows (Mgr.myDayOpen). Rebinding on tasksChanged is what keeps the
    /// card's buttons current.
    property var board: []

    readonly property bool isCall: String(root.card.type || "") === "call"
    readonly property string heading: String(root.card.title || "").length > 0
        ? String(root.card.title) : root.fallbackText.split("\n")[0]
    readonly property string bodyText: String(root.card.body || "").length > 0
        ? String(root.card.body)
        : (String(root.card.title || "").length > 0 ? root.fallbackText : "")

    /// The open board row for an issue id, or null when it has left the board.
    function rowFor(id) {
        for (let i = 0; i < root.board.length; ++i) {
            if (root.board[i].id === id)
                return root.board[i]
        }
        return null
    }

    implicitHeight: col.implicitHeight + Theme.spacing.s2 * 2
    radius: Theme.radius.md
    color: Kirigami.Theme.alternateBackgroundColor
    border.color: Kirigami.Theme.highlightColor
    border.width: 1

    ColumnLayout {
        id: col
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.top: parent.top
        anchors.margins: Theme.spacing.s2
        spacing: Theme.spacing.s1

        Controls.Label {
            objectName: "cardHeading"
            visible: text.length > 0
            text: root.heading
            textFormat: Text.PlainText
            wrapMode: Text.Wrap
            font.weight: Font.DemiBold
            Layout.fillWidth: true
            renderType: Text.NativeRendering
        }
        Controls.Label {
            objectName: "cardBody"
            visible: text.length > 0
            text: root.bodyText
            // PlainText: model-written, sometimes from other people's mail.
            textFormat: Text.PlainText
            wrapMode: Text.Wrap
            Layout.fillWidth: true
            renderType: Text.NativeRendering
        }

        Repeater {
            model: root.card.items || []
            delegate: ColumnLayout {
                id: entry
                // The card's own copy of the issue ({id, title}); the same implicit
                // `modelData` the My Day delegates read.
                readonly property var ref: modelData
                readonly property var row: root.rowFor(String(entry.ref.id || ""))
                readonly property var decision: entry.row && entry.row.decision
                                                && entry.row.decision.options !== undefined
                                                ? entry.row.decision : null
                readonly property var prepared: entry.row && entry.row.prepared
                                                && entry.row.prepared.hash !== undefined
                                                ? entry.row.prepared : null
                /// Buttons are drawn for this issue: a call card, and the issue is still open.
                readonly property bool actionable: root.isCall && entry.row !== null
                /// The issue is an open decision, answered by its options instead of Done.
                readonly property bool answering: entry.decision !== null && entry.decision.state === "open"
                objectName: "cardEntry"
                Layout.fillWidth: true
                spacing: Theme.spacing.half

                // Left the board since the card was posted: the card's own words, struck
                // through, and nothing to press.
                Controls.Label {
                    visible: entry.row === null
                    text: String(entry.ref.title || entry.ref.id || "")
                    textFormat: Text.PlainText
                    font.strikeout: true
                    color: Kirigami.Theme.disabledTextColor
                    wrapMode: Text.Wrap
                    Layout.fillWidth: true
                    renderType: Text.NativeRendering
                }
                Controls.Label {
                    objectName: "cardItemTitle"
                    visible: entry.row !== null
                    text: entry.row ? String(entry.row.title || "") : ""
                    textFormat: Text.PlainText
                    color: Kirigami.Theme.linkColor
                    wrapMode: Text.Wrap
                    Layout.fillWidth: true
                    renderType: Text.NativeRendering
                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.PointingHandCursor
                        onClicked: Mgr.discussItem(entry.row.id, entry.row.title || "",
                                                   entry.row.thread || "")
                    }
                }
                Controls.Label {
                    visible: root.isCall && entry.prepared !== null
                    text: entry.prepared ? String(entry.prepared.body || "") : ""
                    textFormat: Text.PlainText
                    wrapMode: Text.Wrap
                    maximumLineCount: 6
                    elide: Text.ElideRight
                    Layout.fillWidth: true
                    renderType: Text.NativeRendering
                }
                RowLayout {
                    visible: entry.actionable
                    Layout.alignment: Qt.AlignRight
                    spacing: Theme.spacing.half
                    Repeater {
                        model: entry.answering ? entry.decision.options : []
                        delegate: Controls.Button {
                            text: modelData.label
                            flat: true
                            onClicked: Mgr.answerDecision(entry.row.id, modelData.id)
                        }
                    }
                    Controls.Button {
                        visible: entry.prepared !== null && entry.prepared.canSend === true
                        text: qsTr("Send…")
                        flat: true
                        onClicked: sendDialog.ask(entry.row.id, entry.prepared)
                    }
                    Controls.Button {
                        visible: entry.prepared !== null
                        text: qsTr("Copy")
                        flat: true
                        onClicked: {
                            Mgr.copyToClipboard(entry.prepared.body)
                            Mgr.decidePrepared(entry.row.id, entry.prepared.hash, "used")
                        }
                    }
                    Controls.Button {
                        visible: entry.prepared !== null && entry.prepared.state === "ready"
                        text: qsTr("Dismiss")
                        flat: true
                        onClicked: Mgr.decidePrepared(entry.row.id, entry.prepared.hash, "dismissed")
                    }
                    Controls.Button {
                        visible: !entry.answering
                        text: qsTr("Done")
                        flat: true
                        onClicked: Mgr.closeTask(entry.row.id, "done", "done from a card")
                    }
                    Controls.Button {
                        visible: !entry.answering
                        text: qsTr("Snooze")
                        flat: true
                        onClicked: Mgr.snoozeTaskToMorning(entry.row.id)
                    }
                }
            }
        }
    }

    SendDialog { id: sendDialog; parent: Controls.Overlay.overlay; anchors.centerIn: parent }
}
