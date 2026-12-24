# Artifacts

An Android app that lists your GitHub repositories, shows each one's Actions
artifacts, and downloads and installs the APKs inside them. Material You
(dynamic colour), edge-to-edge, and a side-by-side list/detail layout when a
foldable such as the Pixel Fold is open.

## Get the app

Download `artifacts-(version).apk` from the [latest release](../../releases/latest).

Every push also makes a test build in GitHub Actions. Open the latest **Build APK** run
under the Actions tab, download the `artifacts-app` artifact, unzip it and
install the APK. After that the app can update itself, since it lists this repo too.

## Set up

1. Create a token at <https://github.com/settings/personal-access-tokens/new>:
   - Fine-grained: *Repository access → All repositories*, permissions
     *Actions: Read* and *Metadata: Read*. (A fine-grained token covers one
     owner; pick the organisation as owner to see its repos.)
   - Or a classic token with the `repo` scope, which covers every repo you can reach.
2. Paste it into the app.

## Installing

Settings (gear icon) → *Installing* → *Install with*:

- **App Manager** (default): hands the APK to
  [App Manager](https://github.com/MuntashirAkon/AppManager). Split bundles
  (`.apks`, `.apkm`, `.xapk`) always go to App Manager.
- **System installer**: Android's own installer. Allow *Install unknown apps*
  for Artifacts when Android asks.
- **Ask every time**: Android's app picker.

## Updating every app at once

The card above the repositories compares the apps on the phone with the latest GitHub release of each repository.
**Update all** downloads the newer ones and installs them one after another. This always goes through Android's own
installer, whatever *Install with* says. Android asks once for each app, and later updates of it can go through
without a question.

- Only releases count, not Actions artifacts, since those are usually signed with another key.
- A copy with another signature, such as a test build, is left out of *Update all*. The card offers **Uninstall and
  install release** for it, which deletes that app's data after a warning.
- For private repositories a fine-grained token also needs *Contents: Read*.

## Look

Settings can be searched, and change how the app looks:

- **Look:** light, dark or pure black; colors from the wallpaper (Android 12 and later), or eleven accents and any
  hue of your own; four palettes, three levels of contrast and four corner sizes.
- **Motion:** springs that bounce or glide, their speed, and **Reduce motion**.

## Stable signing of test builds (so they install over each other)

Releases do not use these secrets, only `RELEASE_KEY` (see [Releasing](#releasing)).

Without these secrets each CI build is signed with a throwaway key, and Android
refuses to install a new build over an old one. One-time setup on a computer
with a JDK:

```sh
keytool -genkeypair -keystore release.jks -alias artifacts \
  -keyalg RSA -keysize 2048 -validity 20000 -dname "CN=Artifacts"
base64 -w0 release.jks > release.jks.b64     # macOS: base64 -i release.jks
```

Then in the repo: *Settings → Secrets and variables → Actions → New repository secret*:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | contents of `release.jks.b64` |
| `SIGNING_STORE_PASSWORD` | the keystore password you chose |
| `SIGNING_KEY_ALIAS` | `artifacts` |
| `SIGNING_KEY_PASSWORD` | the key password (same as above unless you set another) |

Keep `release.jks` somewhere safe and out of git.

## Releasing

Raise `versionCode` and `versionName` in `app/build.gradle.kts` and write what is new to
`fastlane/metadata/android/en-US/changelogs/(versionCode).txt`. Once that is merged into `main`, the workflow Release
tests, builds, signs and publishes it. Changes that leave the version alone release nothing. The secret `RELEASE_KEY`
holds the signing key in Base64. Without it, or with another key than the latest release has, nothing is published.


## Notes

- The token is kept in app-private storage; Android backup is turned off.
- `versionCode` and `versionName` are set by hand in `app/build.gradle.kts`; raise both for each release.

## Build locally

Needs JDK 17 and the Android SDK (API 37): `./gradlew assembleRelease`. `./gradlew testDebugUnitTest` runs the unit and screen tests.
