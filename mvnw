#!/bin/sh
set -eu
root=$(CDPATH='' cd "$(dirname "$0")" && pwd)
properties="$root/.mvn/wrapper/maven-wrapper.properties"
url=$(sed -n 's/^distributionUrl=//p' "$properties")
checksum=$(sed -n 's/^distributionSha256Sum=//p' "$properties")
archive=${url##*/}
name=${archive%-bin.zip}
wrapper="${MAVEN_USER_HOME:-$HOME/.m2}/wrapper"
cache="$wrapper/dists/$name/$checksum"
archives="$wrapper/archives/$checksum"
if [ ! -x "$cache/$name/bin/mvn" ]; then
    if [ ! -f "$archives/$archive" ]; then
        for argument do
            case "$argument" in
                -o|--offline) echo "Maven distribution missing in offline mode: $name" >&2; exit 1 ;;
            esac
        done
    fi
    mkdir -p "$cache"
    temp=$(mktemp -d "$cache/download.XXXXXXXX")
    trap 'rm -rf "$temp"' EXIT
    if [ -f "$archives/$archive" ]; then
        cp "$archives/$archive" "$temp/$archive"
    elif ! curl -fsSL --retry 4 --retry-max-time 90 "$url" -o "$temp/$archive"; then
        fallback=$(sed -n 's/^distributionFallbackUrl=//p' "$properties")
        test -n "$fallback"
        curl -fsSL --retry 2 --retry-max-time 60 "$fallback" -o "$temp/$archive"
    fi
    (
        cd "$temp"
        if command -v sha256sum >/dev/null; then
            printf '%s  %s\n' "$checksum" "$archive" | sha256sum -c -
        else
            printf '%s  %s\n' "$checksum" "$archive" | shasum -a 256 -c -
        fi
        unzip -q "$archive"
        mv "$name" "$cache/"
    )
    if [ ! -f "$archives/$archive" ]; then
        mkdir -p "$archives"
        mv "$temp/$archive" "$archives/$archive"
    fi
    rm -rf "$temp"
    trap - EXIT
fi
exec "$cache/$name/bin/mvn" "$@"
