#!/bin/bash
# Draws the home screen at many screen sizes on this computer, without a device or the Android SDK: ./preview.sh [folder]
# Needs JDK 21, Python 3, and FONTS set to a folder with Roboto-Medium.ttf and RobotoCondensed-VariableFont_wght.ttf.
set -e; cd "$(dirname "$0")"
OUT="$(mkdir -p "${1:-build/previews}"; cd "${1:-build/previews}"; pwd)"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
python3 test/preview/shims.py "$T/src"; python3 test/preview/stand-ins.py "$T/src"
# A number for each icon, which the Android tools would otherwise make.
{ echo 'package app.carhome.launcher; public final class R { public static final class drawable {'; n=1
  for f in res/drawable/*.xml; do echo "public static final int $(basename "$f" .xml)=$n;"; n=$((n+1)); done; echo '} }'; } > "$T/src/app/carhome/launcher/R.java"
A=src/app/carhome/launcher
javac -nowarn -XDignore.symbol.file -d "$T/out" $(find "$T/src" -name '*.java') $A/{HomeActivity,Gauge,CarArt,Logic,Palette,Store,Tyres,TyreArt}.java test/preview/Preview.java
fail=0; pids=()
for i in 0 1 2 3; do java -Djava.awt.headless=true -Dfonts="${FONTS:-$HOME/.fonts}" -cp "$T/out" app.carhome.launcher.Preview "$OUT" $i 4 & pids+=($!); done
for p in "${pids[@]}"; do wait $p || fail=1; done
[ $fail = 0 ] && echo "Every word fits" || echo "Something is wrong: see above"; exit $fail
