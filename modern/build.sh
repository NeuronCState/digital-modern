#!/usr/bin/env bash
# Digital Modern build script
# ----------------------------------------------------------------------------
#  A self-contained build driver for the modern/ overlay. Targets Java 21,
#  matches the rest of the upgrade stack (XStream 1.4.21, SLF4J 2.0.16,
#  FlatLaf 3.7, modern Maven plugin stack), and optionally produces a
#  standalone GraalVM native image (~54 MB, no JVM needed at runtime).
#
#  Targets:
#    ./build.sh info        show detected toolchain
#    ./build.sh deps        download missing JDK / GraalVM to .runtime/
#    ./build.sh clean       remove .build, modern/dist, target/
#    ./build.sh jar         produce modern/dist/Digital.jar
#    ./build.sh vibrancy    build libDigitalVibrancy.dylib (macOS sidebar effect)
#    ./build.sh iconset     rebuild macOS Digital.iconset from icon.svg
#    ./build.sh jlink       produce modern/dist/Digital (custom runtime image)
#    ./build.sh portable    produce modern/dist/Digital-modern.zip (cross-platform fat-jar + lib + examples)
#    ./build.sh app         produce modern/dist/Digital.app (macOS app bundle)
#    ./build.sh dmg         produce modern/dist/Digital.dmg (macOS installer)
#    ./build.sh native      produce modern/dist/digital (GraalVM native image)
#    ./build.sh all         jar + vibrancy + app + native
#
#  Environment overrides:
#    JDK21    - path to a JDK 21 installation
#    GRAALVM  - path to a GraalVM 21 installation
#    MAVEN    - path to a Maven 3.9+ executable
#    OFFLINE  - skip network downloads (deps will fail if missing)
# ----------------------------------------------------------------------------
set -euo pipefail
IFS=$'\n\t'

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# ---- logging helpers ---------------------------------------------------------
c_red='\033[0;31m'; c_grn='\033[0;32m'; c_yel='\033[0;33m'; c_dim='\033[2m'; c_off='\033[0m'
log()   { printf "  ${c_dim}·${c_off} %s\n" "$*"; }
ok()    { printf "${c_grn}✓${c_off} %s\n" "$*"; }
warn()  { printf "${c_yel}!${c_off} %s\n" "$*" >&2; }
fail()  { printf "${c_red}✗${c_off} %s\n" "$*" >&2; exit 1; }
hdr()   { printf "\n${c_yel}== %s ==${c_off}\n" "$*"; }

# ---- toolchain detection -----------------------------------------------------
detect_jdk() {
    if [[ -n "${JDK21:-}" && -x "$JDK21/bin/javac" ]]; then echo "$JDK21"; return; fi
    if [[ -x "$ROOT/.runtime/jdk-21.0.12.1+1/Contents/Home/bin/javac" ]]; then
        echo "$ROOT/.runtime/jdk-21.0.12.1+1/Contents/Home"; return
    fi
    if [[ -x "/usr/libexec/java_home" ]]; then
        local v; v=$(/usr/libexec/java_home -v 21 2>/dev/null || true)
        [[ -n "$v" && -x "$v/bin/javac" ]] && { echo "$v"; return; }
    fi
    if command -v javac >/dev/null && javac -version 2>&1 | grep -q '"21'; then
        command -v javac | xargs dirname | xargs dirname; return
    fi
    return 1
}

detect_graalvm() {
    if [[ -n "${GRAALVM:-}" && -x "$GRAALVM/bin/native-image" ]]; then echo "$GRAALVM"; return; fi
    if [[ -x "$ROOT/.runtime/graalvm-community-openjdk-21.0.2+13.1/Contents/Home/bin/native-image" ]]; then
        echo "$ROOT/.runtime/graalvm-community-openjdk-21.0.2+13.1/Contents/Home"; return
    fi
    return 1
}

detect_maven() {
    if [[ -n "${MAVEN:-}" && -x "$MAVEN" ]]; then echo "$MAVEN"; return; fi
    local m
    for m in mvn /opt/homebrew/bin/mvn /usr/local/bin/mvn /tmp/apache-maven-3.9.16/bin/mvn; do
        command -v "$m" >/dev/null && { command -v "$m"; return; }
    done
    return 1
}

