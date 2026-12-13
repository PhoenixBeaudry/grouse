// SPDX-License-Identifier: AGPL-3.0-or-later

//! Cards: structured rows a server posts into a chat (docs/CARDS.md).
//!
//! A card travels as an ordinary assistant message: readable text first, then one
//! fenced block tagged `grouse-card` holding a small JSON object. goose stores and
//! replays it like any other message, so a card survives a reload, a cache and a
//! compaction without anything new on the server. This module lifts the block out of
//! the text so a client can draw a card, and leaves the text a client without card
//! support would show anyway.
//!
//! What a card can NOT do, by construction: carry an action. A card names issues by
//! id; every button a client draws comes from the board data for that id (its
//! prepared work, its decision options, their hashes). A model can write a fenced
//! block too, so a card's words are display text and nothing more.

use serde_json::{Map, Value};


/// The fence tag. A block with any other tag is ordinary text.
pub const FENCE: &str = "```grouse-card";

/// The card format this core understands. A newer `v` is shown as its text.
pub const VERSION: u64 = 1;

/// The kinds of card a client draws. Anything else is shown as its text.
pub const TYPES: &[&str] = &["briefing", "update", "call"];

const MAX_TITLE: usize = 160;
const MAX_BODY: usize = 4000;
const MAX_ITEMS: usize = 12;

/// Split a message into the text to show and the card it carries, if any.
///
/// Returns the text unchanged and `None` when there is no complete, valid card block:
/// a half-streamed fence, a block that is not JSON, an unknown `v` or `type`. On a
/// valid card the block is removed from the text and the card comes back as compact
/// JSON holding only the fields this format defines (see [`normalise`]).
pub fn split(text: &str) -> (String, Option<String>) {
    let Some(start) = text.find(FENCE) else {
        return (text.to_string(), None);
    };
    let after_tag = start + FENCE.len();
    let Some(newline) = text[after_tag..].find('\n') else {
        return (text.to_string(), None);
    };
    // The tag must end the line: "```grouse-cards" is someone else's block.
    if !text[after_tag..after_tag + newline].trim().is_empty() {
        return (text.to_string(), None);
    }
    let body_start = after_tag + newline + 1;
    let Some(close) = text[body_start..].find("```") else {
        return (text.to_string(), None);
    };
    let block = &text[body_start..body_start + close];
    let Some(card) = normalise(block) else {
        return (text.to_string(), None);
    };
    let end = body_start + close + 3;
    let shown = format!("{}{}", text[..start].trim_end(), text[end..].trim_end());
    (shown.trim().to_string(), Some(card))
}

/// Parse and bound one card. Only the defined fields survive, each cut to its limit,
/// so a client never has to guard against a field it does not know or a body the
/// size of a book.
fn normalise(block: &str) -> Option<String> {
    let value: Value = serde_json::from_str(block.trim()).ok()?;
    let object = value.as_object()?;
    if object.get("v").and_then(Value::as_u64) != Some(VERSION) {
        return None;
    }
    let kind = object.get("type").and_then(Value::as_str)?;
    if !TYPES.contains(&kind) {
        return None;
    }
    let text = |key: &str, max: usize| -> String {
        let s = object.get(key).and_then(Value::as_str).unwrap_or("").trim();
        s.chars().take(max).collect()
    };
    let items: Vec<Value> = object
        .get("items")
        .and_then(Value::as_array)
        .map(|list| list.iter().filter_map(item_ref).take(MAX_ITEMS).collect())
        .unwrap_or_default();
    // A call card is about exactly one issue; without one there is nothing to draw.
    if kind == "call" && items.is_empty() {
        return None;
    }
    let refs: Vec<String> = items
        .iter()
        .map(|r| {
            format!(
                "{{\"id\":{},\"title\":{}}}",
                quote(r["id"].as_str().unwrap_or("")),
                quote(r["title"].as_str().unwrap_or(""))
            )
        })
        .collect();
    Some(format!(
        "{{\"v\":{VERSION},\"type\":{},\"id\":{},\"title\":{},\"body\":{},\"at\":{},\"items\":[{}]}}",
        quote(kind),
        quote(&text("id", 80)),
        quote(&text("title", MAX_TITLE)),
        quote(&text("body", MAX_BODY)),
        quote(&text("at", 40)),
        refs.join(",")
    ))
}

/// A JSON string literal. Written field by field rather than through a map so the
/// canonical form does not depend on whether serde_json was built to keep key order.
fn quote(s: &str) -> String {
    serde_json::to_string(s).unwrap_or_else(|_| "\"\"".to_string())
}

/// The message a card came from: the inverse of [`split`] for a card in canonical
/// form. A cached row stores the split item; rebuilding the store from the cache needs
/// the original text back, or a replayed copy of the same message would compare as
/// changed. A server that writes the canonical form (docs/CARDS.md) round-trips
/// exactly; any other spelling still shows the same card and costs one redraw.
pub fn join(text: &str, card: &str) -> String {
    if card.is_empty() {
        return text.to_string();
    }
    if text.is_empty() {
        return format!("{FENCE}\n{card}\n```");
    }
    format!("{text}\n\n{FENCE}\n{card}\n```")
}

