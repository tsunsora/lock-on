use serde_json::{Value, json};
use std::collections::BTreeMap;
// Match the release sequence in Lock On's ReleaseOrder, leaving promos and tokens last.
pub fn release_rank(number: &str, newest: bool) -> i32 {
    const SETS: [&str; 25] = [
        "ST01", "ST02", "ST03", "ST04", "GD01", "ST05", "GD02", "ST06", "ST07", "ST08", "GD03",
        "ST09", "GD04", "EB01", "ST10", "GD05", "SC01", "ST11", "ST12", "ST13", "ST14", "GD06",
        "GD07", "EB02", "ST15",
    ];
    let set = number.split('-').next().unwrap_or_default();
    if !set.bytes().any(|b| b.is_ascii_digit()) {
        return SETS.len() as i32 + 1;
    }
    let rank = SETS.iter().position(|v| *v == set).unwrap_or(SETS.len()) as i32;
    if newest { -rank } else { rank }
}
pub fn convert(input: &Value, version: u64) -> Result<Value, String> {
    let mut cards = BTreeMap::new();
    let mut printings = vec![];
    for x in input.as_array().ok_or("Expected a card array")? {
        let s = |key: &str| x[key].as_str().unwrap_or("").trim();
        let id = s("card_number");
        let printing = s("product_id");
        let mut kind = s("card_type").to_uppercase().replace(' ', "_");
        if kind == "BASE" && id.starts_with("T-") {
            kind = "BASE_TOKEN".into()
        }
        if !matches!(
            kind.as_str(),
            "UNIT"
                | "BASE"
                | "PILOT"
                | "COMMAND"
                | "RESOURCE"
                | "UNIT_TOKEN"
                | "BASE_TOKEN"
                | "EX_BASE"
                | "EX_RESOURCE"
        ) {
            continue;
        }
        let rarity = s("rarity").replace(' ', "");
        let standard = printing == id;
        if standard || !cards.contains_key(id) {
            let raw_link = s("link");
            let mut link = raw_link.trim_matches(['[', ']']).to_string();
            let trait_link = link.to_lowercase().contains("trait");
            if let Some(refs) = x["link_refs"].as_array().filter(|v| !v.is_empty()) {
                link = refs
                    .iter()
                    .filter_map(Value::as_str)
                    .map(|v| {
                        // The feed can list both (Trait) and [Name] in either
                        // order. link_refs does not necessarily follow that order.
                        if trait_link && !raw_link.contains(&format!("[{v}]")) {
                            format!("Pilot with trait ({v})")
                        } else {
                            v.to_string()
                        }
                    })
                    .collect::<Vec<_>>()
                    .join(" / ");
            }
            let color = s("color").to_uppercase();
            cards.insert(id,json!({"cardNumber":id,"name":s("name"),"type":kind,"level":x["level"],"cost":x["cost"],"ap":x["ap"],"hp":x["hp"],"text":s("effect"),
                "colors":if ["BLUE", "GREEN", "RED", "WHITE", "PURPLE"].contains(&color.as_str()){vec![color]}else{vec![]},
                "traits":x["traits"].as_array().cloned().unwrap_or_default(),
                "zones":s("zone").split_whitespace().filter(|v|*v!="-").collect::<Vec<_>>(),
                "link":(!link.is_empty()&&link!="-").then_some(link),"setCode":s("set_code"),"rarity":rarity}));
        }
        let label = if standard {
            "Standard".to_owned()
        } else if rarity.contains('+') {
            format!("Parallel {rarity}")
        } else {
            let event = s("where_to_get").split(" [").next().unwrap_or_default();
            if event.is_empty() {
                "Reprint".to_owned()
            } else {
                format!("Reprint: {event}")
            }
        };
        printings.push(json!({"printingId":printing,"cardNumber":id,"setCode":s("set_code"),"rarity":rarity,"language":"en","label":label,"isAlternateArt":!standard,"artworkUrl":s("image_url").starts_with("https://").then_some(s("image_url"))}));
    }
    printings.sort_by(|a, b| a["printingId"].as_str().cmp(&b["printingId"].as_str()));
    Ok(
        json!({"format":"lock-on-catalog","formatVersion":1,"catalogId":"gcg-api-en","name":"Gundam Card Game (EN) · gcg-api","version":version,"source":"gcg-api · ODbL 1.0 · Card art and text © Bandai","cards":cards.into_values().collect::<Vec<_>>(),"printings":printings}),
    )
}

#[test]
fn named_and_trait_links_are_classified_independently() {
    let feed = json!([{"card_type":"UNIT","card_number":"A","product_id":"A",
        "name":"Test","link":"(Group) Trait / [Pilot A]","link_refs":["Pilot A","Group"]}]);
    assert_eq!(
        convert(&feed, 1).unwrap()["cards"][0]["link"],
        "Pilot A / Pilot with trait (Group)"
    );
}