# ---- subcommands -------------------------------------------------------------
cmd_info() {
    hdr "toolchain"
    if JDK=$(detect_jdk); then
        log "JDK 21   : $JDK"; "$JDK/bin/java" -version 2>&1 | sed 's/^/           /'
    else
        warn "JDK 21 not found. Run: ./build.sh deps"
    fi
    if GRAAL=$(detect_graalvm); then
        log "GraalVM  : $GRAAL"; "$GRAAL/bin/native-image" --version 2>&1 | sed 's/^/           /' | head -2
    else
        log "GraalVM  : not installed (native target will be skipped)"
    fi
    if MVN=$(detect_maven); then
        log "Maven    : $MVN"; "$MVN" -v 2>&1 | grep -E "Java version:" | sed 's/^/           /'
    else
        warn "Maven not found. Run: ./build.sh deps"
    fi
    if [[ "$(uname -s)" == "Darwin" ]]; then
        log "clang    : $(command -v clang)"
        log "SDK      : $(xcrun --show-sdk-path 2>/dev/null)"
    else
        log "clang    : n/a (vibrancy dylib is macOS-only)"
    fi
    if [[ -f modern/dist/native/libDigitalVibrancy.dylib ]]; then
        log "vibrancy : modern/dist/native/libDigitalVibrancy.dylib ($(du -h modern/dist/native/libDigitalVibrancy.dylib | cut -f1))"
    else
        log "vibrancy : not built (run: ./build.sh vibrancy)"
    fi
    log "Workspace: $ROOT"
    log "OS       : $(uname -srm)"
}

cmd_deps() {
    hdr "dependencies"
    if detect_jdk >/dev/null; then ok "JDK 21 already present"
    else
        log "downloading Temurin JDK 21.0.12.1+1 (~190 MB)..."
        [[ -n "${OFFLINE:-}" ]] && fail "OFFLINE set but JDK missing"
        mkdir -p .runtime
        curl -sL -o .runtime/jdk.tar.gz \
            "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.12%2B1/OpenJDK21U-jdk_aarch64_mac_hotspot_21.0.12_1.tar.gz"
        tar -xzf .runtime/jdk.tar.gz -C .runtime/
        rm .runtime/jdk.tar.gz
        ok "JDK 21 installed to .runtime/"
    fi
    if detect_graalvm >/dev/null; then ok "GraalVM already present"
    elif [[ "${WITH_GRAALVM:-0}" == "1" ]]; then
        log "downloading GraalVM CE 21.0.2 (~295 MB)..."
        [[ -n "${OFFLINE:-}" ]] && fail "OFFLINE set but GraalVM missing"
        curl -sL -o .runtime/graalvm.tar.gz \
            "https://github.com/graalvm/graalvm-ce-builds/releases/download/jdk-21.0.2/graalvm-community-jdk-21.0.2_macos-aarch64_bin.tar.gz"
        tar -xzf .runtime/graalvm.tar.gz -C .runtime/
        rm .runtime/graalvm.tar.gz
        ok "GraalVM installed to .runtime/"
    else
        log "skip GraalVM download (set WITH_GRAALVM=1 to install)"
    fi
    if detect_maven >/dev/null; then ok "Maven already present"
    else
        log "downloading Maven 3.9.16 (~9 MB)..."
        [[ -n "${OFFLINE:-}" ]] && fail "OFFLINE set but Maven missing"
        mkdir -p /tmp
        curl -sL -o /tmp/maven.tar.gz \
            "https://dlcdn.apache.org/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.tar.gz"
        tar -xzf /tmp/maven.tar.gz -C /tmp/
        rm /tmp/maven.tar.gz
        ok "Maven installed to /tmp/apache-maven-3.9.16/"
    fi
    # The runtime dependency jars the modern UI needs (FlatLaf, JNA and the
    # libraries Digital itself uses). They are resolved from the local Maven
    # cache at build time; download them into modern/lib/ when the cache is
    # empty, so a clean clone can build with just a JDK.
    log "checking runtime dependency jars in modern/lib/..."
    mkdir -p modern/lib
    local dep
    for dep in \
        "com/formdev/flatlaf/3.7/flatlaf-3.7.jar" \
        "net/java/dev/jna/jna/5.14.0/jna-5.14.0.jar" \
        "com/thoughtworks/xstream/xstream/1.4.21/xstream-1.4.21.jar" \
        "io/github/x-stream/mxparser/1.2.2/mxparser-1.2.2.jar" \
        "xmlpull/xmlpull/1.1.3.1/xmlpull-1.1.3.1.jar" \
        "org/slf4j/slf4j-api/2.0.16/slf4j-api-2.0.16.jar" \
        "org/slf4j/slf4j-simple/2.0.16/slf4j-simple-2.0.16.jar" \
        "org/json/json/20220924/json-20220924.jar"; do
        local name; name=$(basename "$dep")
        if [[ -f "modern/lib/$name" || -f "$HOME/.m2/repository/$dep" ]]; then
            log "$name present"
            continue
        fi
        [[ -n "${OFFLINE:-}" ]] && fail "OFFLINE set but $name is missing"
        log "downloading $name..."
        # The Aliyun mirror is tried first: it is reachable from mainland
        # China, where repo1.maven.org often is not.
        local url="https://maven.aliyun.com/repository/public/$dep"
        if ! curl -fsSL --max-time 120 -o "modern/lib/$name" "$url"; then
            url="https://repo1.maven.org/maven2/$dep"
            curl -fsSL --max-time 120 -o "modern/lib/$name" "$url" \
                || { rm -f "modern/lib/$name"; fail "could not download $name"; }
        fi
        ok "$name installed to modern/lib/"
    done
}


