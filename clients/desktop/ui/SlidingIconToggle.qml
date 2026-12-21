// SPDX-License-Identifier: AGPL-3.0-or-later
import QtQuick
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami

// A two-position slide toggle: one icon for OFF on the left, one for ON on the
// right, and a thumb that slides between them. Used for the New chat row's kind
// instead of a text label + stock Switch: the choice reads as a chat-vs-dev pair
// without spending words on it, and the resting position (left) is the default.
Controls.AbstractButton {
    id: root
    property string offIconSource: ""
    property string onIconSource: ""
    property string accessibleName: ""

    checkable: true
    hoverEnabled: true
    padding: 0
    focusPolicy: Qt.StrongFocus
    implicitWidth: track.implicitWidth
    implicitHeight: track.implicitHeight

    Accessible.role: Accessible.CheckBox
    Accessible.name: root.accessibleName
    Accessible.checkable: true
    Accessible.checked: root.checked

    contentItem: Rectangle {
        id: track
        objectName: "slidingToggleTrack"
        implicitWidth: 58
        implicitHeight: 30
        radius: height / 2
        color: Kirigami.Theme.alternateBackgroundColor
        border.width: 1
        border.color: root.checked ? Kirigami.Theme.highlightColor
                                   : Kirigami.Theme.disabledTextColor

        Rectangle {
            id: thumb
            objectName: "slidingToggleThumb"
            y: 2
            width: 26
            height: 26
            radius: width / 2
            x: root.checked ? track.width - width - 2 : 2
            color: Kirigami.Theme.highlightColor
            Behavior on x {
                NumberAnimation { duration: 160; easing.type: Easing.OutCubic }
            }
        }

        Item {
            width: parent.width / 2
            height: parent.height
            anchors.left: parent.left
            Kirigami.Icon {
                anchors.centerIn: parent
                source: root.offIconSource
                isMask: true
                color: root.checked ? Kirigami.Theme.disabledTextColor
                                    : Kirigami.Theme.highlightedTextColor
                implicitWidth: 16
                implicitHeight: 16
            }
        }
        Item {
            width: parent.width / 2
            height: parent.height
            anchors.right: parent.right
            Kirigami.Icon {
                anchors.centerIn: parent
                source: root.onIconSource
                isMask: true
                color: root.checked ? Kirigami.Theme.highlightedTextColor
                                    : Kirigami.Theme.disabledTextColor
                implicitWidth: 16
                implicitHeight: 16
            }
        }
    }
}
