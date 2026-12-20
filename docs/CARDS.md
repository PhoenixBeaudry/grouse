# Cards

A card is a structured row a server posts into a chat: a morning briefing, an
update about an issue, or a call that needs a yes. It travels as an ordinary
assistant message, so goose stores, replays and compacts it like any other, and a
client without card support shows readable text.

## Wire format

Readable text first, then one fenced block tagged `grouse-card` holding a JSON
object:

````
Sam answered about the room.

```grouse-card
{"v":1,"type":"call","id":"crd_81","title":"Sam answered","body":"He can do Tuesday.","at":"2026-12-14T09:10:00Z","items":[{"id":"itm_s","title":"Book the room"}]}
```
````

| field | meaning |
|---|---|
| `v` | format version; this core reads `1` and shows anything else as text |
| `type` | `briefing`, `update` or `call`; anything else is shown as text |
| `id` | the poster's own id for the card (dedupe, logs); may be empty |
| `title` | the heading; when empty, the first line of the text heads the card |
| `body` | plain text under the heading; when empty and a title is set, the message text is the body |
| `at` | ISO instant the poster wrote it; informational |
| `items` | issues the card is about, `{id, title}`; the title is shown if the issue has left the board. A `call` needs at least one |

Limits: title 160 characters, body 4000, 12 items, ids 80. The core cuts to these
and drops every other field.

**Canonical form.** Write the block exactly as the core re-serialises it: keys in
the order above, every field present, no spaces, `items` entries as
`{"id":…,"title":…}`, and the text and block separated by one blank line. A card
in that form round-trips byte-for-byte through a client's cache; any other
spelling still shows the same card but is redrawn once when a reopened chat meets
the server's copy.

## What a card cannot do

A card carries no action. Every button a client draws comes from the board row
the card names (its open decision, its prepared work and that work's hash), read
at the time the card is shown. So a decision answered elsewhere shows as
answered, and a card written by a model, which can write a fenced block like
anyone else, can do nothing a board row could not already do.

## Clients

- Core: `cards::split` lifts the block into `Item::card` (compact JSON) and
  leaves `Item::text` without it; `cards::join` puts it back when a cached row is
  rebuilt into the store.
- Android: `Cards.kt` (`CardRow`), from `ChatMessage.card`.
- Desktop: `ui/CardBubble.qml`, from the row's `card` map.
- A `call` card shows each issue with its actions; `briefing` and `update` list
  their issues, each opening the issue's conversation.
- A card's heading collapses and expands it. A card whose named issues have ALL left
  the board (Done, Not real, expired) starts collapsed — once a complete, live board is
  known, so a not-yet-loaded or failed refresh never looks like "closed". Tapping the
  heading shows the card's body and the struck-through issue again.

## Organising chats

Chats the assistant owns are tagged when they are created (goose stores `_meta.tags`
at `session/new` only, filters on them, and does not return them):

| tag | area chat | issue chat |
|---|---|---|
| `grouse.project` | `assistant` | `assistant` |
| `grouse.role` | `area` | `issue` |
| `grouse.area` | its label | the item's area, when it has one |
| `grouse.item` | — | the board item's id |

An **issue chat** is one board item's own conversation (`Core::open_issue`). It sits in
the same server-side label → conversation map as an area chat, under the label
`issue-<id>` spelled the way the map spells labels (lowercase, every run of other
characters one `-`; `tasks::issue_label`). It is created the first time it is opened,
titled `Issue: <title>`, and opens with the item's context: a header naming the item and
the tools that act on it, then the item's own note.

The **+ box** (`Core::new_issue`) creates a board item from one piece of text (first line
the title, the whole text the detail), opens its issue chat, and the client sends the
text as the chat's first message. The issue chat's context tells the model to decide
what the item is and file it.
