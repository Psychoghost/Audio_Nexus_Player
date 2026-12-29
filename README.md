<p align="center">
  <img src="docs/icon.png" width="120" alt="Audio Nexus Player" />
</p>

<h1 align="center">Audio Nexus Player</h1>

<p align="center">
  <strong>A next generation audio player for Android, built for the love of sound.</strong>
</p>

<p align="center">
  <a href="https://github.com/Psychoghost/Audio_Nexus_Player/releases/tag/v86.0"><img src="https://img.shields.io/badge/download-v86.0-00eaff?style=for-the-badge&labelColor=0d0d12" alt="Download v86.0" /></a>
  <img src="https://img.shields.io/badge/Android-12%2B-3ddc84?style=for-the-badge&labelColor=0d0d12&logo=android&logoColor=3ddc84" alt="Android 12+" />
  <img src="https://img.shields.io/badge/Kotlin-2.2-7f52ff?style=for-the-badge&labelColor=0d0d12&logo=kotlin&logoColor=7f52ff" alt="Kotlin 2.2" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285f4?style=for-the-badge&labelColor=0d0d12&logo=jetpackcompose&logoColor=4285f4" alt="Jetpack Compose" />
</p>

<p align="center">
  <img src="https://img.shields.io/badge/FLAC%20lossless-ff2ee0?style=flat-square" alt="FLAC" />
  <img src="https://img.shields.io/badge/5%20band%20equalizer-ff2ee0?style=flat-square" alt="5 band equalizer" />
  <img src="https://img.shields.io/badge/Bluetooth-codec%20control-ff2ee0?style=flat-square" alt="Bluetooth codecs" />
  <img src="https://img.shields.io/badge/Widget-home%20screen-ff2ee0?style=flat-square" alt="Home screen widget" />
</p>

---

## 🎧 What is Audio Nexus?

Audio Nexus Player is a focused music player for Android that treats audio quality as a first class feature. Stream from your library, ride the background playback service through your day, and tune the sound exactly how you like it, all wrapped in a sleek Compose interface with a home screen widget that keeps your tracks in reach.

## ✨ Features

- **🎵 Full playback engine**: smooth audio pipeline with a dedicated playback service that keeps music running in the background
- **🎚️ Five band equalizer**: shape the sound with real time EQ plus dynamics processing
- **📡 Bluetooth codec control**: pick and inspect codecs from a dedicated screen; hear what your headphones actually speak
- **🖼️ Rich UI**: Jetpack Compose player screen with track artwork, LCD style display, top menu bar, and customizable skins
- **📱 Home screen widget**: controls and track art right on your home screen, fully customizable
- **📃 Playlist support**: build custom playlists and your stations
- **🔊 Spectrum visualization**: live PCM spectrum analysis while music plays
- **🔒 Signed release builds**: every APK signed, verified, and ready to install

## 📦 Install

1. Grab the latest **`app-release.apk`** from the [releases page](https://github.com/Psychoghost/Audio_Nexus_Player/releases/tag/v86.0)
2. Enable *Install unknown apps* for your browser/file manager when prompted
3. Install, open, and press play

> **Requires Android 12+** (minSdk 31)

## 🔨 Build from source

```bash
git clone https://github.com/Psychoghost/Audio_Nexus_Player.git
cd Audio_Nexus_Player
./gradlew assembleRelease
```

- Gradle 9.3.1 · AGP 9.1.1 · Kotlin 2.2.21
- JDK 21 required
- For your own signed builds, drop a keystore + `signing-pass.txt` in the root and run `./build-release.sh`

## 📋 App info

| | |
|---|---|
| **Package** | `com.audionexusplayer` |
| **Version** | 86.0 (versionCode 86) |
| **Min SDK** | 31 (Android 12) |
| **Language** | Kotlin |
| **UI** | Jetpack Compose |

## 📄 License

Released under the [GNU General Public License v3.0](LICENSE). Free to use, modify, and share, as long as derivatives stay open under the same license.

Copyright © 2026 Raphy ([Psychoghost](https://github.com/Psychoghost))

> **Disclosure:** This project was AI assisted to speed up the work.

---

<p align="center">
  <sub>Built with ❤️ by Raphy</sub>
</p>