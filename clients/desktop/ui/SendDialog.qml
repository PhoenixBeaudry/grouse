// SPDX-License-Identifier: AGPL-3.0-or-later
import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import Grouse 1.0

/// The one confirmation before a drafted reply is sent: who it goes to and under what
/// subject (from K_ir's record of the mail, never model text). A sent mail cannot be
/// taken back, so the tap that sends is this dialog's, not the card's.
Controls.Dialog {
    id: dialog
    objectName: "sendDialog"
    property string itemId: ""
    property var prepared: null

    function ask(id, work) {
        itemId = id
        prepared = work
        open()
    }

    title: qsTr("Send this reply?")
    modal: true
    width: Math.min(480, (parent ? parent.width : 480) - 32)
    standardButtons: Controls.Dialog.Cancel
    onAccepted: Mgr.sendPrepared(dialog.itemId, dialog.prepared.hash,
                                 dialog.prepared.sendTo || "", dialog.prepared.sendCc || "")

    footer: Controls.DialogButtonBox {
        Controls.Button {
            objectName: "sendDialogSend"
            text: qsTr("Send")
            Controls.DialogButtonBox.buttonRole: Controls.DialogButtonBox.AcceptRole
        }
        Controls.Button {
            text: qsTr("Cancel")
            Controls.DialogButtonBox.buttonRole: Controls.DialogButtonBox.RejectRole
        }
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: Kirigami.Units.smallSpacing
        Controls.Label {
            // Plain text: a subject or body must not be able to draw a fake "To:" line.
            textFormat: Text.PlainText
            Layout.fillWidth: true
            wrapMode: Text.Wrap
            text: dialog.prepared ? qsTr("To: %1").arg(dialog.prepared.sendTo || "") : ""
        }
        Controls.Label {
            // Plain text: a subject or body must not be able to draw a fake "To:" line.
            textFormat: Text.PlainText
            Layout.fillWidth: true
            wrapMode: Text.Wrap
            visible: dialog.prepared !== null && (dialog.prepared.sendCc || "").length > 0
            text: dialog.prepared ? qsTr("Cc: %1").arg(dialog.prepared.sendCc || "") : ""
        }
        Controls.Label {
            // Plain text: a subject or body must not be able to draw a fake "To:" line.
            textFormat: Text.PlainText
            Layout.fillWidth: true
            wrapMode: Text.Wrap
            font.weight: Font.DemiBold
            text: dialog.prepared ? (dialog.prepared.sendSubject || "") : ""
        }
        Controls.Label {
            // Plain text: a subject or body must not be able to draw a fake "To:" line.
            textFormat: Text.PlainText
            Layout.fillWidth: true
            wrapMode: Text.Wrap
            maximumLineCount: 12
            elide: Text.ElideRight
            text: dialog.prepared ? (dialog.prepared.body || "") : ""
        }
    }
}
