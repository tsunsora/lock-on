//! Presentation shared by the Windows card inspector and Android card details.
use crate::model::Card;

#[derive(serde::Serialize)]
pub struct Ability {
    pub title: String,
    pub limit: String,
    pub cost: String,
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
        {
            text.push(' ');
        }
        text.push(ch);
        previous = Some(ch);
    }
    text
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
    let mut titles = Vec::new();
    while let Some((tag, rest)) = body.strip_prefix('【').and_then(|s| s.split_once('】')) {
        if tag.trim().is_empty() || tag.contains('【') {
            break;
        }
        titles.push(tag.trim());
        body = rest.trim_start();
    }
    let limit = if titles.len() > 1 && titles.last() == Some(&"Once per Turn") {
        titles.pop().unwrap()
    } else {
        ""
    };
    if let Some((keyword, rest)) = body.strip_prefix('<').and_then(|s| s.split_once('>'))
        && !keyword.trim().is_empty()
        && !keyword.contains('<')
    {
        titles.push(keyword.trim());
        body = rest.trim_start();
        if let Some(reminder) = body.strip_prefix('(').and_then(|s| s.strip_suffix(')'))
            && !reminder.contains(['(', ')'])
        {
            body = reminder;
        }
    }
    // Keep combined costs such as "①, rest 1 Unit：" together in the body.
    let mut cost = String::new();
    if !titles.is_empty()
        && let Some(n @ '①'..='⑳') = body.chars().next()
        && let Some(rest) = body[n.len_utf8()..].trim_start().strip_prefix(['：', ':'])
        && !rest.trim().is_empty()
    {
        cost = (n as u32 - '①' as u32 + 1).to_string();
        body = rest.trim_start();
    }
    Ability {
        title: titles.join(" · ").replace(['･', '・'], " · "),
        limit: limit.into(),
        cost,
        body: readable_effect(body),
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
        assert!(rows[0].cost.is_empty());
        assert_eq!(rows[0].body, "①, rest 1 Unit：Choose one.");
        assert_eq!(
            rows[1].body,
            "■Deploy 1 [Gundam] Unit token. It gains <Blocker>."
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
