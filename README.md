# Camera

Camera app in Kotlin (CameraX) for the Realme 7 Pro. Android 10 or newer.

**Not yet compiled or tested on a device.**

## Build and release
The workflow in `.github/workflows/build.yml` builds `Camera.apk` and publishes it as a GitHub
Release on every push to `main` or `master`, numbered `v1.0.<run number>`. GitHub attaches the
source code (zip and tar.gz) to each release. To choose the version yourself, push a tag:

    git tag v2.0
    git push origin v2.0

### Signing (recommended)
Without your own key, each build is signed with a new debug key, so you must uninstall the old
app before installing a new build. To fix that, create a key once and keep it private:

    keytool -genkeypair -v -keystore release.jks -alias camera -keyalg RSA -keysize 2048 -validity 10000
    base64 -w0 release.jks

In the repository, under Settings > Secrets and variables > Actions, add
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.
Never commit `release.jks`.

## Screen
- **Full screen preview:** controls float over it. In 4:3 (and slightly in 16:9) the sides of the
  photo lie off screen but are still saved. 1:1 shows the whole square. Full matches what you see.
- **Top bar:** flash (torch in video), timer (3, 5, 10 s), aspect (4:3, 16:9, 1:1, Full), exposure and filters, settings.
- **Preview:** tap to focus, long press to lock, pinch to zoom, double tap to switch camera, swipe to change mode.
- **Settings sheet:** rear sensor, photo and video resolution, frame rate, stabilisation, audio, guides, level, sound.

## Code
`MainActivity.kt` connects controls to CameraX. `ui/` holds the screen components, `PhotoSaver.kt`
writes processed photos, `Lenses.kt` describes rear sensors and `NightStacker.kt` merges night frames.

## Modes
Photo, Video, Pro (only on cameras with manual control), Night and Scan QR.
## Viewer
Tap the thumbnail to browse this app's photos and videos: swipe, pinch or double-tap to zoom,
play videos, share and delete.

## Filters, Night and Pro
Nine filters, previewed live and saved into photos (not video). Night mode reduces ghosting from
moving things and offers three brightness looks. Pro mode adds a live histogram and presets for
stars, light trails and action.

## Privacy and reliability
No internet permission and no app data backup. The screen stays on while the app is open,
capture is blocked when storage is nearly full, and failed night photos are cleaned up.
The APK is built for 64-bit ARM only.

## Not included
HDR, location tags, Portrait, beauty, RAW, panorama, slow motion, time-lapse video, watermark and
Realme's own AI scene and image processing. Photos may look different from the stock camera's.