cmd_clean() {
    hdr "clean"
    rm -rf .build modern/dist modern/lib target
    ok "removed .build, modern/dist, modern/lib, target"
}

cmd_jar() {
    hdr "jar"
    local JDK; JDK=$(detect_jdk) || fail "JDK 21 not found (run: ./build.sh deps)"
    mkdir -p .build/classes modern/dist
    # Resolve the compile-time dependencies. The local Maven cache is checked
    # first, then the jars downloaded into modern/lib by './build.sh deps'.
    # None of this needs a Maven build, so a clean clone with just a JDK and
    # these dependency jars can already produce a working Digital.jar.
    local deps=() spec name rel path candidate
    for spec in \
        "flatlaf-3.7.jar com/formdev/flatlaf/3.7" \
        "xstream-1.4.21.jar com/thoughtworks/xstream/xstream/1.4.21" \
        "mxparser-1.2.2.jar io/github/x-stream/mxparser/1.2.2" \
        "xmlpull-1.1.3.1.jar xmlpull/xmlpull/1.1.3.1" \
        "slf4j-api-2.0.16.jar org/slf4j/slf4j-api/2.0.16" \
        "slf4j-simple-2.0.16.jar org/slf4j/slf4j-simple/2.0.16" \
        "json-20220924.jar org/json/json/20220924" \
        "jna-5.14.0.jar net/java/dev/jna/jna/5.14.0"; do
        name="${spec%% *}"; rel="${spec#* }"
        path=""
        for candidate in \
            "$HOME/.m2/repository/$rel/$name" \
            "modern/lib/$name" \
            ".build/staging/$name" \
            "modern/dist/Digital.app/Contents/app/$name"; do
            if [[ -f "$candidate" ]]; then path="$candidate"; break; fi
        done
        [[ -n "$path" ]] || fail "missing dependency $name — run './build.sh deps' or 'mvn package' once"
        deps+=("$path")
    done
    printf '%s\n' "${deps[@]}" > .build/deps.txt
    log "compiling all Java sources (target release 21)..."
    rm -rf .build/classes && mkdir -p .build/classes
    find src/main/java -name '*.java' ! -name '._*' > .build/sources.txt
    local cp; cp=$(IFS=:; echo "${deps[*]}")
    "$JDK/bin/javac" --release 21 -encoding UTF-8 \
        -cp "$cp" \
        -d .build/classes \
        @.build/sources.txt
    find .build/classes -name '._*' -delete 2>/dev/null || true
    log "building self-contained Digital.jar (classes + resources + dependencies)..."
    export DIGITAL_DEPS="$cp"
    python3 - <<'PYFATJAR'
import os, zipfile, pathlib, datetime

deps = [p for p in os.environ.get("DIGITAL_DEPS", "").split(":") if p]
out = pathlib.Path("modern/dist/Digital.jar")
classes = pathlib.Path(".build/classes")
resources = pathlib.Path("src/main/resources")
seen = set()
services = {}

def skip(name):
    upper = name.upper()
    if name.startswith("._") or "/._" in name:
        return True
    if upper == "META-INF/MANIFEST.MF":
        return True
    if upper.startswith("META-INF/") and upper.endswith((".SF", ".DSA", ".RSA")):
        return True
    if name == "module-info.class" or name.endswith("/module-info.class"):
        return True
    return False

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zout:
    for base in (classes, resources):
        if not base.is_dir():
            continue
        for p in sorted(base.rglob("*")):
            if not p.is_file():
                continue
            name = p.relative_to(base).as_posix()
            if skip(name) or name in seen:
                continue
            seen.add(name)
            zout.writestr(name, p.read_bytes())
    for jar in deps:
        with zipfile.ZipFile(jar) as zin:
            for info in zin.infolist():
                name = info.filename
                if info.is_dir() or skip(name):
                    continue
                if name.startswith("META-INF/services/"):
                    services.setdefault(name, []).append(zin.read(name))
                    continue
                if name in seen:
                    continue
                seen.add(name)
                zout.writestr(name, zin.read(name))
    for name, chunks in services.items():
        merged = b"\n".join(c.strip() for c in chunks if c.strip()) + b"\n"
        zout.writestr(name, merged)
    ts = datetime.datetime.now().strftime("%Y-%m-%d")
    zout.writestr("META-INF/MANIFEST.MF", (
        b"Manifest-Version: 1.0\n"
        b"Main-Class: de.neemann.digital.gui.Main\n"
        b"Build-SCM-Revision: v1.0.0\n"
        b"Build-Time: " + ts.encode() + b"\n"
        b"SplashScreen-Image: icons/splash.png\n\n"))
print(f"Digital.jar: {out.stat().st_size / 1024 / 1024:.1f} MB, {len(seen)} entries")
PYFATJAR
    ok "modern/dist/Digital.jar ($(du -h modern/dist/Digital.jar | cut -f1))"
}
cmd_vibrancy() {
    hdr "vibrancy"
    local SRC="$ROOT/modern/native/vibrancy/build.sh"
    [[ -f "$SRC" ]] || fail "missing $SRC"
    if [[ "$(uname -s)" == "Darwin" ]]; then
        "$SRC"
    else
        log "skipping (non-macOS host); placeholder kept in modern/dist/native/"
        mkdir -p modern/dist/native
    fi
}

