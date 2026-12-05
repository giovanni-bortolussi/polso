#!/usr/bin/env bash
# Builds Polso signed with the private release key, and installs it or publishes it as a GitHub Release.
#
#   ./android/polso.sh install            build and install on the phone connected over USB (keeps the app's data)
#   ./android/polso.sh release 0.16.0     build Polso-0.16.0.apk and create the GitHub Release v0.16.0 with it
#
# The key lives outside the repository, in ~/polso-release-key/polso-release.jks, and its password
# in the macOS Keychain (service "polso-release-key"). The APK is signed with key rotation: the old test key, then the
# private key, with the lineage between them (from Android 10 up, Polso's minimum), so phones that had a test-key build update in place and keep their data,
# and builds signed only with the public test key are refused from then on.
# RELEASE_REPO picks where releases go (default: this repository).
set -euo pipefail

cmd="${1:-}"; version="${2:-}"
here="$(cd "$(dirname "$0")" && pwd)"
key_dir="${POLSO_KEY_DIR:-$HOME/polso-release-key}"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
build_tools="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
export JAVA_HOME="${JAVA_HOME:-$HOME/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home}"
repo="${RELEASE_REPO:-giovanni-bortolussi/polso}"

case "$cmd" in
  install) ;;
  release) [[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "Usage: $0 release 1.2.3"; exit 1; } ;;
  *) echo "Usage: $0 install | release <version>"; exit 1 ;;
esac
lineage="$here/signing/polso-lineage.bin"
[[ -f "$key_dir/polso-release.jks" ]] || { echo "The release key is missing from $key_dir"; exit 1; }
POLSO_PW="$(security find-generic-password -a polso-release -s polso-release-key -w)" || { echo "The key's password is not in the Keychain"; exit 1; }
export POLSO_PW

# Build. A release shows its version in the app; other builds show 0.1.<build>.
if [[ "$cmd" == release ]]; then export RELEASE_VERSION="v$version"; fi
"$here/gradlew" -p "$here" :app:assembleRelease -q

# Sign with rotation: old test key first, then the private key, with the lineage.
out_dir="$here/app/build/outputs/polso"; mkdir -p "$out_dir"
apk="$out_dir/Polso-${version:-dev}.apk"
"$build_tools/apksigner" sign \
  --ks "$here/test-signing.jks" --ks-key-alias polsotest --ks-pass pass:polsotest \
  --next-signer --ks "$key_dir/polso-release.jks" --ks-key-alias polso --ks-pass env:POLSO_PW \
  --lineage "$lineage" --rotation-min-sdk-version 29 \
  --in "$here/app/build/outputs/apk/release/app-release.apk" --out "$apk"
"$build_tools/apksigner" verify --min-sdk-version 29 "$apk"
echo "Signed: $apk"

if [[ "$cmd" == install ]]; then
  "$sdk/platform-tools/adb" install -r "$apk"
  # An incremental install skips compiling the app, so it would run slowly (interpreted) until the phone compiles it
  # overnight. Compile all of it now (a few seconds): the baseline profile isn't on the phone until the app's first start.
  "$sdk/platform-tools/adb" shell cmd package compile -m speed -f com.polso.app
elif gh release view "v$version" --repo "$repo" >/dev/null 2>&1; then
  # The release exists already: replace its APK.
  gh release upload "v$version" "$apk" --repo "$repo" --clobber
else
  gh release create "v$version" "$apk" --repo "$repo" --target main --title "Polso $version" --generate-notes
fi
