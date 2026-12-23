# Nexus OS Launcher

Android launcher (Kotlin, Jetpack Compose, MVVM, DataStore) built by GitHub Actions.

## Build the APK
1. Create an empty GitHub repo called `NexusAndroid`.
2. From this folder (PowerShell):
   ```
   git init
   git add .
   git commit -m "Nexus OS"
   git branch -M main
   git remote add origin https://github.com/aaryandeepak7913-collab/NexusAndroid.git
   git push -u origin main
   ```
3. Open the repo > Actions > "Build Nexus OS APK". When it is green, download the `NexusOS-apk` artifact.
4. Unzip, install `app-release.apk`, press Home and choose Nexus OS > Always.

If the build fails, open the failed step, copy the red error lines and send them over.

## Optional permissions (all asked only when you tap them in Settings)
- Notification access: media, calls, navigation and notification peeks in the Dynamic Island.
- Accessibility: real screen lock on double tap, and Recents.
- Write settings: brightness slider in Control Centre.
- Contacts: contact search in the drawer.
- Location (approximate) + internet: the weather widget only. It asks open-meteo.com for several forecast models and averages them.
