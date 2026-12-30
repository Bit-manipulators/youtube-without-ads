<div align="center">

# 🎬 AdFreeYT

**A fast, lightweight, open-source YouTube client for Android — completely ad-free and private by design.**

[![Build Status](https://github.com/Bit-manipulators/youtube-without-ads/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Bit-manipulators/youtube-without-ads/actions/workflows/build-apk.yml)
[![Latest Release](https://img.shields.io/github/v/release/Bit-manipulators/youtube-without-ads?color=red&logo=github&label=Latest%20Release)](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest)
[![Total Downloads](https://img.shields.io/github/downloads/Bit-manipulators/youtube-without-ads/total?color=blue&logo=android&label=Downloads)](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-green.svg)](LICENSE)
![Android 6.0+](https://img.shields.io/badge/Android-6.0%2B-3DDC84?logo=android&logoColor=white)

<br/>

<!-- Primary download button (auto-synced by CI) -->
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v5.2.apk">
  <img src="assets/badges/download-apk-button.svg" width="380" alt="Download AdFreeYT v5.2 APK"/>
</a>

<br/>
<br/>

<!-- Store / GitHub badges (auto-synced by CI) -->
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v5.2.apk">
  <img src="assets/badges/download-android-apk.svg" height="60" alt="Download Android APK"/>
</a>
&nbsp;&nbsp;
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest">
  <img src="assets/badges/get-it-on-github.svg" height="60" alt="Get it on GitHub"/>
</a>

<p><sub>Android 6.0+ (API 23+) &nbsp;•&nbsp; ~16 MB APK &nbsp;•&nbsp; No Google Account Required &nbsp;•&nbsp; Open Source (GPL-3.0)</sub></p>

<p>
  <a href="#screenshots">Screenshots</a> •
  <a href="#features">Features</a> •
  <a href="#whats-new">What's New</a> •
  <a href="#installation">Installation</a> •
  <a href="#why-adfreeyt">Why AdFreeYT?</a> •
  <a href="#build-from-source">Build</a> •
  <a href="#license-credits">Credits</a>
</p>

</div>

---

<a id="screenshots"></a>
## 📱 Screenshots

<div align="center">
<table>
  <tr>
    <td align="center"><b>Home Feed (AMOLED Black)</b></td>
    <td align="center"><b>Immersive Auto-Hide Scroll</b></td>
    <td align="center"><b>Mini Floating Player</b></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshorts/Screenshot_20261120-121923_AdFreeYT.png" width="230" alt="AdFreeYT Home Feed"/></td>
    <td align="center"><img src="screenshorts/Screenshot_20261120-121927_AdFreeYT.png" width="230" alt="Immersive Auto-Hide Scroll"/></td>
    <td align="center"><img src="screenshorts/Screenshot_20261120-122016_AdFreeYT.png" width="230" alt="In-App Mini Floating Player"/></td>
  </tr>
  <tr>
    <td align="center"><b>History & Quick Actions</b></td>
    <td align="center"><b>AMOLED Black Settings</b></td>
    <td align="center"><b>Video Player & Details</b></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshorts/Screenshot_20261120-122024_AdFreeYT.png" width="230" alt="History Tab"/></td>
    <td align="center"><img src="screenshorts/Screenshot_20261120-122029_AdFreeYT.png" width="230" alt="Settings Menu"/></td>
    <td align="center"><img src="screenshorts/Screenshot_20261120-122516_AdFreeYT.png" width="230" alt="Video Player and Details"/></td>
  </tr>
</table>
</div>

---

<a id="features"></a>
## 🌟 Key Features

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>🚫 100% Ad-Free Playback</h3>
      Watch YouTube without video ads, audio ads, sponsored banners, or popups.
    </td>
    <td width="50%" valign="top">
      <h3>🧭 Smart Local Feed Engine</h3>
      Personalized Home feed built entirely on-device from your watch history, search interests, subscriptions, and related videos — with channel diversity and endless scrolling.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>🎵 Background Audio & PiP</h3>
      Keep playing audio with your screen off or multitask smoothly in a resizable Picture-in-Picture floating window.
    </td>
    <td width="50%" valign="top">
      <h3>💾 Offline Downloads</h3>
      Save video (up to 4K 60fps HDR), audio-only streams (M4A/Opus), and subtitles directly to your device storage.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>🔒 Private & Minimal Permissions</h3>
      No Google account or Play Services required. History, subscriptions, and bookmarks stay local on your device, and voice search uses Android's system dialog (no <code>RECORD_AUDIO</code> permission).
    </td>
    <td width="50%" valign="top">
      <h3>🎨 Clean AMOLED Interface</h3>
      Modern card layout, true black theme, smooth auto-hiding top/bottom bars, and sequential top-to-bottom thumbnail loading.
    </td>
  </tr>
</table>

---

<a id="whats-new"></a>
## 🚀 What's New in v5.2

- **Instant Back Navigation & Page Memory Cache:** Going to Search, a Channel, a Playlist, Feed, or another page and pressing Back no longer reloads everything or replaces your list with different videos. `MainFragment` (and up to 4 active pages) stay alive with `hide()`/`show()` and proper lifecycle states, and `openMainFragment()` reuses the existing Home instance.
- **Full Multi-Page Snapshot Cache (`PageStateCache`):** Added a bounded 24-entry in-memory `LruCache` (30-minute TTL) storing all scrolled items, `currentInfo`, `nextPage`, `seenUrls`, and exact `RecyclerView` scroll position across `BaseListInfoFragment` screens (`DefaultKioskFragment`, `KioskFragment`, `PlaylistFragment`, `ChannelTabFragment` with unique per-tab keys). Pull-to-refresh clears the cache entry cleanly.
- **Includes Everything from v5.1:** New **Shield Play** app icon across all adaptive/legacy/monochrome/notification/TV assets, plus the home screen endless scrolling fixes (`"all"` search filter, 8s timeouts, failed-seed skipping, rotating query modifiers, fresh kiosk fallback, and bounded empty-load retries).

See all previous releases on the [Releases page](https://github.com/Bit-manipulators/youtube-without-ads/releases).

---

<a id="installation"></a>
## 📥 Installation

### Option 1: Direct Download (Android)

1. Tap the [download button above](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v5.2.apk) or open the [Latest Release](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest).
2. Download `AdFreeYT_v5.2.apk` (~16 MB).
3. Open the APK file and tap **Install** (enable *Install unknown apps* for your browser or file manager if prompted).

### Option 2: Termux

With storage permission granted in Termux:

```bash
# Download the latest release APK
curl -L -o AdFreeYT_v5.2.apk https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v5.2.apk

# Open Android Package Installer
termux-open AdFreeYT_v5.2.apk
```

> **Tips**
> - **Updating:** All official releases share the same signing key, so you can install newer APKs directly over older versions without losing your history, bookmarks, or subscriptions.
> - **Play Protect:** Because AdFreeYT is sideloaded outside the Play Store, Google Play Protect may ask to scan the app or show a warning on install. Tap *More details → Install anyway* only if you downloaded the APK from this repository's official [Releases](https://github.com/Bit-manipulators/youtube-without-ads/releases).

---

<a id="why-adfreeyt"></a>
## 📊 Why AdFreeYT?

| Feature | Official YouTube | AdFreeYT |
| :--- | :---: | :---: |
| **Ad-Free Playback** | ❌ Requires Premium | ✅ **Built-in & Free** |
| **Background Audio** | ❌ Requires Premium | ✅ **Included** |
| **Picture-in-Picture (PiP)** | ⚠️ Region / Premium limited | ✅ **Always Enabled** |
| **Local Video & Audio Downloads** | ❌ Encrypted in-app only | ✅ **MP4 / M4A / WebM files** |
| **Google Account Required** | ⚠️ Yes | ❌ **No Account Needed** |
| **Voice Search Without `RECORD_AUDIO`** | ❌ Requests mic permission | ✅ **Uses System Dialog** |
| **App Size** | ~150+ MB | **~16 MB** |

---

<a id="build-from-source"></a>
## 🛠️ Building from Source

**Requirements:** JDK 21 and Android SDK (configured via `ANDROID_HOME` or `local.properties`).

```bash
git clone https://github.com/Bit-manipulators/youtube-without-ads.git
cd youtube-without-ads
./gradlew assembleContinuous
```

The built APK is written to:

```text
app/build/outputs/apk/continuous/app-continuous.apk
```

### Release Signing

Official release signing keys are **not stored** in the repository. To sign a release build locally, place your keystore at `app/release.keystore` and provide credentials via environment variables or Gradle properties:

```bash
export ADFREEYT_STORE_PASSWORD="<store-password>"
export ADFREEYT_KEY_ALIAS="<key-alias>"
export ADFREEYT_KEY_PASSWORD="<key-password>"
./gradlew assembleRelease
```

Without a keystore and credentials, Gradle cannot produce a release-signed APK.

---

## 🤝 Support & Security

- **Bugs & Feature Requests:** Open an issue in [GitHub Issues](https://github.com/Bit-manipulators/youtube-without-ads/issues) with your app version, Android version, and steps to reproduce.
- **Security Policy:** See [SECURITY.md](SECURITY.md) for vulnerability reporting and supply-chain details.

---

<a id="license-credits"></a>
## 📜 License & Credits

- Built with ❤️ on top of the open-source [NewPipe](https://github.com/TeamNewPipe/NewPipe) project.
- Licensed under the **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**.
