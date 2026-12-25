#!/usr/bin/env bash
set -euo pipefail
compiler=${1:-kotlinc}
compiler=$(command -v "$compiler")
compiler=$(realpath "$compiler")
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
python3 scripts/package_source.py --output "$tmp/a.zip"
python3 scripts/package_source.py --output "$tmp/b.zip"
cmp "$tmp/a.zip" "$tmp/b.zip"
python3 -m zipfile -t "$tmp/a.zip"
python3 -m zipfile -e "$tmp/a.zip" "$tmp/source"
(
    cd "$tmp/source"
    "$compiler" Main.kt -include-runtime -d app.jar
    java -jar app.jar --self-test
    bash tests/cli.sh app.jar
    "$compiler" BikeCare.kt BikeCareTests.kt -include-runtime -d bike-tests.jar
    java -jar bike-tests.jar
    java -jar app.jar 1200 examples/componentes.tsv --resumo
)
sha256sum "$tmp/a.zip"
