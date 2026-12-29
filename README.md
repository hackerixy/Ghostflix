# GhostFlix Android

Standalone Android app for https://ghostflix.st.

## Features
- WebView-based app shell with safe browsing enabled.
- Lightweight request filtering for common ad, tracker, and popup domains.
- Native Android DownloadManager integration for downloads explicitly exposed by the website.
- Downloads saved to the public `Download/GhostFlix` folder.
- GitHub Actions builds a standalone debug APK artifact.

The app does not bypass DRM, paywalls, authentication, or site access controls.

## Build
GitHub Actions -> Android APK -> download the `ghostflix-apk` artifact.
