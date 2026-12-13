// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** One card a server posted into a chat (docs/CARDS.md), as the core hands it over in
 *  `Item.card`: already validated and bounded, so this only reads it. */
data class ChatCard(
    val type: String,
    val title: String,
    val body: String,
    val items: List<CardItemRef>,
)

/** An issue a card names. [title] is the card's own copy, shown when the issue has left
 *  the board since the card was posted. */
data class CardItemRef(val id: String, val title: String)

/** The card in [json], or null when it is empty or unreadable (the row then draws as the
 *  plain assistant text it also carries). Pure, so it is unit-tested. */
internal fun parseCard(json: String): ChatCard? {
    if (json.isBlank()) return null
    val root = try { Json.parseToJsonElement(json) as? JsonObject } catch (e: Exception) { null }
        ?: return null
    fun text(o: JsonObject, key: String) = o[key]?.jsonPrimitive?.contentOrNull.orEmpty()
    val items = (root["items"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = text(o, "id")
        if (id.isBlank()) null else CardItemRef(id, text(o, "title"))
    }
    return ChatCard(text(root, "type"), text(root, "title"), text(root, "body"), items)
}

/**
 * A card row in the chat.
 *
 * Every button comes from the BOARD, never from the card: the card names issues by id and
 * this looks each one up in `cm.openTasks`, so a decision already answered or a draft
 * already used shows its current state, and a card a model wrote by hand can not carry an
 * action of its own. A `call` card shows its issue with the row's full actions; a briefing
 * or an update lists its issues, each opening its chat.
 */
@Composable
internal fun CardRow(cm: ConnectionManager, card: ChatCard, text: String, toChat: () -> Unit = {}) {
    val board = cm.openTasks.value.associateBy { it.id }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            val heading = card.title.ifBlank { text.lineSequence().firstOrNull().orEmpty() }
            if (heading.isNotBlank()) {
                Text(heading, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            val body = card.body.ifBlank { text.takeIf { card.title.isNotBlank() }.orEmpty() }
            if (body.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
            card.items.forEach { ref ->
                Spacer(Modifier.height(8.dp))
                val t = board[ref.id]
                when {
                    t == null -> Text(
                        // Left the board since the card was posted: the card's own words,
                        // struck through, and nothing to press.
                        ref.title.ifBlank { ref.id },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        textDecoration = TextDecoration.LineThrough,
                    )
                    card.type == "call" -> TaskRow(
                        t,
                        onDone = { cm.closeTask(t.id, "done", "done from a card") },
                        onDrop = { cm.closeTask(t.id, "dropped", "not real, from a card") },
                        onSnooze = { cm.snoozeTask(t.id, nextMorning().toString(), "snoozed from a card") },
                        onAnswer = { option -> cm.answerDecision(t.id, option) },
                        onPrepared = { p, verdict ->
                                    if (verdict == "send") cm.sendPrepared(t.id, p.hash)
                                    else cm.decidePrepared(t.id, p.hash, verdict)
                                },
                        onOpen = { cm.discussItem(t); toChat() },
                    )
                    else -> Text(
                        t.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { cm.discussItem(t); toChat() },
                    )
                }
            }
        }
    }
}
