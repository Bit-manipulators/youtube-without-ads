#!/usr/bin/env bash
#
# Dynamically update the download badge SVGs with the version from
# buildSrc/src/main/kotlin/ProjectConfig.kt (the single source of truth).
#
# Usage:
#   ./scripts/update-version-badges.sh
#
# This keeps assets/badges/download-apk-button.svg and
# assets/badges/download-android-apk.svg in sync with the project version
# without manual edits every release.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
CONFIG_FILE="$REPO_ROOT/buildSrc/src/main/kotlin/ProjectConfig.kt"

if [[ ! -f "$CONFIG_FILE" ]]; then
  echo "ERROR: version config not found: $CONFIG_FILE" >&2
  exit 1
fi

# Extract NEWPIPE_VERSION_NAME (e.g. "4.16.2")
VERSION=$(grep -oP 'NEWPIPE_VERSION_NAME\s*=\s*"\K[^"]+' "$CONFIG_FILE" | head -n 1)

if [[ -z "$VERSION" ]]; then
  echo "ERROR: could not extract NEWPIPE_VERSION_NAME from $CONFIG_FILE" >&2
  exit 1
fi

BADGE_VERSION="v${VERSION}"
echo "Updating download badges to version: $BADGE_VERSION"

# --- Big red download button badge ---
BUTTON_SVG="$REPO_ROOT/assets/badges/download-apk-button.svg"
if [[ -f "$BUTTON_SVG" ]]; then
  sed -i -E "s/Download AdFreeYT v[0-9]+(\.[0-9]+)*/Download AdFreeYT $BADGE_VERSION/" "$BUTTON_SVG"
  echo "  updated: $BUTTON_SVG"
else
  echo "  WARNING: not found: $BUTTON_SVG" >&2
fi

# --- Android APK badge version chip ---
APK_SVG="$REPO_ROOT/assets/badges/download-android-apk.svg"
if [[ -f "$APK_SVG" ]]; then
  sed -i -E "s/>v[0-9]+(\.[0-9]+)*</>$BADGE_VERSION</" "$APK_SVG"
  echo "  updated: $APK_SVG"
else
  echo "  WARNING: not found: $APK_SVG" >&2
fi

echo "Done."