/// One issue a card names: `{"id": "...", "title": "..."}`. The title is what to show
/// when the issue is no longer on the board (closed since the card was posted).
fn item_ref(value: &Value) -> Option<Value> {
    let object = value.as_object()?;
    let id = object.get("id").and_then(Value::as_str)?.trim();
    if id.is_empty() || id.len() > 80 {
        return None;
    }
    let title: String = object
        .get("title")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim()
        .chars()
        .take(MAX_TITLE)
        .collect();
    let mut out = Map::new();
    out.insert("id".into(), Value::from(id));
    out.insert("title".into(), Value::from(title));
    Some(Value::Object(out))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn card(json: &str) -> String {
        format!("Your morning: two things need you.\n\n```grouse-card\n{json}\n```\n")
    }

    #[test]
    fn a_card_block_is_lifted_out_and_the_text_stays_readable() {
        let (text, found) = split(&card(
            r#"{"v":1,"type":"briefing","id":"crd_1","title":"This morning",
                "body":"Two things need you.","items":[{"id":"itm_a","title":"Book the room"}]}"#,
        ));
        assert_eq!(text, "Your morning: two things need you.");
        let found: Value = serde_json::from_str(&found.expect("a card")).unwrap();
        assert_eq!(found["type"], "briefing");
        assert_eq!(found["items"][0]["id"], "itm_a");
        assert_eq!(found["items"][0]["title"], "Book the room");
    }

    #[test]
    fn anything_short_of_a_complete_valid_card_is_left_as_text() {
        let cases = [
            "no card here".to_string(),
            "half streamed\n```grouse-card\n{\"v\":1,".to_string(),
            card("not json"),
            card(r#"{"v":2,"type":"briefing"}"#),
            card(r#"{"v":1,"type":"launch_rockets"}"#),
            card(r#"{"v":1,"type":"call","items":[]}"#),
            "```grouse-cards\n{\"v\":1,\"type\":\"update\"}\n```".to_string(),
        ];
        for case in cases {
            let (text, found) = split(&case);
            assert!(found.is_none(), "{case:?} should not be a card");
            assert_eq!(text, case, "the text is untouched");
        }
    }

    #[test]
    fn only_the_defined_fields_survive_and_each_is_bounded() {
        let long = "x".repeat(10_000);
        let items: Vec<String> = (0..30)
            .map(|i| format!(r#"{{"id":"itm_{i}","title":"t"}}"#))
            .collect();
        let (_, found) = split(&card(&format!(
            r#"{{"v":1,"type":"update","title":"{long}","body":"{long}","items":[{}],
                "approve":"send it","hash":"abc"}}"#,
            items.join(",")
        )));
        let found: Value = serde_json::from_str(&found.unwrap()).unwrap();
        assert!(found.get("approve").is_none() && found.get("hash").is_none());
        assert_eq!(found["title"].as_str().unwrap().len(), MAX_TITLE);
        assert_eq!(found["body"].as_str().unwrap().len(), MAX_BODY);
        assert_eq!(found["items"].as_array().unwrap().len(), MAX_ITEMS);
    }

    #[test]
    fn a_canonical_card_message_round_trips_exactly() {
        let (text, found) = split(&card(
            r#"{"type":"update","v":1,"title":"Ludo answered","items":[{"id":"itm_l"}]}"#,
        ));
        let found = found.unwrap();
        assert_eq!(
            found,
            r#"{"v":1,"type":"update","id":"","title":"Ludo answered","body":"","at":"","items":[{"id":"itm_l","title":""}]}"#
        );
        let rebuilt = join(&text, &found);
        assert_eq!(split(&rebuilt), (text.clone(), Some(found.clone())));
        assert_eq!(rebuilt, format!("{text}\n\n```grouse-card\n{found}\n```"));
    }

    #[test]
    fn the_server_writer_and_the_core_agree_on_escapes() {
        // The block goose-notify's `card_block` writes for awkward input (quotes, a tab,
        // a control character, U+2028, non-ASCII, a backslash). The core must re-serialise
        // it to the same bytes, or a reopen redraws the card.
        let server = "{\"v\":1,\"type\":\"briefing\",\"id\":\"\",\"title\":\"Caf\u{e9} \\\"today\\\"\\tx\",\"body\":\"line1\\nline2\\u0001 \u{2028} \u{e9}\",\"at\":\"\",\"items\":[{\"id\":\"itm_\u{e9}\",\"title\":\"a/b\\\\c\"}]}";
        let (_, found) = split(&format!("```grouse-card\n{server}\n```"));
        assert_eq!(found.as_deref(), Some(server));
    }

    #[test]
    fn text_after_the_block_is_kept() {
        let (text, found) = split(
            "Before.\n```grouse-card\n{\"v\":1,\"type\":\"update\",\"title\":\"t\"}\n```\nAfter.",
        );
        assert!(found.is_some());
        assert_eq!(text, "Before.\nAfter.");
    }
}
