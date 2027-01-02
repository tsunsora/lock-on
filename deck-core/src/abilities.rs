//! Presentation shared by the Windows card inspector and Android card details.
use crate::model::Card;

#[derive(serde::Serialize)]
pub struct Ability {
    pub title: String,
    pub limit: String,
    pub cost: String,
    pub payment: String,
    pub body: String,
}

pub fn errata(card: &Card) -> String {
    if card.corrected_text.is_some() {
        format!(
            "Shows corrected text. Printed: {}",
            readable_effect(&card.text)
        )
    } else {
        String::new()
    }
}

// Normalize only presentation. Imported text also feeds rules and search.
fn readable_effect(raw: &str) -> String {
    let mut text = String::with_capacity(raw.len());
    let mut previous = None;
    for ch in raw.chars() {
        if matches!(previous, Some('】' | ']' | '>'))
            && (ch.is_alphanumeric() || matches!(ch, '【' | '[' | '<' | '('))
            || ch == '<' && previous.is_some_and(char::is_alphanumeric)
        {
            text.push(' ');
        }
        if let Some(amount) = resource_amount(ch) {
            text.push_str(&amount.to_string());
        } else {
            text.push(ch);
        }
        previous = Some(ch);
    }
    text
}

fn resource_amount(ch: char) -> Option<u32> {
    match ch {
        '①'..='⑳' => Some(ch as u32 - '①' as u32 + 1),
        '⓪' => Some(0),
        _ => None,
    }
}

// A payment ends at the colon preceding the effect. A colon introducing a
// list, or a reference to an amount paid elsewhere, is not an activation cost.
fn activation_cost(body: &str, activated: bool) -> Option<(String, String, &str)> {
    let (prefix, effect) = body.split_once(['：', ':'])?;
    let effect = effect.trim_start();
    if effect.is_empty() {
        return None;
    }
    let prefix = prefix.trim();
    let first = prefix.chars().next()?;
    let (cost, action) = if let Some(amount) = resource_amount(first) {
        let rest = prefix[first.len_utf8()..].trim_start();
        if rest.is_empty() {
            return Some((amount.to_string(), String::new(), effect));
        }
        (
            amount.to_string(),
            rest.strip_prefix([',', '，'])?.trim_start(),
        )
    } else {
        (String::new(), prefix)
    };
    if action.is_empty()
        || (cost.is_empty()
            && (!activated
                || !matches!(
                    action.split_whitespace().next()?,
                    "Rest" | "Exile" | "Discard" | "Destroy" | "Return"
                )))
    {
        return None;
    }
    let mut payment = readable_effect(action);
    if let Some(initial) = payment.get_mut(..1) {
        initial.make_ascii_uppercase();
    }
    Some((cost, payment, effect))
}

pub fn parse(raw: &str) -> Vec<Ability> {
    if raw.trim() == "-" {
        return Vec::new();
    }
    raw.lines()
        .map(str::trim)
        .filter(|line| !line.is_empty())
        .map(ability)
        .collect()
}

// Only promote prefixes. Inline keywords and bracketed card names are part
// of the sentence, and an incomplete prefix must remain readable as text.
fn ability(mut body: &str) -> Ability {
    let mut title = String::new();
    let mut limit = "";
    let mut activated = false;
    loop {
        let alternative = !title.is_empty() && body.starts_with("/【");
        let prefix = if alternative { &body[1..] } else { body };
        let Some((tag, rest)) = prefix.strip_prefix('【').and_then(|s| s.split_once('】')) else {
            break;
        };
        if tag.trim().is_empty() || tag.contains('【') {
            break;
        }
        let tag = tag.trim();
        activated |= tag.split(['･', '・', ' ']).next() == Some("Activate");
        if !title.is_empty() && tag == "Once per Turn" && !alternative && limit.is_empty() {
            limit = tag;
        } else {
            if !title.is_empty() {
                title.push_str(if alternative { " / " } else { " · " });
            }
            title.push_str(tag);
        }
        body = rest.trim_start();
    }
    if let Some((keyword, rest)) = body.strip_prefix('<').and_then(|s| s.split_once('>'))
        && !keyword.trim().is_empty()
        && !keyword.contains('<')
    {
        if !title.is_empty() {
            title.push_str(" · ");
        }
        title.push_str(keyword.trim());
        body = rest.trim_start();
        if let Some(reminder) = body.strip_prefix('(').and_then(|s| s.strip_suffix(')'))
            && !reminder.contains(['(', ')'])
        {
            body = reminder;
        }
    }
    let (cost, payment, body) = if title.is_empty() {
        None
    } else {
        activation_cost(body, activated)
    }
    .unwrap_or_else(|| (String::new(), String::new(), body));
    let body = if let Some(item) = body.strip_prefix('■') {
        format!("• {}", readable_effect(item.trim_start()))
    } else {
        readable_effect(body)
    };
    Ability {
        title: title.replace(['･', '・'], " · "),
        limit: limit.into(),
        cost,
        payment,
        body,
    }
}

#[cfg(test)]
mod display_tests {
    #[test]
    fn sumo_silver_type_separates_timing_limit_and_cost() {
        let rows = super::parse(
            "<Blocker> (Rest this Unit to change the attack target to it.)\n\
             【Activate･Action】【Once per Turn】①：Choose 1 of your damaged (Dianna Counter) Units. It recovers 1 HP.",
        );
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].title, "Blocker");
        assert_eq!(
            rows[0].body,
            "Rest this Unit to change the attack target to it."
        );
        assert_eq!(rows[1].title, "Activate · Action");
        assert_eq!(rows[1].limit, "Once per Turn");
        assert_eq!(rows[1].cost, "1");
        assert_eq!(
            rows[1].body,
            "Choose 1 of your damaged (Dianna Counter) Units. It recovers 1 HP."
        );
    }

    #[test]
    fn clauses_inline_references_and_nonstandard_text_survive() {
        let rows = super::parse(
            "【During Link】【Activate・Main】【Once per Turn】①, rest 1 Unit：Choose one.\r\n\r\n\
             ■Deploy 1 [Gundam] Unit token. It gains <Blocker>.\n(Rest it.)\n【unfinished",
        );
        assert_eq!(rows.len(), 4);
        assert_eq!(rows[0].title, "During Link · Activate · Main");
        assert_eq!(rows[0].limit, "Once per Turn");
        assert_eq!(rows[0].cost, "1");
        assert_eq!(rows[0].payment, "Rest 1 Unit");
        assert_eq!(rows[0].body, "Choose one.");
        assert_eq!(
            rows[1].body,
            "• Deploy 1 [Gundam] Unit token. It gains <Blocker>."
        );
        assert_eq!(rows[2].body, "(Rest it.)");
        assert_eq!(rows[3].body, "【unfinished");
        assert!(super::parse(" - ").is_empty());
    }

    #[test]
    fn adjacent_effect_keywords_keep_punctuation_and_line_breaks() {
        let raw = "【Deploy】【Once per Turn】Choose [Clan].\n<Blocker>(Rest.) 【End】, then draw.";
        assert_eq!(
            super::readable_effect(raw),
            "【Deploy】 【Once per Turn】 Choose [Clan].\n<Blocker> (Rest.) 【End】, then draw."
        );
    }
}
