#!/usr/bin/env bash
# Setup script for Noteapp — fetches offline KaTeX + handwritten fonts
# so the app works fully offline and uses a real handwritten typeface.
#
# Run this ONCE from the project root after cloning:
#     bash tools/setup_assets.sh
#
# Re-runnable; will overwrite previous downloads.
# Requires: curl, tar, unzip, git (for google/fonts raw fetch).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ASSETS="$ROOT/app/src/main/assets"
FONTS="$ROOT/app/src/main/res/font"
KATEX_VERSION="0.16.11"

mkdir -p "$ASSETS" "$FONTS"

echo "==> Downloading KaTeX $KATEX_VERSION into app/src/main/assets/katex/"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
curl -fsSL "https://github.com/KaTeX/KaTeX/releases/download/v$KATEX_VERSION/katex.tar.gz" \
    -o "$TMP/katex.tar.gz"
tar -xzf "$TMP/katex.tar.gz" -C "$TMP"
rm -rf "$ASSETS/katex"
mkdir -p "$ASSETS/katex"
cp -r "$TMP/katex/"* "$ASSETS/katex/"
echo "    KaTeX installed at $ASSETS/katex"

echo
echo "==> Downloading handwritten fonts into app/src/main/res/font/"
download_font() {
    local repo_path="$1" out="$2"
    local url="https://github.com/google/fonts/raw/main/$repo_path"
    curl -fsSL "$url" -o "$FONTS/$out"
    echo "    $out  ←  $repo_path"
}

# Caveat — large cursive, great for titles
# File path may use Caveat-Regular.ttf, static/Caveat-Regular.ttf, or variable Caveat[wght].ttf
if curl -fsSLI "https://github.com/google/fonts/raw/main/ofl/caveat/Caveat-Regular.ttf" >/dev/null 2>&1; then
    download_font "ofl/caveat/Caveat-Regular.ttf" "caveat_regular.ttf"
    download_font "ofl/caveat/Caveat-Bold.ttf"    "caveat_bold.ttf"
elif curl -fsSLI "https://github.com/google/fonts/raw/main/ofl/caveat/static/Caveat-Regular.ttf" >/dev/null 2>&1; then
    download_font "ofl/caveat/static/Caveat-Regular.ttf" "caveat_regular.ttf"
    download_font "ofl/caveat/static/Caveat-Bold.ttf"    "caveat_bold.ttf"
else
    download_font "ofl/caveat/Caveat%5Bwght%5D.ttf" "caveat_regular.ttf"
fi

# Kalam — clean handwritten for body text
download_font "ofl/kalam/Kalam-Regular.ttf" "kalam_regular.ttf"
download_font "ofl/kalam/Kalam-Bold.ttf"    "kalam_bold.ttf"

# Patrick Hand — even more casual
download_font "ofl/patrickhand/PatrickHand-Regular.ttf" "patrickhand_regular.ttf"

# Calligraphy scripts (SIL OFL 1.1 — licences in third_party/fonts/)
download_font "ofl/dancingscript/DancingScript%5Bwght%5D.ttf" "dancingscript_regular.ttf"
download_font "ofl/greatvibes/GreatVibes-Regular.ttf"         "greatvibes_regular.ttf"
download_font "ofl/alexbrush/AlexBrush-Regular.ttf"           "alexbrush_regular.ttf"
download_font "ofl/allura/Allura-Regular.ttf"                 "allura_regular.ttf"
download_font "ofl/parisienne/Parisienne-Regular.ttf"         "parisienne_regular.ttf"
download_font "ofl/pinyonscript/PinyonScript-Regular.ttf"     "pinyonscript_regular.ttf"

echo
echo "==> Done."
echo "    1. Open Android Studio → File → Sync Project with Gradle Files."
echo "    2. Pick a font in Settings → Typography (calligraphy fonts are listed first)."
echo "    3. MathRenderer.kt will auto-use the bundled KaTeX assets now."
