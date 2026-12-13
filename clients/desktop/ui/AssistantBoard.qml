// SPDX-License-Identifier: AGPL-3.0-or-later
import QtQuick
import QtQuick.Layouts
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami
import Grouse 1.0

/// The compact board pinned above the Assistant chat: three counts (Your call, Working on
/// it, Waiting on them), the top of "Your call", and "All" for the full list. The groups
/// match the phone's `boardSummary`: an open, awake row is his call unless it is waiting
/// on someone else; handed work counts while it is running or waiting for review.
Rectangle {
    id: board
    objectName: "assistantBoard"
    property bool expanded: true

    function yourCall() {
        const out = []
        const rows = Mgr.myDayOpen
        for (let i = 0; i < rows.length; i++)
            if (!Mgr.rowSnoozed(rows[i]) && !(rows[i].waitingSince || ""))
                out.push(rows[i])
        return out
    }
    function waiting() {
        const out = []
        const rows = Mgr.myDayOpen
        for (let i = 0; i < rows.length; i++)
            if (!Mgr.rowSnoozed(rows[i]) && (rows[i].waitingSince || ""))
                out.push(rows[i])
        return out
    }
    function working() {
        const out = []
        const rows = Mgr.myDayHanded
        for (let i = 0; i < rows.length; i++)
            if (rows[i].state === "running" || rows[i].state === "review")
                out.push(rows[i])
        return out
    }
    readonly property var callRows: yourCall()
    readonly property int workingCount: working().length
    readonly property int waitingCount: waiting().length

    onVisibleChanged: if (visible) Mgr.refreshTasks()
    implicitHeight: col.implicitHeight + Kirigami.Units.smallSpacing * 2
    radius: 8
    color: Qt.rgba(Kirigami.Theme.textColor.r, Kirigami.Theme.textColor.g,
                   Kirigami.Theme.textColor.b, 0.05)

    ColumnLayout {
        id: col
        anchors.fill: parent
        anchors.margins: Kirigami.Units.smallSpacing
        spacing: 2

        RowLayout {
            Layout.fillWidth: true
            spacing: Kirigami.Units.largeSpacing
            Repeater {
                model: [
                    { label: qsTr("Your call"), n: board.callRows.length },
                    { label: qsTr("Working on it"), n: board.workingCount },
                    { label: qsTr("Waiting on them"), n: board.waitingCount }
                ]
                delegate: ColumnLayout {
                    objectName: "boardCount"
                    readonly property int count: modelData.n
                    Layout.fillWidth: true
                    spacing: 0
                    Controls.Label { text: String(modelData.n); font.weight: Font.DemiBold }
                    Controls.Label {
                        text: modelData.label
                        color: Kirigami.Theme.disabledTextColor
                        font.pixelSize: Math.max(11, Math.round(Kirigami.Theme.defaultFont.pixelSize * 0.85))
                    }
                }
            }
            Controls.ToolButton {
                icon.name: board.expanded ? "go-up" : "go-down"
                onClicked: board.expanded = !board.expanded
            }
        }

        Repeater {
            model: board.expanded ? board.callRows.slice(0, 3) : []
            delegate: Controls.ItemDelegate {
                objectName: "boardRow"
                readonly property var row: modelData
                Layout.fillWidth: true
                text: String(modelData.title || "")
                onClicked: Mgr.discussItem(modelData.id, modelData.title || "", modelData.thread || "")
            }
        }

        RowLayout {
            Layout.fillWidth: true
            visible: board.expanded
            Item { Layout.fillWidth: true }
            Controls.Button {
                objectName: "boardAll"
                text: qsTr("All")
                flat: true
                onClicked: Mgr.openMyDay()
            }
        }
    }
}
