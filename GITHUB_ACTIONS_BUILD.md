# Build Supreme ON with GitHub Actions

This project includes a manual GitHub Actions workflow that compiles the Android app and publishes the debug APK as a downloadable workflow artifact.

## Upload the project

1. Extract the ZIP file.
2. Create a GitHub repository.
3. Upload the **contents of the extracted project folder** to the repository root. The root must contain `settings.gradle.kts`, `build.gradle.kts`, `gradlew`, `gradle/`, `app/`, and `.github/workflows/android-build.yml`.
4. Commit the files to the repository's `main` or `master` branch.

A push to `main` or `master` starts the workflow automatically. To start it manually, open the repository's **Actions** tab, select **Android Build**, tap **Run workflow**, choose the branch, and tap **Run workflow** again.

## Download the APK

When the run completes successfully, open that run and download the artifact named **supreme-on-debug-apk**. Extract the artifact ZIP to get the installable debug APK.

## Important signing note

`debug.keystore` is included so repeat GitHub builds use the same debug signing identity and can update an APK installed from an earlier build using this same key. It is a standard debug-only key with the conventional Android debug credentials. **Do not use it to sign a public/release build or treat it as a production secret.** The release signing configuration remains separate and is not used by this workflow.

The workflow uses JDK 17, the Gradle wrapper already pinned by the project, Android SDK Platform 36 (which provides the project's API 36.1 minor level), and Build Tools 36.0.0. It runs `:app:testDebugUnitTest` first and only then runs `:app:assembleDebug`; a failed test prevents the APK artifact from being published. It does not publish a Play Store release.
