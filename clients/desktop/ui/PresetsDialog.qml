import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami

// Composer presets (gh#124): the saved goose recipes, offered as one-tap starts
// from the composer. A preset IS a recipe — its prompt, instructions, settings and
// extensions live on the goose server — so a "Deep Research"-style preset is just a
// recipe with web-search/delegate tools; picking one starts a recipe chat via the
// same Mgr.runRecipe the Recipes dialog uses.
Controls.Dialog {
    id: dialog
    title: qsTr("Presets")
    modal: true
    standardButtons: Controls.Dialog.Close
    closePolicy: Controls.Popup.CloseOnEscape
    width: Math.min(520, parent ? parent.width - 32 : 520)
    height: Math.min(560, parent ? parent.height - 32 : 560)

    property var presets: []
    function refresh() {
        const list = []
        const rs = Mgr.recipes ? Mgr.recipes : []
        for (let i = 0; i < rs.length; ++i) {
            const r = rs[i]
            const meta = r.recipe ? r.recipe : {}
            list.push({
                id: String(r.id),
                title: String(meta.title || r.id),
                description: String(meta.description || ""),
            })
        }
        dialog.presets = list
    }
    onAboutToShow: refresh()

    function pick(p) {
        if (!p || !p.id) return
        Mgr.runRecipe(p.id)
        dialog.close()
    }

    contentItem: Item {
        Controls.Label {
            anchors.centerIn: parent
            visible: dialog.presets.length === 0
            text: qsTr("No recipe presets on the server yet — save one in Recipes.")
            opacity: 0.6
        }
        ListView {
            anchors.fill: parent
            visible: dialog.presets.length > 0
            clip: true
            model: dialog.presets
            spacing: Kirigami.Units.smallSpacing
            delegate: Controls.Button {
                width: ListView.view.width
                height: modelData.description.length > 0 ? 48 : 30
                flat: true
                onClicked: dialog.pick(modelData)
                contentItem: Column {
                    spacing: 1
                    width: parent.width
                    Controls.Label {
                        text: modelData.title
                        elide: Text.ElideRight
                        width: parent.width
                    }
                    Controls.Label {
                        visible: modelData.description.length > 0
                        text: modelData.description
                        font: Kirigami.Theme.smallFont
                        opacity: 0.65
                        elide: Text.ElideRight
                        width: parent.width
                    }
                }
            }
        }
    }
}
