// SPDX-License-Identifier: AGPL-3.0-or-later
import QtQuick
import QtQuick.Layouts
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami

/// Closing an item: no typing needed. Done closes on "Close it"; Not real closes on any
/// reason chip or on "Drop it". The note is optional either way. The chip labels are
/// sent as-is and the assistant counts them (assistant-state `feedback.REASONS`; the
/// phone's CloseItemDialog.kt offers the same four).
Controls.Dialog {
    id: dialog
    objectName: "closeItemDialog"
    property string itemId: ""
    property string itemTitle: ""
    property string itemState: "done"
    readonly property bool isDone: itemState === "done"
    readonly property var reasons: ["Not mine", "Already handled", "Just a notification", "Spam or marketing"]

    signal closeRequested(string id, string state, string resolution)

    /// The chip, the note, both joined by " — ", or nothing. The server reads the same
    /// separator back.
    function resolution(chip, note) {
        const n = (note || "").trim()
        if (!chip)
            return n
        return n.length === 0 ? chip : chip + " — " + n
    }
    function openItem(id, title, state) {
        itemId = id
        itemTitle = title.length > 60 ? title.substring(0, 60) + "…" : title
        itemState = state
        noteField.text = ""
        open()
    }
    function finish(chip) {
        closeRequested(itemId, itemState, resolution(chip, noteField.text))
        close()
    }

    modal: true
    width: 440
    title: isDone ? qsTr("Done: %1").arg(itemTitle) : qsTr("Not real: %1").arg(itemTitle)

    contentItem: ColumnLayout {
        spacing: Kirigami.Units.smallSpacing
        Repeater {
            model: dialog.isDone ? [] : dialog.reasons
            delegate: Controls.Button {
                objectName: "reasonChip"
                Layout.fillWidth: true
                text: modelData
                onClicked: dialog.finish(modelData)
            }
        }
        Controls.TextField {
            id: noteField
            Layout.fillWidth: true
            placeholderText: dialog.isDone ? qsTr("What happened (optional)")
                                           : qsTr("Anything else (optional)")
            onAccepted: dialog.finish("")
        }
        Controls.Label {
            Layout.fillWidth: true
            text: qsTr("The assistant learns from this.")
            color: Kirigami.Theme.disabledTextColor
            font.pixelSize: Math.max(11, Math.round(Kirigami.Theme.defaultFont.pixelSize * 0.9))
        }
    }
    footer: Controls.DialogButtonBox {
        Controls.Button {
            objectName: "closeConfirm"
            text: dialog.isDone ? qsTr("Close it") : qsTr("Drop it")
            onClicked: dialog.finish("")
        }
        Controls.Button {
            text: qsTr("Cancel")
            onClicked: dialog.close()
        }
    }
}
