<<<<<<< HEAD
# YouTube Without Ads (Android APK)

An ad-free, high-performance Android web wrapper for YouTube built with native Kotlin and Android WebView.

---

## 🚀 Features

- **Built-in Ad-Block Engine**:
  - **Network-Level Blocking**: Intercepts known ad tracking hostnames (`googleads`, `doubleclick`, `stats.youtube.com`, etc.) before they are loaded.
  - **DOM & CSS Element Hiding**: Permanently hides promotional banners, sponsored suggestions, and masthead ads.
  - **Video Ad Fast-Forward & Auto-Skip**: Mutes and fast-forwards through video ads at 16x speed and auto-clicks "Skip Ad" buttons immediately.
  - **Anti-Adblock Bypass**: Dismisses YouTube's anti-adblock detection modal dialogs and unpauses playback.
- **Background Audio Playback**: Continues audio playback when minimizing the app or locking the screen (spoofs `document.visibilityState`).
- **Picture-in-Picture (PiP)**: Automatically enters Android native PiP mode when leaving the app while watching a video.
- **Fullscreen HTML5 Video**: Smooth transition to landscape fullscreen video player with system immersive mode.
- **Google Account Login**: Uses a customized Chrome Mobile User-Agent to allow standard Google Account sign-in without security rejection.
- **Swipe-to-Refresh**: Pull down to refresh the page easily.

---

## 📁 Project Architecture

```
youtube-without-ads/
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml                  # Permissions, PiP & deep-link filters
│   │   ├── assets/
│   │   │   ├── adblock.js                       # JavaScript injection engine
│   │   │   └── ad_hosts.txt                     # Network-level domain blocklist
│   │   ├── java/com/adfree/youtube/
│   │   │   ├── MainActivity.kt                  # WebView, PiP, navigation & fullscreen
│   │   │   └── AdBlocker.kt                     # Host matching & script asset loader
│   │   └── res/
│   │       ├── layout/activity_main.xml         # Fullscreen & webview layout
│   │       └── values/                          # App theme & strings
│   ├── build.gradle.kts                         # App module configuration
│   └── proguard-rules.pro
├── .github/workflows/build-apk.yml              # CI/CD to build APK on GitHub
├── build.gradle.kts                             # Top-level Gradle config
└── settings.gradle.kts                          # Module definitions
=======
<div align="center">

# 🎬 AdFreeYT

[![Build Status](https://github.com/Bit-manipulators/youtube-without-ads/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Bit-manipulators/youtube-without-ads/actions)
[![Latest Release](https://img.shields.io/github/v/release/Bit-manipulators/youtube-without-ads?color=red&logo=github&label=Latest%20Release)](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest)
[![Total Downloads](https://img.shields.io/github/downloads/Bit-manipulators/youtube-without-ads/total?color=blue&logo=android&label=Downloads)](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest)

<br/>

<!-- BIG ORIGINAL DOWNLOAD BUTTON -->
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.apk">
  <img src="assets/badges/download-apk-button.svg" width="380" alt="Download AdFreeYT v4.16 APK"/>
</a>

<br/>
<br/>

<!-- OFFICIAL STORE / GITHUB BADGES -->
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.apk">
  <img src="assets/badges/download-android-apk.svg" height="60" alt="Download Android APK"/>
</a>
&nbsp;&nbsp;
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest">
  <img src="assets/badges/get-it-on-github.svg" height="60" alt="Get it on GitHub"/>
</a>

<p align="center">
  <a href="#-screenshots">Screenshots</a> •
  <a href="#-key-features">Key Features</a> •
  <a href="#-installation-guide">Installation</a> •
  <a href="#-comparison">Why AdFreeYT?</a> •
  <a href="#-license--credits">Credits</a>
</p>

---

</div>

## 📱 Screenshots

<div align="center">
<table>
  <tr>
    <td align="center"><b>Home Feed (AMOLED Black)</b></td>
    <td align="center"><b>Immersive Auto-Hide Scroll</b></td>
    <td align="center"><b>In-App Mini Floating Player</b></td>
  </tr>
  <tr>
    <td><img src="screenshorts/Screenshot_20261120-121923_AdFreeYT.png" width="240" alt="AdFreeYT Home Feed" /></td>
    <td><img src="screenshorts/Screenshot_20261120-121927_AdFreeYT.png" width="240" alt="Immersive Auto-Hide" /></td>
    <td><img src="screenshorts/Screenshot_20261120-122016_AdFreeYT.png" width="240" alt="Mini Floating Player" /></td>
  </tr>
  <tr>
    <td align="center"><b>History & Top Actions</b></td>
    <td align="center"><b>AMOLED Black Settings</b></td>
    <td align="center"><b>Video Player & Details</b></td>
  </tr>
  <tr>
    <td><img src="screenshorts/Screenshot_20261120-122024_AdFreeYT.png" width="240" alt="History Tab" /></td>
    <td><img src="screenshorts/Screenshot_20261120-122029_AdFreeYT.png" width="240" alt="Settings Menu" /></td>
    <td><img src="screenshorts/Screenshot_20261120-122516_AdFreeYT.png" width="240" alt="Video Player" /></td>
  </tr>
</table>
</div>

## 🌟 Key Features

<table>
  <tr>
    <td width="50%">
      <h3>🚫 100% Ad-Free</h3>
      Enjoy YouTube uninterrupted. No video ads, audio ads, sponsored banners, or popups.
    </td>
    <td width="50%">
      <h3>🎵 Background & Lockscreen Audio</h3>
      Listen to podcasts, music, and videos with your screen off or while multitasking in other apps.
    </td>
  </tr>
  <tr>
    <td width="50%">
      <h3>🖼️ Picture-in-Picture (PiP)</h3>
      Keep streaming in a smooth, resizable floating popup window anywhere on your device.
    </td>
    <td width="50%">
      <h3>📱 Real YouTube Interface</h3>
      Redesigned modern card feed, branded top navigation bar, and Home/Save/History bottom tabs with animated auto-hide on scroll.
    </td>
  </tr>
  <tr>
    <td width="50%">
      <h3>🔒 Private by Design</h3>
      No Google account or Play Services required. Your watch history, bookmarks, and subscriptions remain securely on your device.
    </td>
    <td width="50%">
      <h3>💾 Offline Downloads</h3>
      Download high-definition video (up to 4K 60fps HDR), standalone audio (M4A/Opus), and subtitles directly to your local storage.
    </td>
  </tr>
</table>

---

## 🚀 What's New in v4.16

- **Mention Versioned APK in README & CI Automation**: README download links and Termux curl commands explicitly mention the versioned APK (`AdFreeYT_v4.16.apk`), automated on each release via GitHub Actions CI.
- **Fixed Detail Dock Blank Panel Glitch**: Detail dock now correctly remains hidden while scrolling related videos, description, or comments; eliminates the empty dark pill panel glitch by keeping tab visibility and icons synchronized.
- **Fixed Bottom Dock on Video Page**: Main bottom dock now hides completely and reliably when clicking and playing any video; stays hidden while video details and comments are open.
- **Swipe Gestures to Fullscreen Landscape & Mini Floating Window**: Swiping up on the video player enters fullscreen in landscape mode; swiping down minimizes to the in-app floating window.
- **3-Zone Fullscreen Controls**: Fullscreen landscape screen divided into 3 zones — Left 1/3 for brightness, Middle 1/3 for swipe-down minimize/exit fullscreen, Right 1/3 for volume.

---

## 📥 Installation Guide

### Option 1: Direct Download (Standard Android)

1. Tap the [**Big Download Button**](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.apk) above or visit [Releases](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest).
2. Download `AdFreeYT_v4.16.apk`.
3. Open the downloaded file and select **Install** (allow "Install from Unknown Sources" if prompted).

### Option 2: Termux

If you are running Termux with storage permission:

```bash
# Download latest release directly
curl -L -o AdFreeYT_v4.16.apk https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.apk

