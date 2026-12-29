# GFPlays for Android

Standalone Android app wrapper for GhostFlix with a native download library and native video player.

## Features
- Animated GFPlays welcome screen with "by Hackerixy" credit.
- GhostFlix website in a secured WebView with a conservative ad/tracker host blocklist.
- Website-exposed download links are handed to Android DownloadManager and saved under **Internal storage/Download/GFPlays**.
- In-app Downloads screen lists queued, active, failed, and completed downloads.
- Completed video downloads can be opened in the native ExoPlayer-based player.
- Native playback controls, audio-track selection, embedded subtitle selection, external SRT/VTT/ASS subtitle loading, and playback speed options.

## Limitations
The downloader handles direct file URLs explicitly exposed by the website. It does not extract hidden media URLs, bypass DRM, defeat access controls, or download protected streams. Some sites use segmented streaming or custom JavaScript players that do not expose a downloadable file through WebView's download callback; those sources will not appear in the native downloads list.

## Build
Run `gradle assembleDebug`. The standalone debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.
