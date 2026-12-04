#!/usr/bin/env bash
# Smoke test for the modern UI overlay.
#
# Runs ModernSmokeTest against modern/dist/Digital.jar in both the light and
# the dark appearance. The JDK is detected the same way build.sh does it, so
# this also works on a clean clone where .runtime/ has not been populated.
set -euo pipefail
IFS=$'\n\t'

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

detect_jdk() {
    if [[ -n "${JDK21:-}" && -x "$JDK21/bin/javac" ]]; then echo "$JDK21"; return; fi
    if [[ -x "$ROOT/.runtime/jdk-21.0.12.1+1/Contents/Home/bin/javac" ]]; then
        echo "$ROOT/.runtime/jdk-21.0.12.1+1/Contents/Home"; return
    fi
    if [[ -x "/usr/libexec/java_home" ]]; then
        local v; v=$("/usr/libexec/java_home" -v 21 2>/dev/null || true)
        [[ -n "$v" && -x "$v/bin/javac" ]] && { echo "$v"; return; }
    fi
    if command -v javac >/dev/null && javac -version 2>&1 | grep -q '"21'; then
        command -v javac | xargs dirname | xargs dirname; return
    fi
    return 1
}

JDK="$(detect_jdk)" || { echo "JDK 21 not found (run: ./build.sh deps)" >&2; exit 1; }
mkdir -p .build/tests
"$JDK/bin/javac" -encoding UTF-8 -cp 'modern/dist/Digital.jar' -d .build/tests modern/tests/ModernSmokeTest.java
for appearance in NSAppearanceNameLightAqua NSAppearanceNameDarkAqua; do
  "$JDK/bin/java" -Djava.awt.headless=true -Ddigital.reduceMotion=true \
    -Dapple.awt.application.appearance="$appearance" \
    -cp '.build/tests:modern/dist/Digital.jar' ModernSmokeTest
done