cmd_iconset() {
    hdr "iconset"
    [[ -f icon.svg ]] || fail "icon.svg not found in $ROOT"
    rm -rf modern/assets/Digital.iconset
    mkdir -p modern/assets/Digital.iconset
    log "rendering icon.svg at standard macOS icon sizes..."
    for size in 16 32 64 128 256 512; do
        /usr/bin/qlmanage -t -s "$size" -o modern/assets/Digital.iconset icon.svg >/dev/null 2>&1
        if [[ -f modern/assets/Digital.iconset/icon.svg.png ]]; then
            mv modern/assets/Digital.iconset/icon.svg.png "modern/assets/Digital.iconset/icon_${size}x${size}.png"
        fi
    done
    # @2x retina variants
    for size in 32 64 128 256 512; do
        if [[ -f "modern/assets/Digital.iconset/icon_${size}x${size}.png" ]]; then
            cp "modern/assets/Digital.iconset/icon_${size}x${size}.png" \
               "modern/assets/Digital.iconset/icon_${size}x${size}@2x.png"
        fi
    done
    ok "rebuilt modern/assets/Digital.iconset/"
}

cmd_jlink() {
    hdr "jlink"
    local JDK; JDK=$(detect_jdk) || fail "JDK 21 not found"
    cmd_vibrancy
    cmd_jar
    local deps_cp; deps_cp=$(tr '\n' ':' < .build/deps.txt)
    log "computing module set with jdeps..."
    local mods
    # --multi-release is required: flatlaf-3.7.jar is a multi-release jar
    # and jdeps refuses to scan it otherwise.
    mods=$("$JDK/bin/jdeps" --print-module-deps --multi-release 21 \
        --module-path "$JDK/jmods" \
        --class-path "$deps_cp" \
        --ignore-missing-deps \
        .build/classes 2>/dev/null | tr -d '\n' || true)
    [[ -z "$mods" ]] && mods="java.base,java.desktop,java.logging,java.xml,java.datatransfer,java.prefs,java.net.http,jdk.crypto.ec"
    log "modules: $mods"
    log "running jlink..."
    # jlink refuses to write into an existing directory, so drop the previous
    # runtime image first.
    rm -rf modern/dist/runtime
    "$JDK/bin/jlink" \
        --module-path "$JDK/jmods" \
        --add-modules "$mods" \
        --strip-debug --no-man-pages --compress=zip-9 \
        --output modern/dist/runtime
    ok "modern/dist/runtime created (custom JRE, ~50 MB)"

    log "repackaging app + dependencies into modern/dist/Digital-app/..."
    mkdir -p modern/dist/Digital-app/lib
    cp -r modern/dist/runtime/* modern/dist/Digital-app/
    cp modern/dist/Digital.jar modern/dist/Digital-app/lib/
    # Copy the native vibrancy dylib if it was built (macOS host only).
    if [[ -f modern/dist/native/libDigitalVibrancy.dylib ]]; then
        mkdir -p modern/dist/Digital-app/native
        cp modern/dist/native/libDigitalVibrancy.dylib modern/dist/Digital-app/native/
        log "bundled libDigitalVibrancy.dylib into Digital-app/native/"
    fi
    # Create launcher script
    cat > modern/dist/Digital-app/Digital <<'LAUNCHER'
#!/bin/sh
DIR="$(cd "$(dirname "$0")" && pwd)"
# Make the JVM find libDigitalVibrancy.dylib (macOS sidebar vibrancy).
export DYLD_LIBRARY_PATH="$DIR/native:${DYLD_LIBRARY_PATH:-}"
exec "$DIR/bin/java" -cp "$DIR/lib/*" de.neemann.digital.gui.Main "$@"
LAUNCHER
    chmod +x modern/dist/Digital-app/Digital
    ok "modern/dist/Digital-app ready (launcher + runtime + jars + native)"
}
_stage_jar_for_jpackage() {
    # Builds the staging dir jpackage needs: Digital.jar (with ModernUI overlay
    # classes and modern resources) PLUS all of its maven-resolved runtime
    # dependencies side by side. jpackage will fold the side-by-side jars into
    # the classpath automatically.
    # Always rebuild the overlay before packaging. Reusing an older jar here
    # makes a successful .app silently contain stale UI classes.
    cmd_jar
    # The dependency jars were resolved by cmd_jar into .build/deps.txt;
    # copy those next to Digital.jar so jpackage wires them onto the classpath.
    [[ -f .build/deps.txt ]] || fail ".build/deps.txt missing; run './modern/build.sh jar' first"
    # The MCP server launches the GUI through modern/dist/runtime/bin/java,
    # so the managed runtime has to exist before the app is packaged.
    [[ -x modern/dist/runtime/bin/java ]] || cmd_jlink
    local JDK; JDK=$(detect_jdk) || fail "JDK 21 not found"
    rm -rf .build/staging
    mkdir -p .build/staging
    log "staging the verified modern overlay jar..."
    local SHADED=.build/staging/Digital.jar
    # cmd_jar compiles the modern overlay classes (including the latest
    # sidebar/vibrancy changes) into modern/dist/Digital.jar. Rebuilding from
    # target/classes here silently discarded those classes and made a
    # successful DMG contain the old UI.
    cp modern/dist/Digital.jar "$SHADED"
    # Digital.jar is already self-contained (classes + resources + all
    # runtime dependencies), so it is the only jar the staging dir needs.
    # Shipping the dependency jars next to it would duplicate every class.
    log "staging the self-contained Digital.jar..."

    # Bundle the standard 74xx / DIL Chips / RAMs component library alongside
    # Digital.jar so ElementLibrary.getLibPath() discovers Contents/app/lib.
    local LIB_SRC=""
    if [[ -d lib ]]; then
        LIB_SRC="lib"
    elif [[ -d src/main/dig/lib ]]; then
        LIB_SRC="src/main/dig/lib"
    fi
    if [[ -n "$LIB_SRC" ]]; then
        log "bundling circuit component library from $LIB_SRC..."
        COPYFILE_DISABLE=1 cp -R "$LIB_SRC" .build/staging/lib
        find .build/staging/lib -name '._*' -delete 2>/dev/null || true
    fi
    if [[ -d examples ]]; then
        log "bundling example circuits..."
        COPYFILE_DISABLE=1 cp -R examples .build/staging/examples
        find .build/staging/examples -name '._*' -delete 2>/dev/null || true
    fi
    # Copy icon and licenses
    mkdir -p .build/staging/icons
    cp modern/assets/Digital.icns .build/staging/icons/ 2>/dev/null || true
    for f in LICENSE-Digital.txt LICENSE-FlatLaf.txt LICENSE-Lucide.txt; do
        cp "modern/dist/$f" .build/staging/ 2>/dev/null || true
    done
    # macOS writes AppleDouble sidecar files (._*) next to copied files on
    # exFAT volumes. jpackage aborts with FileAlreadyExistsException when it
    # finds one next to an input file, so strip them after every copy is done.
    find .build/staging -name '._*' -delete 2>/dev/null || true
    find .build/staging -name '.DS_Store' -delete 2>/dev/null || true
}

# Bundle libDigitalVibrancy.dylib into a jpackage-produced .app and wire
# the JVM's library path / dyld search so the dylib loads at launch.
# Idempotent and a no-op when the dylib is missing (non-macOS hosts).
_bundle_native_into_app() {
    local app="$1"
    local dylib="modern/dist/native/libDigitalVibrancy.dylib"
    [[ -f "$dylib" ]] || { log "no native dylib, skipping bundling"; return 0; }
    [[ -d "$app" ]] || fail "_bundle_native_into_app: $app not found"

    log "installing libDigitalVibrancy.dylib into $(basename "$app")/Contents/MacOS/..."
    local original_app="$app"
    local repair_app="${app%.app}-repair.app"
    rm -rf "$repair_app"
    # jpackage can mark its freshly-created bundle with macOS managed
    # attributes that reject an in-place copy. Repair a clean duplicate when
    # that happens, then swap it back after signing.
    if ! cp "$dylib" "$app/Contents/MacOS/libDigitalVibrancy.dylib" 2>/dev/null; then
        log "copying app-image to a clean bundle before native injection..."
        cp -R "$app" "$repair_app"
        app="$repair_app"
        cp "$dylib" "$app/Contents/MacOS/libDigitalVibrancy.dylib"
    fi
    # Sign the dylib before signing the containing app. The app bundle is
    # sealed below, after all injected files and plist changes are complete.
    if command -v codesign >/dev/null; then
        codesign --force --sign - "$app/Contents/MacOS/libDigitalVibrancy.dylib" \
            >/dev/null 2>&1 || true
    fi

    # Patch Info.plist to add DYLD_LIBRARY_PATH so dyld finds the dylib
    # during java -cp launch. Uses plutil so we don't need Python here.
    # plutil requires the parent dict to exist before inserting a child
    # key, so we create LSEnvironment first when it's missing.
    local plist="$app/Contents/Info.plist"
    if command -v plutil >/dev/null && [[ -f "$plist" ]]; then
        if ! plutil -extract LSEnvironment.DYLD_LIBRARY_PATH raw "$plist" >/dev/null 2>&1; then
            plutil -insert LSEnvironment -dictionary "$plist" 2>/dev/null || true
            plutil -insert LSEnvironment.DYLD_LIBRARY_PATH \
                -string '@executable_path/' "$plist" 2>/dev/null || true
        fi
    fi

    # macOS creates AppleDouble sidecar files (._*) on exFAT volumes when a
    # file is written next to its siblings. codesign refuses to seal a bundle
    # that contains them ("In subcomponent: .../._Info.plist"), so strip them
    # right before signing - after the dylib copy and the plist patch.
    find "$app" -name '._*' -delete 2>/dev/null || true

    # jpackage signs the app before this function runs. Copying the native
    # library and changing Info.plist afterwards invalidates that signature,
    # which makes Finder report the misleading "no permission ... (null)".
    # Re-sign the complete bundle only after every modification is finished.
    if command -v codesign >/dev/null; then
        codesign --force --deep --sign - "$app" >/dev/null 2>&1 \
            || fail "could not ad-hoc sign $app after bundling native code"
        codesign --verify --deep --strict "$app" >/dev/null 2>&1 \
            || fail "invalid code signature in $app"
    fi
    if [[ "$app" != "$original_app" ]]; then
        local invalid_app="${original_app%.app}-invalid-latest.app"
        rm -rf "$invalid_app"
        mv "$original_app" "$invalid_app"
        cp -R "$app" "$original_app"
        rm -rf "$app"
    fi
    ok "native vibrancy bundled"
}

cmd_app() {
    hdr "app"
    local JDK; JDK=$(detect_jdk) || fail "JDK 21 not found"
    cmd_vibrancy
    _stage_jar_for_jpackage
    [[ -f modern/assets/Digital.icns ]] || {
        warn "Digital.icns missing; running iconset + iconutil..."
        cmd_iconset
        iconutil -c icns modern/assets/Digital.iconset -o modern/assets/Digital.icns
    }
    # jpackage copies the whole JRE into the bundle. On an exFAT volume macOS
    # creates AppleDouble sidecar files (._*) next to every copied file, and
    # jpackage's own codesign step then fails on them. Build the bundle on a
    # local APFS volume first and move the finished app afterwards.
    local build_dest; build_dest=$(mktemp -d "${TMPDIR:-/tmp}/digital-jpackage.XXXXXX")
    log "jpackage --type app-image (into $build_dest)..."
    set +e
    "$JDK/bin/jpackage" \
        --type app-image \
        --name "Digital" \
        --input .build/staging \
        --main-jar Digital.jar \
        --main-class de.neemann.digital.gui.Main \
        --icon modern/assets/Digital.icns \
        --app-version "1.0.0" \
        --vendor "Digital" \
        --description "Digital — a digital logic designer and circuit simulator" \
        --copyright "© 2026 Digital contributors" \
        --java-options "-Dfile.encoding=UTF-8" \
        --java-options "-Djna.library.path=@executable_path/" \
        --java-options "--add-opens=java.desktop/java.awt=ALL-UNNAMED" \
        --java-options "--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED" \
        --java-options "--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED" \
        --java-options "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED" \
        --dest "$build_dest"
    local jpackage_status=$?
    set -e
    # Some macOS/JDK combinations return non-zero while trying to adjust the
    # signature of the bundled runtime, even though the app-image is complete.
    # Keep going only when the expected bundle exists; the final signing below
    # is authoritative after the native library is injected.
    if [[ "$jpackage_status" -ne 0 && ! -d "$build_dest/Digital.app" ]]; then
        rm -rf "$build_dest"
        fail "jpackage failed and did not produce Digital.app"
    elif [[ "$jpackage_status" -ne 0 ]]; then
        warn "jpackage returned $jpackage_status; continuing with final bundle signing"
    fi
    # Move the bundle onto the target volume without letting macOS generate
    # AppleDouble sidecars on the way.
    rm -rf modern/dist/Digital.app
    COPYFILE_DISABLE=1 cp -R "$build_dest/Digital.app" modern/dist/Digital.app
    rm -rf "$build_dest"
    find modern/dist/Digital.app -name '._*' -delete 2>/dev/null || true
    _bundle_native_into_app modern/dist/Digital.app
    if [[ -d modern/dist/Digital.app ]]; then
        local size; size=$(du -sh modern/dist/Digital.app | cut -f1)
        ok "modern/dist/Digital.app ($size) — double-click to launch"
    else
        fail "jpackage did not produce modern/dist/Digital.app"
    fi
}
cmd_dmg() {
    hdr "dmg"
    local JDK; JDK=$(detect_jdk) || fail "JDK 21 not found"
    # jpackage --type dmg does not expose the generated .app on this macOS
    # toolchain, so the native vibrancy dylib cannot be injected afterward.
    # Build a real app-image first, bundle the dylib, then create the DMG from
    # that verified app-image.
    # cmd_app leaves the verified app-image in modern/dist/Digital.app.
    # Keep it while hdiutil reads it, then leave the app-image available for
    # package inspection alongside the DMG.
    cmd_app
    rm -f modern/dist/Digital-*.dmg
    log "hdiutil create --format UDZO..."
    hdiutil create \
        -volname "Digital" \
        -srcfolder modern/dist/Digital.app \
        -ov \
        -format UDZO \
        modern/dist/Digital-1.0.0.dmg >/dev/null
    if [[ -f modern/dist/Digital-1.0.0.dmg ]]; then
        local size; size=$(du -sh modern/dist/Digital-1.0.0.dmg | cut -f1)
        ok "modern/dist/Digital-1.0.0.dmg ($size) — drag to /Applications"
    else
        warn "jpackage dmg produced, check modern/dist/"
        ls modern/dist/*.dmg 2>/dev/null
    fi
}

cmd_native() {
    hdr "native"
    local JDK GRAAL
    JDK=$(detect_jdk)    || fail "JDK 21 not found"
    GRAAL=$(detect_graalvm) || fail "GraalVM not found (set GRAALVM=... or run WITH_GRAALVM=1 ./build.sh deps)"
    cmd_jar
    log "native-image (this takes ~1 min, produces ~54 MB binary)..."
    JAVA_HOME="$GRAAL" "$GRAAL/bin/native-image" \
        -cp "modern/dist/Digital.jar" \
        --no-fallback \
        -H:+ReportExceptionStackTraces \
        --initialize-at-build-time=org.slf4j.simple.SimpleLogger \
        -o modern/dist/digital \
        de.neemann.digital.gui.Main
    ok "modern/dist/digital ($(du -h modern/dist/digital | cut -f1) standalone binary)"
}
cmd_portable() {
    hdr "portable"
    cmd_jar
    rm -rf .build/portable modern/dist/Digital-modern.zip
    mkdir -p .build/portable/Digital

    # Digital.jar is already self-contained: the compiled classes, the
    # resources and every runtime dependency are merged into it.
    log "collecting the self-contained Digital.jar..."
    cp modern/dist/Digital.jar .build/portable/Digital/Digital.jar

    local LIB_SRC=""
    if [[ -d lib ]]; then
        LIB_SRC="lib"
    elif [[ -d src/main/dig/lib ]]; then
        LIB_SRC="src/main/dig/lib"
    fi
    if [[ -n "$LIB_SRC" ]]; then
        COPYFILE_DISABLE=1 cp -R "$LIB_SRC" .build/portable/Digital/lib
    fi
    if [[ -d examples ]]; then
        COPYFILE_DISABLE=1 cp -R examples .build/portable/Digital/examples
    fi
    for f in LICENSE-Digital.txt LICENSE-FlatLaf.txt LICENSE-Lucide.txt; do
        [[ -f "modern/dist/$f" ]] && cp "modern/dist/$f" .build/portable/Digital/
    done
    find .build/portable -name '._*' -delete 2>/dev/null || true
    find .build/portable -name '.DS_Store' -delete 2>/dev/null || true

    log "packing modern/dist/Digital-modern.zip..."
    (cd .build/portable && COPYFILE_DISABLE=1 zip -rq "$ROOT/modern/dist/Digital-modern.zip" Digital)
    ok "modern/dist/Digital-modern.zip ($(du -h modern/dist/Digital-modern.zip | cut -f1))"
}
cmd_all() {
    cmd_vibrancy
    cmd_jar
    cmd_portable
    cmd_app
    [[ -x "$(detect_graalvm 2>/dev/null || true)" ]] && cmd_native || warn "skipping native (GraalVM not installed)"
    # jlink only needs a JDK now: the module set is derived from the compiled
    # classes, so it must not be gated on Maven being installed.
    cmd_jlink
}

# ---- entrypoint --------------------------------------------------------------
usage() { sed -n '3,29p' "$0" | sed 's/^# \?//'; }
case "${1:-}" in
    info|jar|portable|vibrancy|native|jlink|iconset|app|dmg|clean|deps|all|"") cmd_${1:-info} ;;
    -h|--help|help) usage ;;
    *) usage; fail "unknown target: $1" ;;
esac
