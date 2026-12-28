#!/bin/bash
# Packages the TopoPrint web extension into an .osf (a zip the OsmAnd
# OSF importer understands: items.json at the root plus the extension
# folder). -D skips directory entries, -q keeps the log quiet.
set -euo pipefail
cd "$(dirname "$0")"
if ! command -v zip >/dev/null; then
	echo "zip is required (apt install zip)" >&2
	exit 1
fi
rm -f topoprint.osf
zip -qrDX topoprint.osf items.json extensions plugins
ls -lh topoprint.osf
