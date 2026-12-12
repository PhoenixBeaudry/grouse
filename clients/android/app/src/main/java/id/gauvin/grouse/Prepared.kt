// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Work the assistant left on a row: a reply drafted as the user, the steps to get the
 * thing done, or the choices with what each costs (assistant-state `meta.prepared`,
 * lifted to a top-level `prepared` by the core's projection in `tasks.rs`).
 *
 * It is text for the user to use. Nothing here sends it: the card copies it, and records
 * that it was used or dismissed against [hash], the hash of exactly this text. The server
 * refuses a verdict that quotes any other version.
 */
data class Prepared(
    /** `reply` | `steps` | `options`. */
    val kind: String,
    val title: String,
    val body: String,
    val hash: String,
    /** `ready` until the user copies it (`used`). A dismissed one never reaches a client. */
    val state: String = "ready",
    /** The row has had news since this was written. */
    val stale: Boolean = false,
    /** The mail it was written from asked for something other than an answer. */
    val oddRequest: Boolean = false,
)

/** The prepared work a row carries, or null. A card needs the text and the hash a verdict
 *  quotes, so a row missing either reads as an ordinary row, as does a server too old to
 *  send the field. */
internal fun preparedFrom(el: JsonElement?): Prepared? {
    val p = el as? JsonObject ?: return null
    fun text(key: String) = p[key]?.jsonPrimitive?.contentOrNull.orEmpty()
    val body = text("body")
    val hash = text("hash")
    if (body.isBlank() || hash.isBlank()) return null
    return Prepared(
        kind = text("kind"),
        title = text("title"),
        body = body,
        hash = hash,
        state = text("state").ifBlank { "ready" },
        stale = p["stale"]?.jsonPrimitive?.booleanOrNull ?: false,
        oddRequest = p["odd_request"]?.jsonPrimitive?.booleanOrNull ?: false,
    )
}

/** The small line above prepared work: what it is, and what has happened to it. */
internal fun preparedLabel(p: Prepared): String {
    val what = when (p.kind) {
        "reply" -> "Draft reply"
        "steps" -> "Steps"
        "options" -> "Options"
        else -> "Prepared"
    }
    return listOfNotNull(
        what,
        "copied".takeIf { p.state == "used" },
        "written before the latest news".takeIf { p.stale },
    ).joinToString(" · ")
}
