# Release notes ("What's new")

One string per minor version carries the release notes for both the app and Google Play.

## Where they live

| Place | Key | Used by |
|---|---|---|
| `OsmAnd/res/values/strings.xml` (English source) and `values-*/strings.xml` (Weblate translations) | `release_<major>_<minor>`, e.g. `release_5_5` | the in-app "What's new" sheet and the Google Play upload |
| iOS `Resources/Localizations/*.lproj/Localizable.strings` | `ios_release_<major>_<minor>` | iOS "What's new"; separate text, same format is welcome |

Patch releases (5.5.1, 5.5.2, …) share the key of their minor version. Write the English text only;
translations come from Weblate.

## Format

```xml
<string name="release_5_5">
    • 🗺️ Free version: all maps of one region (a country or a state)\n\n
    • 🚗 Android Auto is now free; recent destinations, Google Assistant and Gemini\n\n
    • 🔍 Search around a place, better ranking, synonyms, typo tolerance\n\n
</string>
```

- One feature per bullet, each starting with `•` and ending with `\n\n`.
- After the bullet: one emoji, the icon of the item. Optional, but put one on every bullet or none.
- Then `Title: description`. The title is short (at most 40 characters) and names the feature.
  Without a colon the line is split at its first `;`, then at its first `,` — prefer the colon.
- Keep the whole text under 490 characters without emoji: that is what Google Play takes, the rest is cut.
- Keep 5–8 bullets; the sheet should fit on a phone screen without much scrolling.

## How the app shows them

`net.osmand.plus.dialogs.WhatsNewDialogFragment` (a Material 3 bottom sheet), once after an update:

- Each bullet becomes a list item: the emoji on the left, the title, the description under it
  (first letter capitalised). Fullwidth `：`, `；`, `、` and Arabic `؛`, `،` are separators too.
- A translation without emoji takes them from the English bullet with the same number, if both
  have the same number of bullets.
- It is shown only when the version changed and the text differs from the last one shown
  (`LAST_SHOWN_RELEASE_NOTES` keeps its hash), so 5.5.1 → 5.5.2 with the same notes shows nothing.
  No string for the version — no sheet.
- "Read more" opens `docs_latest_version`.

To see it on a master build whose version has no notes yet, build with `APK_VERSION=5.5.2`. To show it
again: force-stop, set `VERSION_INSTALLED` to an older value in `shared_prefs/activities.MapActivity.xml`,
delete `last_shown_release_notes` from `shared_prefs/net.osmand.settings.xml`, start the app.

## Google Play

`tools/java-tools/OsmAndServerUtilities/.../ApkPublisher.gatherReleaseNotes` reads the same string from
`values*/strings.xml` for the locales in its `LOCALES` table, turns a leading `-` into `•`, removes
the emoji after `•`, and cuts the text at 490 characters.
