# Asif's Method — Smart Floating Clipboard Launcher

**Version:** 2.0  
**Language:** Kotlin  
**UI:** Jetpack Compose (Material 3)  
**Architecture:** MVVM + Room (v2 with non-destructive v1→v2 migration, Android Keystore AES-256-GCM encryption)  
**Target SDK / Compile SDK:** 37 (`minSdk 24`, tuned for Android 13+)

Asif's Method is a lightweight Android floating clipboard launcher that keeps independent sequential paste queues per installed application, stores sensitive values encrypted locally, and inserts text via AccessibilityService with automatic clipboard fallback.

---

## Key Features

- **Main Dashboard:** Floating launcher ON/OFF toggle, Add App, Manage Apps, Settings, Permissions status, Backup & Restore, and About.
- **Installed App Discovery:** Uses `PackageManager` with `<queries>` (`ACTION_MAIN` / `CATEGORY_LAUNCHER`) to list launchable apps with real icons and search.
- **Encrypted Value Management:** Unlimited values per app with custom names, add/edit/delete/reorder, sensitive masking, and Android Keystore AES-256-GCM encryption at rest.
- **Vertical Floating Overlay:** `WindowManager` (`TYPE_APPLICATION_OVERLAY`) hub docked on the right by default, draggable and edge-snapping, expanding vertically with up to 3 app icons above and 3 below (paginated if > 6 apps).
- **Independent Sequential Paste Engine:** Long-pressing an app shortcut silently pastes its next value and advances only that app's counter (wrapping back to #1 after the last value).
- **Silent Reset:** Single-tapping the central logo resets every app's sequence counter back to its first value without deleting saved data.
- **Accessibility & Clipboard Fallback:** Uses `ACTION_SET_TEXT` / `ACTION_PASTE` on focused editable fields when enabled and permitted, falling back to `ClipboardManager` (flagged `EXTRA_IS_SENSITIVE` on Android 13+).
- **Offline Encrypted Backup & Restore:** Uses Android's zero-permission file picker (`SAF`) with PBKDF2 + AES-256-GCM passphrase encryption.
- **Optional App PIN Lock:** Protects app launch using salted PBKDF2 hashing.

---

## 1. How to Upload the Project to GitHub

1. Create a new repository on GitHub (empty, without adding a duplicate README or `.gitignore`).
2. From the project root folder, run:

```bash
git init
git add .
git commit -m "Initial commit: Asif's Method with GitHub Actions APK build"
git branch -M main
git remote add origin https://github.com/<YOUR-USERNAME>/<YOUR-REPO>.git
git push -u origin main
```

Make sure hidden folders (especially `.github/workflows/android-build.yml`) and the `gradle/wrapper/` directory are included. Do **not** commit `.env` or private release keystores (`.jks` / `.keystore`).

## 2. Which Branch Should Be Used

Use the **`main`** branch. The workflow automatically triggers on:
- Every `push` to `main`
- Every `pull_request` targeting `main`
- Manual runs via `workflow_dispatch`

## 3. How Automatic Builds Work

Every push to `main` starts `.github/workflows/android-build.yml` on `ubuntu-latest`:

1. Checks out the repository.
2. Installs **Temurin JDK 21**.
3. Uses the runner's preinstalled Android SDK `cmdline-tools` to install **`platform-tools`**, **`build-tools;37.0.0`**, and **`platforms;android-37.0`** (without downgrading `sdkmanager`).
4. Enables Gradle caching via `gradle/actions/setup-gradle@v4`.
5. Ensures `./gradlew` is executable.
6. Provides the standard debug keystore (`debug.keystore`) automatically — decoding `debug.keystore.base64` if present or generating a standard debug key with `keytool` (**no GitHub secrets or Firebase files required**).
7. Runs project validation and `./gradlew --no-daemon clean assembleDebug --stacktrace`.
8. Verifies `app/build/outputs/apk/debug/app-debug.apk` exists, prints a summary table (status, app name, version, filename, size, build variant), and uploads the APK artifact.
9. If a build ever fails, the workflow fails honestly (no `continue-on-error`), posts key error lines in the summary, and uploads `build-diagnostics-log`.

## 4. How to Manually Trigger a Build

1. Open your repository on GitHub.
2. Click the **Actions** tab.
3. Select **Android Debug APK Build** in the left sidebar.
4. Click **Run workflow**, choose branch **`main`**, and click **Run workflow**.

## 5. Where to Download the APK

1. Go to **GitHub → Actions**.
2. Open the latest green (successful) **Android Debug APK Build** run.
3. Scroll down to **Artifacts**.
4. Download **`Asifs-Method-V2-APK`** (a `.zip` containing `app-debug.apk`).

## 6. How to Install the APK on Android 13

1. Transfer and unzip `Asifs-Method-V2-APK.zip` on your Android 13 device (e.g., Symphony Inova 30).
2. Tap **`app-debug.apk`**.
3. If prompted, allow **Install unknown apps** for your file manager or browser.
4. Tap **Install**, then **Open**.
5. Inside the app, open **Permissions** to enable:
   - **Display over other apps** (required for the floating launcher)
   - **Accessibility Service** (optional, enables direct insertion into focused fields; otherwise clipboard fallback is used)
   - **Notifications** (recommended on Android 13+ for the minimal persistent service notification)

## 7. How to Build a Release APK Later

Release signing in `app/build.gradle.kts` reads credentials exclusively from environment variables so private keys are never hardcoded:

```bash
export KEYSTORE_PATH=/path/to/my-upload-key.jks
export STORE_PASSWORD="your-store-password"
export KEY_PASSWORD="your-key-password"
./gradlew --no-daemon clean assembleRelease
```

The signed release APK will be generated at:
`app/build/outputs/apk/release/app-release.apk`

For automated release builds on GitHub, store your base64-encoded keystore and passwords in **Repository Settings → Secrets and variables → Actions** and never commit keystores to the repository.

---

## Local Verification Commands

```bash
# Build debug APK
./gradlew --no-daemon clean assembleDebug

# Run local JVM & Robolectric unit tests
./gradlew --no-daemon :app:testDebugUnitTest
```
