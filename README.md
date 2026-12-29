<div align="center">

# 🎬 AdFreeYT

[![Build Status](https://github.com/Bit-manipulators/youtube-without-ads/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Bit-manipulators/youtube-without-ads/actions)
[![Latest Release](https://img.shields.io/github/v/release/Bit-manipulators/youtube-without-ads?color=red&logo=github&label=Latest%20Release)](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest)
[![Total Downloads](https://img.shields.io/github/downloads/Bit-manipulators/youtube-without-ads/total?color=blue&logo=android&label=Downloads)](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest)

<br/>

<!-- BIG ORIGINAL DOWNLOAD BUTTON -->
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.8.apk">
  <img src="assets/badges/download-apk-button.svg" width="380" alt="Download AdFreeYT v4.16.8 APK"/>
</a>

<br/>
<br/>

<!-- OFFICIAL STORE / GITHUB BADGES -->
<a href="https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.8.apk">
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

## 🚀 What's New in v4.16.9

- **Upgraded Home & Feed Engine**: Multi-source recommendations combining related videos from watch history, weighted search/watch interests, subscriptions, and discovery topics with round-robin continuation pagination, channel diversity caps, watched-video filtering, Unicode-safe keyword extraction, parallel home loading (`Single.zip`), and `3:1` interleaving with trending.
- **Endless Scrolling & Faster Queries**: Added bounded `StreamHistoryDAO` SQL queries with a 5-minute cached interest profile, fixed overflow/duplicate buffer bugs, made home feed deduplication thread-safe, and replaced the one-shot subscription feed scroll stop guard with cooldown retries.
- **Top-to-Bottom Image Loading**: Added a FIFO Coil 3 `Interceptor` with `Mutex` so thumbnails and avatars render sequentially from top to bottom.
- **Playback, Update & Reliability Fixes**: Removed the hardcoded Restricted Mode flag from default cookies, added bounded retry/backoff for network/timeout errors (#24), preserved existing multi-item play queues, fixed history state threshold, validated HTTP 2xx on update checks, deduplicated update dialogs, and tightened `InfoCache` stream key matching.

---

## 📥 Installation Guide

### Option 1: Direct Download (Standard Android)

1. Tap the [**Big Download Button**](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.8.apk) above or visit [Releases](https://github.com/Bit-manipulators/youtube-without-ads/releases/latest).
2. Download `AdFreeYT_v4.16.8.apk`.
3. Open the downloaded file and select **Install** (allow "Install from Unknown Sources" if prompted).

### Option 2: Termux

If you are running Termux with storage permission:

```bash
# Download latest release directly
curl -L -o AdFreeYT_v4.16.8.apk https://github.com/Bit-manipulators/youtube-without-ads/releases/latest/download/AdFreeYT_v4.16.8.apk

# Install via Android Package Installer
termux-open AdFreeYT_v4.16.8.apk
```

---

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
