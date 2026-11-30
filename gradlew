#!/usr/bin/env sh
# Minimal, checksum-verified Gradle bootstrap for environments where the
# standard Gradle Wrapper JAR is not present in the repository.
set -eu

GRADLE_VERSION="8.7"
GRADLE_SHA256="544c35d6bd849ae8a5ed0bcea39ba677dc40f49df7d1835561582da2009b961d"
GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
DIST_ROOT="$GRADLE_USER_HOME/wrapper/dists/gradle-$GRADLE_VERSION-bin/crafts3d"
GRADLE_HOME="$DIST_ROOT/gradle-$GRADLE_VERSION"
ZIP_PATH="$DIST_ROOT/gradle-$GRADLE_VERSION-bin.zip"

if [ ! -x "$GRADLE_HOME/bin/gradle" ]; then
    mkdir -p "$DIST_ROOT"
    if [ ! -f "$ZIP_PATH" ]; then
        curl --fail --location --retry 3 \
            "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" \
            --output "$ZIP_PATH"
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
