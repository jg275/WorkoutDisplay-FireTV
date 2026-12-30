# WorkoutDisplay — Fire TV 1.0

Independent native Kotlin / Android project for **Android-based Amazon Fire OS**
(Fire OS 6 / API 25 and newer). This is a first port of WorkoutDisplay 1.13.1
for macOS/tvOS. It does not modify that app, its Google Apps Script, or any
other project. It does not work on Vega OS devices.

## Build with GitHub Actions (no Android Studio required)

1. Extract the ZIP. Create a **new private GitHub repository** for the Fire TV app.
2. Upload the contents of the extracted WorkoutDisplay-FireTV folder to the
   repository root, so app/, settings.gradle.kts, build.gradle.kts and
   .github/workflows/android-build.yml are at the top level.
   Make sure the hidden .github folder is included. Do not upload the ZIP itself.
3. In the repository's Actions tab, select **Build Fire TV APK** and Run workflow
   (a push to main/master also starts it).
4. When it succeeds, open the completed run. Download the
   **WorkoutDisplay-FireTV-debug** artifact and unzip it. It contains
   app-debug.apk, ready for testing on a Fire OS device.

The workflow installs the Android SDK command-line tools/platform 35/build tools
35.0.0 with setup-android, Java 17 and Gradle 8.9. It runs the included JVM
unit tests before building. No Gradle wrapper binary is required for this
workflow. With a suitable local Android SDK and Gradle 8.9, you can also run
`gradle :app:testDebugUnitTest :app:assembleDebug`.

The debug APK is intended for sideloading, not Amazon Appstore distribution.

### Installing on Fire TV

Confirm the device is running Fire OS rather than Vega OS in Settings >
My Fire TV > About. On some devices you must highlight the device name in
About and press Select seven times to reveal Developer Options. Enable ADB
debugging. Find the device IP in My Fire TV > About > Network. Connect your
Mac and Fire TV to the same network.

Download Google's small Android SDK Platform-Tools (not Android Studio):
https://developer.android.com/tools/releases/platform-tools . Extract it.
From Terminal, using the actual path to the extracted platform-tools folder
and the actual Fire TV address:

    cd ~/Downloads/platform-tools
    ./adb connect FIRE_TV_IP:5555
    ./adb install -r ~/Downloads/app-debug.apk

Accept the device authorization prompt if presented. Launch Workout Display
from the app list. Disable ADB debugging when finished with development.

Amazon reference:
https://developer.amazon.com/docs/fire-tv/connecting-adb-to-device
https://developer.amazon.com/docs/fire-tv/installing-and-running-your-app

**Updates:** GitHub-hosted runners may generate a new debug signing key for each
build. If an upgrade fails with a signature mismatch, uninstalling the existing
app first will work, but also removes its local settings and cache. For
repeat testing without losing settings, optionally create a dedicated debug
keystore once using a JDK's keytool on your own computer:

    keytool -genkeypair -keystore firetv-debug.keystore -storepass android \
      -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
      -validity 10000 -dname "CN=WorkoutDisplay Fire TV Debug"

Add the base64-encoded file as a GitHub Actions repository secret named
FIRETV_DEBUG_KEYSTORE_BASE64. On macOS:
`base64 -i firetv-debug.keystore | pbcopy`, then paste into the secret value.
Keep this key private and backed up; do not commit it. The workflow restores
it for later debug APK versions. Use the same key from the first installation
if preserving app data across updates matters. This is not a release signing key.

## Use

Use the D-pad, Select and Back on the Fire TV remote (or an attached keyboard
with arrows, Enter, Escape). The display uses native drawing and text layouts.
No web browser, Google Play services, or controllers other than the remote
are required.

- Today: horizontal class carousel (up to five tiles), then Workout below.
- Up from classes selects the top-right gear. Left highlights the adjacent
  two-arrow Refresh icon; Right returns to the gear. Select Refresh clears
  cached programming, then silently returns to the previously selected class
  (or Workout if there are no classes).
- Settings: Local sample data, Google Drive, reserved BTWB, Configure Google Drive.
- Programming: seven dates (today + six); Left/Right selects date; Up/Down
  selects track. Select opens the layout picker.
- Layout picker: five icons visible at once, scrolling/wrapping through
  3 rows, 2 rows, 1 pane, 2 columns, 3 columns, 2×2 grid. Select confirms.
- Workout: Left/Right selects a pane; Up/Down changes page only in that pane.
  Select toggles controls: Left/Right adjusts its font, Up/Down scrolls its
  text. Each pane retains its own per-page font and scroll state. Same page
  may appear on multiple panes. Normal multi-pane borders are #606060.
  The active pane's page indicators are top-right, hidden in controls mode
  when the pane receives a lime border. Single pane has no normal border.
- Back: workout -> layout -> programming -> Today; roster or Settings ->
  Today; Back at Today closes the activity.

Class attendance is fictional sample data, read-only, with generic avatars
and square tiles. Real member profiles and live attendance are future provider
integrations (the same limitation as the Apple app). There is no separate
avatar network loader in this first Fire TV version.

## Google Drive (optional)

Use your existing Apps Script **/exec deployment URL and shared secret**. No
changes to your existing Google Drive structure or script are needed. Open
Settings → Configure Google Drive. Use the native Android text entry dialogs
to enter the URL and secret and select Test and activate. The test makes a
fresh server request. Credentials are stored encrypted using Android Keystore;
they are never in the project or workflow. Leave the secret blank to retain
a previously saved secret while changing the URL.

The app uses the same HTTPS POST contract and Google content service redirect
as the Apple version, with read-only data access. Local sample mode is the
default. BTWB is not implemented.

The track catalog and each requested track/date are cached until local midnight
in app-private cache storage. The cache is reused after relaunch if the OS has
not purged it. Failed requests are not cached. Manual Refresh clears all
cached programming, not the saved connection or pane settings. No stale
previous-day programming is substituted for a failed request.

## Validation

The ZIP includes JVM unit tests for pane state, layout wheel, grid sizing,
local date rollover and connection URL validation. The build environment used
to prepare this source did not have Android SDK, Gradle or Kotlin installed.
The first GitHub Actions build and real Fire TV smoke test remain necessary.
