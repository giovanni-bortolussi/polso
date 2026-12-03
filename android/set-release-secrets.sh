#!/usr/bin/env bash
# Run once, on the Mac that has the release key, to let GitHub sign releases (.github/workflows/release.yml).
# It reads the key from ~/polso-release-key and its password from the macOS Keychain and hands both straight to
# GitHub as Actions secrets. Nothing is printed or written to disk. Needs `gh auth login` first.
set -euo pipefail
repo="${1:-giovanni-bortolussi/polso}"
key="${POLSO_KEY_DIR:-$HOME/polso-release-key}/polso-release.jks"
[[ -f "$key" ]] || { echo "No key at $key"; exit 1; }
base64 -i "$key" | tr -d '\n' | gh secret set POLSO_KEYSTORE_B64 --repo "$repo"
security find-generic-password -a polso-release -s polso-release-key -w | tr -d '\n' | gh secret set POLSO_KEY_PASSWORD --repo "$repo"
echo "Done. Secrets now on $repo:"
gh secret list --repo "$repo"
