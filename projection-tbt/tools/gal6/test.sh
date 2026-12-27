#!/bin/sh
# No argument runs the contributor tests without any stock files.
set -eu
cd "$(dirname "$0")/../.."
sh tools/aaturns/test.sh
if [ "$#" = 0 ]; then
    sh tools/aa-support/test.sh
    echo 'Skipped receiver comparison. Pass an absolute path to the 260902 receiver to include it.'
    exit 0
fi
stock=$(realpath "$1")
sh tools/aa-support/test.sh "$stock"
python3 tools/gal6/generate.py "$stock"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
jar=${HMGAPI_SDK:?set HMGAPI_SDK}/lib/hmgapi-engine.jar
javac --release 8 -cp "$jar" -d "$tmp" tools/gal6/CretaRecipeTest.java
java -cp "$tmp:$jar" CretaRecipeTest "$stock" recipes/creta-gal6.recipe
