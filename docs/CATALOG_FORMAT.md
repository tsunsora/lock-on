# Lock On catalog format

A catalog is one UTF-8 JSON file holding cards, printings and optional deck rules. Merging decks leaves each device's catalog alone. Mirroring can replace it.

On Windows, open **Settings → Data & updates → Card list → Manage**. On Android, use **Settings → Data → Card list**. Download the gcg-api card list or import a compatible JSON file. Review the proposed catalog before installing it. Existing decks retain unknown card numbers if a card is missing from the new catalog.

> Check that you're allowed to use and share the card text and artwork you put in a catalog. Bandai doesn't publish an official data feed.

## Example

```json
{
  "format": "lock-on-catalog",
  "formatVersion": 1,
  "catalogId": "my-gcg-en",
  "version": 3,
  "name": "My Gundam Card Game catalog (EN)",
  "source": "Where the data came from, and its terms.",
  "cards": [
    {
      "cardNumber": "GD01-001",
      "name": "Example Unit",
      "type": "UNIT",
      "colors": ["BLUE"],
      "level": 3, "cost": 2, "ap": 3, "hp": 3,
      "text": "【Deploy】 Draw 1.",
      "correctedText": null,
      "traits": ["Earth Federation"],
      "zones": ["Space", "Earth"],
      "link": "Pilot with trait (Earth Federation)",
      "setCode": "GD01",
      "rarity": "R"
    }
  ],
  "printings": [
    { "printingId": "GD01-001", "cardNumber": "GD01-001", "setCode": "GD01", "rarity": "R" },
    { "printingId": "GD01-001_p1", "cardNumber": "GD01-001", "setCode": "GD01", "rarity": "R+",
      "label": "Alternate art", "isAlternateArt": true, "artworkUrl": "https://…" }
  ],
  "rulesets": [
    { "id": "standard", "name": "Standard", "region": "EN", "effectiveDate": "2026-10-01",
      "banned": [], "restricted": {}, "bannedCombinations": [] }
  ]
}
```

## Top-level fields

| Field | Required | Meaning |
| --- | --- | --- |
| `format` | yes | Always `lock-on-catalog`. |
| `formatVersion` | yes | `1`. Lock On refuses files from a newer format it doesn't understand. |
| `catalogId` | yes | Stable ID for this catalog. Keep it the same across versions, so a new file counts as an **update** rather than a replacement. |
| `version` | yes | Nonnegative whole number. Increase it with each update. For compatibility with Android, keep it at or below 9223372036854775807. A timestamp such as `202612260001` works. |
| `name` | yes | Shown in the Cards tab. |
| `source` | no | Credit and terms, shown in the Catalog sheet. |
| `cards` | yes | At least one named card. Card numbers must be unique under the list import rules below. |
| `printings` | no | Artwork, rarity and language variants. Each printing should point to a card in `cards`. Android rejects unlinked printings. Windows skips them for compatibility with older lists. A printing's `artworkUrl` (an `https://` image link) is shown in the app. The standard printing is used unless a deck picks another, and images are cached on each device. Card images are best around 630×880 (the card's 63:88 shape). |
| `rulesets` | no | Give each ruleset a unique, nonempty `id`. If present and not empty, these replace the deck rules. Otherwise the current rules are kept. Same fields as [rulesets.json](../assets/rulesets.json). |

Give each printing a unique `printingId`. A standard printing can use its own card number. For alternate artwork use a suffix such as `GD01-001_p1`. When installing or updating a catalog, Lock On ignores ASCII case and treats a final `-P` or `_P` followed by digits as the same suffix. For example, if one card is numbered `ABC-123-P1`, another card cannot use `ABC-123_p1` as a card number or printing ID.

For already installed catalogs, text and QR imports try the supplied punctuation first, then the equivalent suffix. Text and QR exports fall back to the base card number if a custom printing ID would not round-trip. JSON backups retain the original printing ID.

## Card fields

| Field | Values |
| --- | --- |
| `cardNumber` | Gameplay identity, such as `GD01-001`. Copy limits count by this. |
| `name`, `text`, `setCode`, `rarity` | Text. |
| `type` | `UNIT`, `PILOT`, `COMMAND`, `BASE` or `RESOURCE`. |
| `colors` | Any of `BLUE`, `GREEN`, `RED`, `WHITE`, `PURPLE`. Empty for resources. |
| `level`, `cost`, `ap`, `hp` | Whole numbers, or leave them out. |
| `correctedText` | Errata wording, shown instead of `text` when present. |
| `traits`, `zones` | Lists of text. |
| `link` | A pilot's full name or `Pilot with trait (X)`. Separate alternatives with ` / `. Analysis checks each name or trait independently. |

Unknown extra fields are ignored, so newer catalogs can add fields without breaking older apps.

## From a spreadsheet

[scripts/catalog_from_csv.py](../scripts/catalog_from_csv.py) turns a CSV into a catalog. It needs one row per card, with the column names from the card fields table. Separate list values with `|`; for example, `colors` might be `BLUE|WHITE`.

```bash
python scripts/catalog_from_csv.py cards.csv catalog.json --id my-gcg-en --version 3 --name "My catalog"
```

Add `--printings printings.csv` for printing rows, and `--rulesets rulesets.json` to include deck rules.

## Hosting for updates

Any `https://` link that serves the raw file works, such as a file in a GitHub repository or a gist (use the *raw* link), or your own site. To publish an update, upload the new file with a higher `version`, then open **Card list** in Lock On and import the link to review the new version.
