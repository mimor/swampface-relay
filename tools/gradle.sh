#!/usr/bin/env bash
# Runs the Gradle wrapper inside the swampface-android-build image, so nothing
# but Docker is needed on the host. Arguments go to ./gradlew.
#
#   tools/gradle.sh assembleDebug testDebugUnitTest
#
# The debug keystore lives in the container's ~/.android; it is kept in
# SWAMPFACE_ANDROID_HOME (default: _tmp/android-home in the repo) so that
# successive debug APKs are signed with the same key and install over each other.
set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
android_home="${SWAMPFACE_ANDROID_HOME:-$repo/_tmp/android-home}"
mkdir -p "$android_home"

exec docker run --rm \
  --user "$(id -u):$(id -g)" \
  -e HOME=/tmp \
  -v swampface-gradle:/gradle-home \
  -v "$android_home:/tmp/.android" \
  -v "$repo:/work" \
  swampface-android-build \
  ./gradlew --no-daemon "$@"
