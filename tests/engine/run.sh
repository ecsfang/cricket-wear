#!/usr/bin/env bash
# Compiles the pure-Kotlin parts (engine + key handling) and runs the tests.
# Needs the Kotlin command line compiler (kotlinc) and a JDK on the PATH.
set -euo pipefail
cd "$(dirname "$0")"
SRC=../../app/src/main/java/com/example/hp01
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
kotlinc -d "$OUT" "$SRC/Hp01Engine.kt" "$SRC/Hp01Model.kt" stubs.kt EngineTest.kt ManualTest.kt
kotlin -cp "$OUT" EngineTestKt
