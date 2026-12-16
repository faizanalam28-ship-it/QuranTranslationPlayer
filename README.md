# Quran Translation Player

A simple offline Android audio player starter project.

## Features
- Import one or multiple MP3 files using Android's file picker.
- Copies imported audio into app-private storage.
- Plays imported Surah files.
- Saves the current Surah and playback timestamp locally.
- Resume Last Listening.
- Listening history with the last saved timestamp for each imported track.
- Playback position checkpoint every 5 seconds and on pause/stop.
- Media playback foreground service so audio can continue when the Activity is backgrounded.

## Build an APK with GitHub Actions
1. Create a new GitHub repository.
2. Upload the **contents** of this folder (not the enclosing folder) to the repository.
3. Open the repository's **Actions** tab and enable GitHub Actions if prompted.
4. The workflow `Android APK` runs on push. Open its run and download the `quran-translation-player-debug-apk` artifact.
5. Install the APK on your Android phone. If Android asks, allow installation from that source.

The workflow builds a debug APK. It is suitable for personal testing and sideloading, not Play Store publication.

## Notes
- Imported files are stored in the app's private storage. Uninstalling the app deletes its imported audio and listening history. Export/restore is not included in this first version.
- Android may still restrict background execution on some manufacturers. The app declares a media playback foreground service and notification.
- The player stores a timestamp for each imported audio file. It does not identify individual Ayat.
- This project uses Gradle via GitHub Actions; a local Gradle wrapper is not required.

## Requirements
- Android Studio / Android SDK if building locally.
- GitHub Actions builds with JDK 17.
