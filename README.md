<div align="center">

<img src="docs/icon.png" width="112" alt="Hum's icon">

# Hum

**The music on YouTube, in a proper music player.**<br>
Free and open source, for iPhone and Android. No account, no ads, no tracking.

[![Release](https://img.shields.io/github/v/release/IMAFDI/hum?color=ff7452&label=release)](https://github.com/IMAFDI/hum/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/IMAFDI/hum/total?color=ff7452)](https://github.com/IMAFDI/hum/releases)
[![Android tests](https://github.com/IMAFDI/hum/actions/workflows/android.yml/badge.svg)](https://github.com/IMAFDI/hum/actions/workflows/android.yml)
[![License](https://img.shields.io/github/license/IMAFDI/hum?color=ff7452)](LICENSE)

<a href="https://github.com/IMAFDI/hum/releases/latest/download/Hum.apk"><img src="docs/download-android.png" width="290" alt="Download for Android 8 or later"></a>
&nbsp;
<a href="https://github.com/IMAFDI/hum/releases/latest/download/Hum.ipa"><img src="docs/download-iphone.png" width="290" alt="Download for iPhone with iOS 26.1 or later"></a>

[Features](#features) · [Screenshots](#screenshots) · [Install](#install) · [Privacy](#privacy) · [Build it yourself](#build-it-yourself) · [Contribute](#contribute)

<img src="docs/banner.jpg" alt="Five screens of Hum: your taste, explore, the player, lyrics and the library">

</div>

## Features

- **Keeps playing.** In the background and with the screen off, with lock screen controls, queue, speed and sleep timer.
- **Learns what you like.** A **Daily Mix** and a weekly **New for You**, made from what you play, like and skip. **Your taste** shows what Hum has learned, and you can correct it.
- **Lyrics that follow.** Lines light up as they are sung. If they are off, tap the line you hear, and Hum remembers it for that song.
- **Finds music your way.** Search songs, artists and playlists, with a page for every artist. Or go by mood, from calm to energetic, by how much time you have, or by a pasted YouTube link.
- **Clean titles.** `Song (Official Video) | Label | 4K` becomes a song name, an artist and a tag. You can rename any song yourself.
- **Brings your playlists.** From public YouTube playlists, and from Spotify with the file from its "Download your data".

## Screenshots

**iPhone**

| Home | Player | Lyrics | Your taste |
| :---: | :---: | :---: | :---: |
| <img src="docs/screens/ios-home.png" width="200" alt="Home with a song to continue, commute songs and playlists"> | <img src="docs/screens/ios-player.png" width="200" alt="Player with a wide picture, the current lyric line and controls"> | <img src="docs/screens/ios-lyrics.png" width="200" alt="Lyrics with the current line lit up"> | <img src="docs/screens/ios-taste.png" width="200" alt="Your taste, with a choice of how much new music and a list of what Hum has learned"> |

**Android**

| Home | Explore | Daily Mix | Library |
| :---: | :---: | :---: | :---: |
| <img src="docs/screens/and-home.png" width="200" alt="Home on Android"> | <img src="docs/screens/and-explore.png" width="200" alt="Explore with the mood map"> | <img src="docs/screens/and-daily.png" width="200" alt="Daily Mix with a reason under each song"> | <img src="docs/screens/and-library.png" width="200" alt="Library with playlists, artists and songs"> |

<sub>Both apps have all of these screens. The songs, artists and pictures shown are made up.</sub>

## Install

### Android

1. Download [**Hum.apk**](https://github.com/IMAFDI/hum/releases/latest/download/Hum.apk) on your phone.
2. Open it. If Android asks, allow your browser or file manager to install apps.

Hum then keeps itself up to date. It asks for permission the first time. On Android 12 or later, updates install on their own while you're not using Hum. On older versions you tap **Install**. You can turn this off at the bottom of **Your taste**.

### iPhone

Hum isn't in the App Store, so the file isn't signed. You install it with your own Apple ID:

1. Download [**Hum.ipa**](https://github.com/IMAFDI/hum/releases/latest/download/Hum.ipa).
2. Install it with [AltStore](https://altstore.io) or [Sideloadly](https://sideloadly.io), or [build it in Xcode](#build-it-yourself).

With a free Apple ID, iOS asks you to renew the app every 7 days. Your library is kept.

Hum tells you when there is a new version. To get updates inside AltStore, add this address under **Sources**:

```
https://raw.githubusercontent.com/IMAFDI/hum/main/altstore.json
```

## Questions

<details>
<summary><b>A song doesn't play</b></summary><br>

Live streams, private videos and age-restricted videos don't play. If nothing plays any more, YouTube has probably changed something. Check for a [new release](https://github.com/IMAFDI/hum/releases/latest), or [open an issue](https://github.com/IMAFDI/hum/issues/new/choose).
</details>

<details>
<summary><b>Can I download songs?</b></summary><br>

No. Hum only plays, and needs an internet connection.
</details>

<details>
<summary><b>How do I move from Spotify?</b></summary><br>

Ask Spotify for your data on its [Account Privacy page](https://www.spotify.com/account/privacy/). When the ZIP arrives, open **Library > Move from Spotify** and choose it. Hum looks for the video the first time you play each song. If it picks the wrong one, choose **Wrong Song?** in the ••• menu.

Spotify doesn't document this file, and the import has only been tested with made-up ones. If yours doesn't work, please open an issue, but don't attach the file. It contains personal data.
</details>

<details>
<summary><b>The song name or artist is wrong</b></summary><br>

Hum works them out from YouTube's title, so some are wrong. Choose **Edit Name** or **Swap Name and Artist** in the ••• menu, and Hum remembers it. The full YouTube title is at the top of the same menu.
</details>

## Privacy

Everything Hum knows about you stays on your phone. There is no Hum server, no account and no analytics.

| Your phone talks to | For | It sends |
| --- | --- | --- |
| YouTube | Music, search and pictures | What you search for and play, without an account |
| [LRCLIB](https://lrclib.net) | Lyrics | Song name and artist |
| GitHub | New versions, once a day | Nothing about you. You can turn it off |

From a Spotify file, Hum opens only the parts with music, on your phone, and keeps no copy.

## Build it yourself

**Android** needs Java 17 and the Android SDK.

```bash
cd android && ./gradlew assembleRelease
```

The APK is in `android/app/build/outputs/apk/release`.

**iPhone** needs Xcode 27.

1. Create `ios/Local.xcconfig` with your team and an ID of your own:
   ```
   DEVELOPMENT_TEAM = ABCDE12345
   HUM_BUNDLE_ID = com.example.hum
   ```
2. Open `ios/Hum.xcodeproj`, choose your iPhone and press Run. The phone needs **Settings > Privacy & Security > Developer Mode**.

<details>
<summary><b>How the code is organised</b></summary><br>

Both apps are native, SwiftUI on iPhone and Jetpack Compose on Android. They share the same rules and tests, and their files have matching names.

| Part | Purpose |
| --- | --- |
| `AudioStream` | Finds the sound of a video |
| `Player`, `PlayQueue` | Playback, queue, speed and sleep timer |
| `YouTubeAPI`, `Search`, `Gate` | Search, artists, mixes and playlists. `Gate` limits and paces the requests |
| `TitleCleaner`, `Names`, `ArtistGuide` | Turns YouTube titles into song, artist and tag. Your own names. Artists by language |
| `Taste`, `Recommender` | What Hum knows about you, and the lists it makes from it |
| `Lyrics` | Finds lyrics and picks the ones whose timing fits the video |
| `SpotifyArchive`, `Matcher` | Reads a Spotify download and finds the video for each song |
| `Updates` | Looks for new releases. Installs them on Android |

`ios/project.yml` generates the Xcode project with [XcodeGen](https://github.com/yonaskolb/XcodeGen).
</details>

## Contribute

Bug reports, ideas and code are welcome. [CONTRIBUTING.md](CONTRIBUTING.md) explains how, and [the changelog](CHANGELOG.md) shows what's new. If you like Hum, a star helps others find it.

## Thanks to

- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) and [YouTubeKit](https://github.com/alexeichhorn/YouTubeKit), which find the sound of a video
- [LRCLIB](https://lrclib.net) and everyone who adds lyrics to it
- [Media3](https://github.com/androidx/media), [Coil](https://github.com/coil-kt/coil), [OkHttp](https://github.com/square/okhttp) and [Reorderable](https://github.com/Calvin-LL/Reorderable)

## License

[GPL-3.0](LICENSE). You can use, change and share Hum, as long as you share your version under the same license.

Hum is a hobby project for personal use. It isn't connected to or endorsed by YouTube, Google, Spotify or Apple. Playing audio this way is against YouTube's Terms of Service, so using it is your own decision. Please support the artists you love.
