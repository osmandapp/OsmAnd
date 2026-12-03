# Example OSF plugin: TopoPrint (web extension)

A complete OsmAnd plugin with no native code. It makes printable topographic sheets (A5–A4–A3,
1:10 000 – 1:100 000) with a UTM grid, a scale bar and a declination diagram, and prints them,
saves them as SVG or shares them.

Everything the user sees and every rule about paper, scale and grid is in this folder. OsmAnd
only provides the generic web extension API (`osmand.*`), see `OsmAnd/src/net/osmand/plus/extensions`.

## Build and install

```sh
cd plugins/example-plugin
zip -qrD topoprint.osf items.json extensions   # -D: no directory entries
```

Open `topoprint.osf` with OsmAnd. A "New plugin added" dialog appears, then a **Print** button on the map.

## What is in the archive

```
items.json                          what OSF import installs (3 items)
extensions/topoprint/manifest.json  extension id, entry page, panel height, permissions
extensions/topoprint/index.html     settings screen and result screen
extensions/topoprint/app.js         frame on the map, render, sheet composition, print/save/share
extensions/topoprint/utm.js         UTM projection and grid convergence (no OsmAnd calls)
extensions/topoprint/style.css      panel look and print rules (one page per sheet)
```

### items.json

| Item | Meaning |
|---|---|
| `PLUGIN` `topoprint` | The plugin shown in the Plugins list; it can be turned on and off. `version` is bumped to update. |
| `FILE` `subtype: "other"`, `file: "extensions/topoprint"` | Copies the whole folder to `<OsmAnd data>/extensions/topoprint/`. One item covers every file under the prefix. |
| `QUICK_ACTIONS` with `buttonState` | A map button "Print" with one action `extension.open` and params `{"extension":"topoprint"}`. |

Every item has `pluginId: "topoprint"`, so it is installed with the plugin and the button is removed when the plugin is turned off.

### manifest.json

| Field | Meaning |
|---|---|
| `id` | Folder name; also the page origin `https://topoprint.ext.osmand.invalid/`, the export folder `exports/topoprint/` and the storage name. |
| `apiVersion` | `osmand.*` version the extension needs; OsmAnd refuses to open an extension made for a newer API. |
| `pluginId` | The extension opens only while this plugin is on. |
| `entry` | Start page. |
| `panelHeight` | Share of the screen taken by the panel; the map stays live above it. |
| `permissions` | API groups the page may call; any other call fails with `permission '…' is not declared`. |

## API used by this example

| Call | Permission | Used for |
|---|---|---|
| `osmand.getMap()`, `osmand.on('map', fn)` | `map.read` | The sheet frame follows the map |
| `osmand.setMap({lat, lon, zoom, rotate})` | `map.control` | "Fit frame", north-up on start |
| `osmand.setOverlay({shapes})` | `map.overlay` | Red sheet frame on the map |
| `osmand.renderMap({north, south, west, east, width, height, density})` | `map.render` | Map image of the exact sheet box |
| `osmand.saveFile(...)`, `osmand.share(...)` | `files` | Save SVG, Share |
| `osmand.print({title})` | `print` | System print / PDF |
| `osmand.declination`, `osmand.storage`, `osmand.toast`, `osmand.setPanel`, `osmand.close` | – | Diagram, remembered settings, UI |

The page cannot reach the network or any file outside its own folder.
