#!/usr/bin/env bash
# Prints, for each library, plugin, tool and action Polso uses: the version in the repository and the newest stable one,
# read from the official sources (Google Maven, Maven Central, Gradle, the Android SDK, Adoptium, GitHub releases).
# Used by .github/workflows/android.yml; the table goes to the job summary. Stable only: alpha, beta, rc and dev are skipped.
set -u
cd "$(dirname "$0")/../.."
GOOGLE=https://dl.google.com/dl/android/maven2
CENTRAL=https://repo1.maven.org/maven2
PORTAL=https://plugins.gradle.org/m2
out=$(mktemp)
# Printed to the log and, on GitHub, to the job summary.
trap 'cat "$out"; [ -n "${GITHUB_STEP_SUMMARY:-}" ] && cat "$out" >> "$GITHUB_STEP_SUMMARY"' EXIT

latest() { # repo path -> newest stable version
  curl -fsSL "$1/$2/maven-metadata.xml" | grep -oE '<version>[^<]+' | sed 's/<version>//' \
    | grep -viE 'alpha|beta|rc|dev|snapshot|eap|-m[0-9]' | sort -V | tail -1
}
inrepo() { # "group:artifact" or plugin id -> versions written in the build files and the version catalog
  grep -rhoE "\"$1:[^\"]+\"|id\\(\"$1\"\\) version \"[^\"]+\"|id = \"$1\", version = \"[^\"]+\"" android --include=*.kts --include=*.toml \
    | grep -oE '[0-9][0-9A-Za-z.\-]*"$' | tr -d '"' | sort -u | paste -sd' ' -
}
row() { # name, in repo, latest
  local mark="✅"; [ "$2" != "$3" ] && mark="⬆️"; [ -z "$3" ] && mark="❓"
  echo "| $1 | ${2:-–} | ${3:-not found} | $mark |" >> "$out"
}
lib() { # repo, group, artifact
  local g=$2 a=$3
  row "$g:$a" "$(inrepo "$g:$a")" "$(latest "$1" "${g//.//}/$a")"
}
plugin() { # repo, plugin id, marker group path
  row "plugin $2" "$(inrepo "$2")" "$(latest "$1" "$3")"
}

{
  echo "## Versions: in the repository → newest stable"
  echo
  echo "| What | In repo | Newest stable | |"
  echo "|---|---|---|---|"
} >> "$out"

plugin "$GOOGLE" com.android.application com/android/tools/build/gradle
plugin "$CENTRAL" org.jetbrains.kotlin.plugin.compose org/jetbrains/kotlin/kotlin-gradle-plugin
plugin "$GOOGLE" androidx.baselineprofile androidx/baselineprofile/androidx.baselineprofile.gradle.plugin
plugin "$PORTAL" io.github.takahirom.roborazzi io/github/takahirom/roborazzi/io.github.takahirom.roborazzi.gradle.plugin
lib "$GOOGLE" androidx.compose compose-bom
lib "$GOOGLE" androidx.activity activity-compose
lib "$GOOGLE" androidx.core core-ktx
lib "$GOOGLE" androidx.lifecycle lifecycle-runtime-ktx
lib "$GOOGLE" androidx.lifecycle lifecycle-runtime-compose
lib "$GOOGLE" androidx.glance glance-appwidget
lib "$GOOGLE" androidx.work work-runtime-ktx
lib "$GOOGLE" androidx.profileinstaller profileinstaller
lib "$GOOGLE" androidx.benchmark benchmark-macro-junit4
lib "$GOOGLE" androidx.test.ext junit
lib "$GOOGLE" androidx.test.uiautomator uiautomator
row "androidx.compose.material3 (from the BOM)" "1.5.0" "$(latest "$GOOGLE" androidx/compose/material3/material3)"
lib "$CENTRAL" com.anthropic anthropic-java
lib "$CENTRAL" org.json json
lib "$CENTRAL" org.xerial sqlite-jdbc
lib "$CENTRAL" org.robolectric robolectric
lib "$CENTRAL" io.github.takahirom.roborazzi roborazzi
lib "$CENTRAL" junit junit

# Gradle (the wrapper), with the checksum of its distribution.
wrapper=$(grep -oE 'gradle-[0-9.]+-bin' android/gradle/wrapper/gradle-wrapper.properties | sed 's/gradle-//; s/-bin//')
gnew=$(curl -fsSL https://services.gradle.org/versions/current | grep -oE '"version" *: *"[^"]+"' | grep -oE '[0-9][^"]*')
row "Gradle (wrapper)" "$wrapper" "$gnew"
echo >> "$out"
echo "Gradle $gnew distribution SHA-256: \`$(curl -fsSL "https://services.gradle.org/distributions/gradle-$gnew-bin.zip.sha256")\`" >> "$out"
echo >> "$out"

# The JDK: newest LTS and newest release (Adoptium).
jdk=$(curl -fsSL https://api.adoptium.net/v3/info/available_releases)
echo "JDK (Adoptium): newest LTS $(echo "$jdk" | grep -oE '"most_recent_lts" *: *[0-9]+' | grep -oE '[0-9]+$'), newest release $(echo "$jdk" | grep -oE '"most_recent_feature_release" *: *[0-9]+' | grep -oE '[0-9]+$'). CI builds with: $(java -version 2>&1 | head -1)" >> "$out"
echo >> "$out"

# Android SDK platforms 37.x on offer.
if [ -n "${ANDROID_HOME:-}" ]; then
  sm=$(ls -d "$ANDROID_HOME"/cmdline-tools/*/bin 2>/dev/null | sort -V | tail -1)/sdkmanager
  echo "Android SDK platforms on offer: $("$sm" --list 2>/dev/null | grep -oE 'platforms;android-3[6-9][^ |]*' | sort -uV | paste -sd' ' -)" >> "$out"
  echo "Build tools on offer (newest): $("$sm" --list 2>/dev/null | grep -oE 'build-tools;[0-9.]+ ' | sort -uV | tail -1)" >> "$out"
  echo >> "$out"
fi

# GitHub Actions used by the workflows, against their newest release.
{
  echo "| Action | In workflows | Newest release | |"
  echo "|---|---|---|---|"
} >> "$out"
for a in $(grep -rhoE 'uses: *[A-Za-z0-9_.-]+/[A-Za-z0-9_./-]+@[^ ]+' .github/workflows | sed 's/uses: *//; s/@.*//' | sort -u); do
  repo=$(echo "$a" | cut -d/ -f1-2)
  # Actions are pinned to a commit, with the version in a comment after it ("@<commit> # v7.0.1"): that version is compared.
  used=$(grep -rhoE "uses: *$a@[^ ]+( *# *v[0-9][^ ]*)?" .github/workflows | sed -E 's/.*# *//; s/.*@//' | sort -u | paste -sd' ' -)
  new=$(gh api "repos/$repo/releases/latest" --jq .tag_name 2>/dev/null)
  mark="✅"; case "$new" in "$used"*) ;; *) mark="⬆️";; esac; [ -z "$new" ] && mark="❓"
  echo "| $a | $used | ${new:-not found} | $mark |" >> "$out"
done
