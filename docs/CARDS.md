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
