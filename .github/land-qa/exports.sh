#!/usr/bin/env bash
set -euo pipefail
if ! command -v soffice >/dev/null || ! command -v rsvg-convert >/dev/null || ! command -v xvfb-run >/dev/null || ! command -v pdfinfo >/dev/null || ! /usr/bin/python3 -c 'from PIL import Image' >/dev/null 2>&1; then
  sudo apt-get -qq update
  sudo env DEBIAN_FRONTEND=noninteractive apt-get -qq install --no-install-recommends libreoffice-writer libreoffice-draw xvfb xauth libgtk-3-0 poppler-utils librsvg2-bin python3-pil fonts-dejavu-core
fi
/usr/bin/python3 .github/land-qa/exports.py
