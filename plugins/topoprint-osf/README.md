# TopoPrint — TopoPrint as a web extension (.osf plugin)

A pure HTML/JS/CSS OsmAnd plugin: print topographic map sheets (UTM
kilometre grid, survey-style scale bars, declination compass, terrain
shading) from the current OsmAnd map. No native code — everything runs in
a WebView panel through the `osmand.*` bridge (the web-extension runtime
that lives in `OsmAnd/src/net/osmand/plus/extensions/`).

The math modules are faithful JS ports of the original native TopoPrint implementation:

| module | ported from |
|---|---|
| `utm.js` | `compose/UtmMath.kt`, `UtmQuadrilateral.kt` (+ openmap Snyder series) |
| `geometry.js` | `PrintParameters.kt`, `compose/TopoPrintGeometry.kt`, render sizing from `render/OffscreenMapRenderer.java` |
| `scalebar.js` | `compose/ScaleBarGenerator.kt` (incl. the shared `fmt`/`text` helpers) |
| `svgcomposer.js` | `compose/SvgMapComposer.kt` |

Magnetic declination comes from the bridge (`osmand.declination`, the
platform WMM), so there is no JS geomagnetic model.

The basemap is rendered by the app through `renderMap` with the
`terrain` option (the v2 backend: core OpenGL offscreen, vertical
exaggeration following the app's terrain settings, displacement
flattened, raycast georef corners in the result).

The request passes `renderDpi` (capped at 600) and the exact printed
frame in metres: the style is laid out for the 300 dpi reference view,
so a finer raster is supersampling — the camera keeps the 300 dpi detail
level — and the render's capture gate only has to cover the frame inside
the 1.02× overscanned box. Rendering at the raw dpi-derived zoom would
climb one integer zoom level per dpi doubling and pile up the z+1 symbol
payload (A3@600dpi never settles).

## Layout

```
items.json                  OSF import manifest: PLUGIN + FILE + QUICK_ACTIONS
extensions/topoprint/       the web extension (folder the FILE item installs)
  manifest.json             id/entry/apiVersion/permissions for the runtime
  index.html / style.css    panel UI (settings + result screens, print CSS)
  app.js                    bridge flow (preview overlay, render, compose, export)
  sheetexport.js            per-sheet PNG export coordinator
  utm.js / geometry.js / scalebar.js / svgcomposer.js   the math
test/                       Node unit tests (`node --test test/`)
build_osf.sh                zip packaging
```

## Build & install

```bash
./build_osf.sh                       # -> topoprint.osf
node --test test/                    # offline unit tests (Node >= 18)
```

Import `topoprint.osf` in OsmAnd (Menu -> Settings -> Import), enable the
TopoPrint plugin, then open the panel from the map button (or a quick
action `extension.open`). New OSF map buttons appear after an app restart
(upstream limitation). Re-importing asks whether to replace the previous
copy — choose Replace, otherwise the stale `extensions/topoprint_1/`
folder keeps being served.

## Notes

- Save, View and Share use a natively rasterized PNG at full configured
  resolution; saved PNG names include the sheet title and a local output
  timestamp (`yyyyMMdd_HHmmss`). Unicode titles such as CJK text are preserved;
  only unsafe filename characters are replaced. The in-panel preview references
  the render through the app's local file server.
- `renderMap` terrain options: `{exaggeration?, shadows? (0-100),
  disabled?}` — omitted fields follow the app's Terrain settings, same
  semantics as the live map.
- The panel opens at 62% of the screen, which hides most of the map: the
  `Preview` / `Settings` button in the header shrinks it to 20% (header,
  one-line configuration summary and Generate) through
  `osmand.setPanel({height})`, so the dashed sheet frame on the map can be
  checked before rendering. Showing the result screen expands it again.
- Known upstream limitations: no night theme for the panel yet, no
  install-time permission prompt, `extensions/<id>/` stays on disk after
  the plugin is disabled.
