#!/usr/bin/env sh
# Checksum-verified Gradle bootstrap. This repository intentionally avoids
# relying on a system-installed Gradle or an absent wrapper JAR.
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
PROPERTIES_FILE="$SCRIPT_DIR/gradle/wrapper/gradle-wrapper.properties"

if [ ! -f "$PROPERTIES_FILE" ]; then
    echo "ERROR: Missing $PROPERTIES_FILE" >&2
    exit 1
fi

DIST_URL="$(sed -n 's/^distributionUrl=//p' "$PROPERTIES_FILE" | sed 's/\\:/:/g')"
GRADLE_SHA256="$(sed -n 's/^distributionSha256Sum=//p' "$PROPERTIES_FILE")"
GRADLE_VERSION="$(printf '%s' "$DIST_URL" | sed -nE 's#^.*/gradle-([0-9.]+)-bin.zip$#\1#p')"

if [ -z "$GRADLE_VERSION" ] || [ -z "$GRADLE_SHA256" ]; then
    echo "ERROR: Gradle distribution URL or SHA-256 is missing/invalid." >&2
    exit 1
fi

GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
DIST_ROOT="$GRADLE_USER_HOME/wrapper/dists/gradle-$GRADLE_VERSION-bin/crafts3d"
GRADLE_HOME="$DIST_ROOT/gradle-$GRADLE_VERSION"
ZIP_PATH="$DIST_ROOT/gradle-$GRADLE_VERSION-bin.zip"

if [ ! -x "$GRADLE_HOME/bin/gradle" ]; then
    mkdir -p "$DIST_ROOT"
    if [ ! -f "$ZIP_PATH" ]; then
        curl --fail --location --retry 3 "$DIST_URL" --output "$ZIP_PATH"
    fi

    if command -v sha256sum >/dev/null 2>&1; then
        ACTUAL_SHA256="$(sha256sum "$ZIP_PATH" | awk '{print $1}')"
    elif command -v shasum >/dev/null 2>&1; then
        ACTUAL_SHA256="$(shasum -a 256 "$ZIP_PATH" | awk '{print $1}')"
    else
        echo "ERROR: sha256sum or shasum is required to verify Gradle." >&2
        exit 1
    fi

    if [ "$ACTUAL_SHA256" != "$GRADLE_SHA256" ]; then
        echo "ERROR: Gradle distribution checksum mismatch." >&2
        rm -f "$ZIP_PATH"
        exit 1
    fi

    unzip -q -o "$ZIP_PATH" -d "$DIST_ROOT"
fi

exec "$GRADLE_HOME/bin/gradle" "$@"