# Install via Android Package Installer
termux-open AdFreeYT_v4.16.apk
>>>>>>> origin/newpipe
```

---

<<<<<<< HEAD
## 🛠️ How to Build the APK

### Method 1: Automatic via GitHub Actions
1. Push this repository to GitHub.
2. Go to the **Actions** tab in your GitHub repository.
3. The `Build Android APK` workflow will run automatically on push or via **Run workflow**.
4. Download the compiled `YouTubeWithoutAds-debug-apk` from the workflow summary.

### Method 2: Local Build with Android Studio
1. Clone this repo to your PC:
   ```bash
   git clone https://github.com/amitpadhan979/youtube-without-ads.git
   ```
2. Open the project in **Android Studio** (Hedgehog or newer).
3. Allow Gradle to sync dependencies.
4. Select **Build > Build Bundle(s) / APK(s) > Build APK(s)** or run:
   ```bash
   ./gradlew assembleDebug
   ```
5. Transfer the generated APK (`app/build/outputs/apk/debug/app-debug.apk`) to your phone and install!
=======
## 📊 Why AdFreeYT?

| Feature | Official YouTube | AdFreeYT |
| :--- | :---: | :---: |
| **No Video Ads** | ❌ (Requires Premium) | ✅ **Built-in & Free** |
| **Background Playback** | ❌ (Requires Premium) | ✅ **Included** |
| **Picture-in-Picture** | ⚠️ (Region / Premium locked) | ✅ **Always Enabled** |
| **Local Video & Audio Downloads** | ❌ (Encrypted in-app only) | ✅ **Full MP4 / M4A / WebM files** |
| **Google Account Required** | ⚠️ Yes | ❌ **No Account Needed** |
| **App Size** | ~150+ MB | **~16 MB** |

---

## 🛠️ Building from Source

```bash
git clone -b newpipe https://github.com/Bit-manipulators/youtube-without-ads.git
cd youtube-without-ads
./gradlew assembleContinuous
```

The output APK will be generated at `app/build/outputs/apk/continuous/app-continuous.apk`.

### Signing & Security

Release builds are signed with a keystore that is **not committed** to this repository. To sign a release locally, provide the credentials via environment variables or Gradle properties:

```bash
export ADFREEYT_STORE_PASSWORD=<store-password>
export ADFREEYT_KEY_ALIAS=<key-alias>
export ADFREEYT_KEY_PASSWORD=<key-password>
./gradlew assembleRelease
```

Without credentials, builds fall back to the default debug keystore and produce unsigned APKs.

See [SECURITY.md](SECURITY.md) for the vulnerability reporting policy and supply-chain notes.

---

## 📜 License & Credits

- Built with ❤️ based on the open-source [NewPipe](https://github.com/TeamNewPipe/NewPipe) project.
- Licensed under the **[GNU General Public License v3.0](LICENSE)**.
>>>>>>> origin/newpipe
