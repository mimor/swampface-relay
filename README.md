# Swampface relay

An Android app that shows a [swamp-club.com](https://swamp-club.com) member's Rank and Season pass
on a [UNA Watch](https://www.unawatch.com), by feeding the **Swampface** watch face.

The watch has no internet connection of its own. Every few minutes the relay fetches the member's
stats from swamp-club.com and writes them to the watch over Bluetooth, where the Swampface face
draws them round the time. UNA's official app stays installed beside it and keeps doing everything
else.

```text
swamp-club.com/api/v1/users/<username>
        │  HTTPS, every refresh interval
        ▼
     relay (Android) ──BLE file transfer──► Swampface (UNA watch face)
```

## Using it

1. Install the Swampface face on the watch from the UNA app store, through the official app.
2. Install the relay and open it.
3. Enter the swamp-club username, a refresh interval (5 to 120 minutes, default 10) and pick the
   watch from the phone's paired devices, then **Save**.

The relay only connects to a watch the phone has already paired through the official app. It never
pairs, unpairs or changes the bond, and it only ever writes one file:
`/Apps/3D9F503CB56463EE/stats.json`, inside the face's own folder.

swamp-club.com is a third-party service; this app is not made by or affiliated with it. The users
endpoint it reads is public but not yet documented (swamp-club lab issue 5891 asks for that).

## How it works

- `app/src/main/java/.../stats/StatsFetcher.kt` is the one place that knows the users endpoint:
  it fetches `https://swamp-club.com/api/v1/users/<username>` and maps the answer to the stats
  file ([docs/stats-file.md](docs/stats-file.md)).
- `app/src/main/java/.../watch/` carries the stats file to the watch. `FtsWire` encodes the few
  File Transfer Service messages used (`WRITE`, `WRITE_DATA`, `DIGEST`; see the UNA SDK's
  `Docs/BLE-File-Transfer-Service.md`), `StatsFilePath` is the guard that only ever lets
  `/Apps/<face folder>/stats.json` through, `StatsWriter` runs write-then-verify over an
  `FtsLink`, and `StatsDelivery` connects, retries up to three times when the watch cannot be
  reached (the official app may be holding it) and otherwise leaves it to the next interval.
  `GattWatchConnector` is the only part that touches the radio.
- `app/src/main/java/.../schedule/` is the schedule. WorkManager will not repeat work more often
  than every 15 minutes, so `RelayChain` has each run queue the next one-off job a refresh interval
  later, taking turns under two names. WorkManager keeps those jobs across reboots and runs them with
  the relay closed; opening the relay restarts a chain that a force-stop cleared.
- `app/src/test/resources/users-response.json` is a recorded answer for `mimor`, cut down to the
  fields the relay reads; the mapping tests run against it.

Kotlin, minSdk 26, compile and target SDK 34. No proprietary libraries: AndroidX WorkManager and
kotlinx.serialization are the only dependencies. No tracking and no analytics.

## Building

Nothing but Docker is needed on the host: the JDK, Android SDK and Gradle live in an image, and
every build runs in a throwaway container. Run these from the repo root.

Once, build the image and create the Gradle cache volume (a fresh named volume is root-owned, and
the builds run as you):

```bash
docker build -t swampface-android-build -f tools/android.Dockerfile tools
docker volume create swampface-gradle
docker run --rm -v swampface-gradle:/gradle-home eclipse-temurin:17-jdk-jammy \
  chown "$(id -u):$(id -g)" /gradle-home
```

Then build the debug APK and run the unit tests:

```bash
tools/gradle.sh assembleDebug testDebugUnitTest
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk` and the test report in
`app/build/reports/tests/testDebugUnitTest/index.html`.

The debug keystore is created in the container's `~/.android`, which is mounted from
`SWAMPFACE_ANDROID_HOME` (default `_tmp/android-home`). Keep that folder: a new keystore signs
with a new key, and Android then refuses to install the next debug APK over the previous one.

## Releases

A release is a `relay-v<version>` tag on a commit whose `versionName` and `versionCode` in
`app/build.gradle.kts` match it, with a changelog in
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. F-Droid builds from those tags.

Pushing the tag also runs the Release workflow (`.github/workflows/release.yml`): it builds the
release APK, signs it with the release key and attaches it, with a SHA-256 sum, to a GitHub release
whose notes are the changelog. For a tag pushed before the workflow existed, run it from Actions >
Release > Run workflow with the tag. The key comes from four secrets of the `release` environment, which only `relay-v*` tags and `main`
(for a manual run) may use:

| Secret | Holds |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | the keystore file, base64-encoded |
| `RELEASE_KEYSTORE_PASSWORD` | the keystore password |
| `RELEASE_KEY_ALIAS` | the key's alias |
| `RELEASE_KEY_PASSWORD` | the key's password |

Keep the keystore safe and backed up outside the repository: every later release must be signed
with the same key, or Android refuses to install it over the previous one.

## CI and dependency updates

The Build workflow builds the debug APK and runs the unit tests and Android lint on every push and
pull request. Build image runs the same build inside `tools/android.Dockerfile` whenever the image
or `tools/gradle.sh` changes. Dependabot (`.github/dependabot.yml`) proposes Gradle, Docker and
GitHub Actions updates weekly, minor and patch updates of each together in one pull request.

## Licence

MIT, see [LICENSE](LICENSE). The fonts in `app/src/main/res/font` (Orbitron, Chakra Petch, Inter)
are under the SIL Open Font Licence; their licences ship in the APK under
`app/src/main/assets/licences`.
