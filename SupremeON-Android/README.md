# Supreme ON — Android Project (AndroidIDE & Code on the Go Compatible)

Complete offline-first Android Kotlin + Jetpack Compose + Material 3 + SQLite project for **Supreme ON**.

## Compatibility Targets
- Application ID: `com.supremeon.intelligence`
- Gradle: `8.2.1` · AGP: `8.2.2` · Kotlin: `1.9.22` · Compose Compiler: `1.5.10`
- Min SDK: `26` (Android 8.0) · Compile/Target SDK: `34` (Android 14 — compatible with Android 8–16, AndroidIDE, and Code on the Go)

## Option A — Build on Your Phone Using AndroidIDE / Code on the Go
1. Extract the ZIP so the `SupremeON-Android` folder (the one directly containing `settings.gradle.kts`, `gradlew`, and `gradle/`) is in `Internal Storage/AndroidIDEProjects/SupremeON-Android`.
2. Open **AndroidIDE** / **Code on the Go** → **Open from folder** → select `SupremeON-Android`.
3. Let Gradle Sync download dependencies once online (keep ~3.5 GB free storage), then tap **Run** (▶) to install the APK.

## Option B — Build a Downloadable APK Without a PC via GitHub Actions (Phone Browser Only)
1. Create a free repository on GitHub in your phone's browser and upload the contents of `SupremeON-Android/`.
2. Open the **Actions** tab → **Build Supreme ON Debug APK** → **Run workflow**.
3. Wait ~2 minutes and download the `SupremeON-debug-apk` zip containing `app-debug.apk`, unzip it, and tap `app-debug.apk` to install.
