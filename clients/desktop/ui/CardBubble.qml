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
    /// True only while `board` is a complete, live board: an empty list before the first
    /// refresh must not look like every issue has been closed.
    property bool boardReady: false

    readonly property bool isCall: String(root.card.type || "") === "call"
    readonly property string heading: String(root.card.title || "").length > 0
        ? String(root.card.title) : root.fallbackText.split("\n")[0]
    readonly property string bodyText: String(root.card.body || "").length > 0
        ? String(root.card.body)
        : (String(root.card.title || "").length > 0 ? root.fallbackText : "")
    readonly property var items: root.card.items || []

    /// The open board row for an issue id, or null when it has left the board.
    function rowFor(id) {
        for (let i = 0; i < root.board.length; ++i) {
            if (root.board[i].id === id)
                return root.board[i]
        }
        return null
    }

    /// Every issue the card names has left the board: it is history now and rests collapsed.
    readonly property bool stale: {
        if (!root.boardReady || root.items.length === 0)
            return false
        for (let i = 0; i < root.items.length; ++i) {
            if (root.rowFor(String(root.items[i].id || "")) !== null)
                return false
        }
        return true
    }
    readonly property bool collapsible: root.heading.length > 0
        && (root.bodyText.length > 0 || root.items.length > 0)
    /// A user tap pins this row; otherwise the board decides (closed cards rest shut).
    property bool overridden: false
    property bool expandedByUser: false
    readonly property bool expanded: !root.collapsible
        ? true
        : (root.overridden ? root.expandedByUser : !root.stale)
    onCardChanged: {
        root.overridden = false
        root.expandedByUser = false
    }
    function toggle() {
        root.expandedByUser = !root.expanded
        root.overridden = true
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

        // The whole heading is the hit target; the chevron is only its hint. A MouseArea
        // wraps the RowLayout rather than sitting inside it, because a Layout positions
        // its own children and an anchored MouseArea there is undefined behavior.
        MouseArea {
            id: cardToggle
            objectName: "cardToggle"
            visible: root.heading.length > 0
            Layout.fillWidth: true
            implicitHeight: headingRow.implicitHeight
            enabled: root.collapsible
            cursorShape: root.collapsible ? Qt.PointingHandCursor : Qt.ArrowCursor
            Accessible.name: root.expanded ? qsTr("Collapse card") : qsTr("Expand card")
            onClicked: root.toggle()

            RowLayout {
                id: headingRow
                anchors.fill: parent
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
                Kirigami.Icon {
                    visible: root.collapsible
                    source: root.expanded ? "arrow-down" : "arrow-right"
                    implicitWidth: 12
                    implicitHeight: 12
                }
            }
        }

        ColumnLayout {
            objectName: "cardDetails"
            visible: root.expanded
            Layout.fillWidth: true
            Layout.preferredHeight: root.expanded ? implicitHeight : 0
            spacing: Theme.spacing.s1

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
                model: root.items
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
                            visible: entry.prepared !== null
                            text: qsTr("Dismiss")
                            flat: true
                            onClicked: Mgr.decidePrepared(entry.row.id, entry.prepared.hash, "dismissed")
                        }
                        Controls.Button {
                            visible: !entry.answering
                            text: qsTr("Done")
                            flat: true
                            onClicked: Mgr.closeTask(entry.row.id, "done", "")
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
    }

    SendDialog { id: sendDialog; parent: Controls.Overlay.overlay; anchors.centerIn: parent }
}
