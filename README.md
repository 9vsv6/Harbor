<div align="center">
<a name="readme-top"></a>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="/docs/media/harbor-wordmark-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="/docs/media/harbor-wordmark-light.svg">
  <img src="/docs/media/harbor-wordmark-light.svg" width="320">
</picture>

### Harbor for Android: A Stremio Client Built for Adventure, on Your Phone, Tablet and TV!

A native Android app with Harbor's look, a native player, Harbor's stream ranking engine, subtitles that time themselves, posters in your language, manga and eBooks, CloudStream plugins, and a Big Picture layout made for the remote.

<br/>

[![Version][badge-version]][releases] &nbsp;
[![Downloads][badge-downloads]][releases] &nbsp;
[![License][badge-license]][license] &nbsp;
[![Kotlin][badge-kotlin]][kotlin] &nbsp;
[![Jetpack Compose][badge-compose]][compose] &nbsp;
[![Rust core][badge-rust]][rust] &nbsp;
[![Platforms][badge-platforms]][releases] &nbsp;
[![Discord][badge-discord]][discord]

<br/>

[Why Harbor for Android](#why-harbor-for-android) &middot; [Screenshots](#screenshots) &middot; [Features](#feature-tour) &middot; [Install](#install) &middot; [Configuration](#configuration) &middot; [Build from source](#build-from-source) &middot; [FAQ](#faq) &middot; [Discord][discord] &middot; [License](#license)

</div>

<p align="center">
  <img src="/docs/media/android/tablet-home-10241.jpg" width="900">
  <br/>
  <sub>Harbor on a tablet: a rotating hero, seasonal picks, Top 10, and full width rails. Works on Cinemeta out of the box; richer with a free TMDB key.</sub>
</p>

> [!IMPORTANT]
> Harbor is a media player and a client for the open Stremio addon protocol. It hosts, indexes, and ships no media, and it bundles no content addons. Use it with your own media and sources you are authorized to access. See the [Disclaimer](#disclaimer).
> Harbor for Android is a free, not-for-profit fork of [Harbor](https://github.com/Harborofficial/Harbor), the desktop app. Found a bug or have an idea? Please [open an issue][issues] so it can be fixed for everyone.

ATTENTION: HARBOR DOES NOT AND WILL NOT ASK YOU FOR DONATIONS! If someone claims to be us and asks you for donations, IT IS NOT US. Want to donate to a good cause? Consider the National Pediatric Cancer Foundation (https://nationalpcf.org/), Electronic Frontier Foundation (https://www.eff.org/), or St. Jude's (https://www.stjude.org/). You can also find a charity at https://www.charitynavigator.org/.
<br/>
<br/>
HARBOR IS AN OPEN CONCEPT AND NOT AN ENTITY. WE DO NOT PROFIT OR ACCEPT MONEY FOR IT. WE DO NOT PROVIDE ANY CONTENT OR TELL YOU HOW TO DO IT. IT IS JUST CODE ON A REPO. ITS CONTRIBUTORS ARE NOT RESPONSIBLE FOR WHAT YOU DO WITH IT OR WHAT STREMIO ADDONS AND SOURCES YOU ALREADY HAVE. FOLLOW ALL LAWS OF YOUR JURISDICTION.
<br/>
<br/>

<details>
<summary><kbd>Table of contents</kbd></summary>

<br/>

- [Why Harbor for Android](#why-harbor-for-android)
- [Screenshots](#screenshots)
- [Feature Tour](#feature-tour)
- [Privacy](#privacy)
- [Install](#install)
- [Configuration](#configuration)
- [Build from source](#build-from-source)
- [FAQ](#faq)
- [Contributing](#contributing)
- [Disclaimer](#disclaimer)
- [Acknowledgements](#acknowledgements)
- [License](#license)

</details>

<br/>

## Why Harbor for Android

**Harbor for Android** brings Harbor to phones, tablets, and Android TV as a native app, not a web view. Out of the box it runs on Cinemeta. Add a free TMDB key and it grows into a full companion for finding and watching what you love.

- **One app, three layouts.** On phones, a tall poster hero and a bottom bar with Home, Discover, Movies, Shows, and More (Anime, Manga, eBooks, Plugins, Live TV), with Search and your picture floating at the top; on tablets, a side bar when held sideways and the bottom bar when upright; on Android TV, Harbor's Big Picture layout with the menu across the top or down the left side, driven entirely by the remote.
- **Arrange it your way.** One list, Customize navigation, orders, shows, or hides every page in the bottom bar, the More menu, the profile menu, and the tablet side bar.
- **A search that gets to the point.** A Top Match card, filters with counts, and exact names first, plus a quick search window on phones and tablets.
- **Posters in your language.** Posters, title logos, and stories use the language you choose, then English, then the title's own. Anime too.
- **People and awards.** Tap anyone in the cast or crew for their photo, biography, awards, and filmography. Every award (Oscars, Emmys, Golden Globes, BAFTA, Cannes and more) has its own page of winners and nominees by year.
- **A native player.** Media3 with your device's own hardware decoders for films and shows, and mpv for anime, styled subtitles, shaders, and Anime4K upscaling. Harbor picks the right one, moves to the other when a video won't play, and lets you choose yourself. On Android TV, Media3 plays everything it can and mpv the rest. Subtitle styling, your own subtitle font, skip intro, picture-in-picture, and casting are there too.
- **Subtitles that time themselves.** Auto sync first checks your subtitle against the subtitles stored inside the video (in about a second, accurate to a few milliseconds), then against other subtitles for the same release, and finally by listening to the dialogue on the device with Whisper or Moonshine. A subtitle made for another cut is swapped for one that fits. Live sync and manual offsets are there too.
- **Harbor's stream ranking.** The same Rust core as Harbor on the desktop parses every stream, filters out fakes, and ranks the best sources first, with "Cached on" labels for your debrid service. Show them as a Stremio-style list or as Condensed, with a top pick first, on phones, tablets, and TV.
- **Subtitles done right.** Subtitles from your addons, from OpenSubtitles, SubDL, SubSource, and Wyzie, and from CloudStream plugins on their own streams, named the way Harbor PC names them, filtered to your languages, and ranked by how well they match your file.
- **Manga and eBooks.** On phones and tablets: Tachiyomi/Mihon extensions, Harbor plugins and Mangayomi sources for manga, with a Mihon-style reader and upscaler, and your library restored from a Mihon or Tachiyomi backup; eBook sources, EPUB and PDF import, a page-curl reader, read-aloud, and DeepSeek translation.
- **CloudStream plugins.** Install CloudStream plugins, browse them on the Plugins page, and their links join a title's sources page beside your addons.
- **Your servers and your torrents.** Plex, Jellyfin, and Emby, found on your Wi-Fi by themselves, with progress synced back. Harbor PC's own torrent engine plays torrent sources without a debrid service.
- **Posters that tell you more.** Award pills (Oscar, Emmys, Saturns and more), NEW and IN CINEMA tags, and IMDb and Simkl scores on every poster.
- **Never miss an episode.** A month calendar with posters, reminders for new episodes and seasons, and optional Android notifications.
- **Profiles for the whole house.** Several profiles, each with its own library, progress, settings, and PIN, plus kids profiles with an age filter and a daily watch-time limit.
- **Sync what you already use.** Sign in to Stremio for your addons and library, and connect Trakt, Simkl, AniList, MyAnimeList, or Letterboxd to keep your history and ratings in step.
- **Share with friends.** Discover other Harbor users, share and save lists, and look back on what you watched with Wrapped.
- **Send to a TV.** Set up Harbor on a TV from your phone: sign-ins, settings, lists, and progress go straight over your home network.
- **Speaks your language.** The whole app in English and 15 more languages, on phones, tablets, and TV, right to left for Arabic.
- **Updates itself.** Harbor checks GitHub for a new version and installs the right APK for your device when you say so.

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Screenshots

<table>
<tr>
<td width="33%" align="center">
<img src="/docs/media/android/phone-home-10241.jpg" width="100%"><br/>
<sub><b>Phone</b> &middot; Home, with a full-height poster and the title's logo.</sub>
</td>
<td width="33%" align="center">
<img src="/docs/media/android/phone-search-10241.jpg" width="100%"><br/>
<sub><b>Phone</b> &middot; Search, with a Top Match card and filters.</sub>
</td>
<td width="33%" align="center">
<img src="/docs/media/android/phone-title-10241.jpg" width="100%"><br/>
<sub><b>Phone</b> &middot; A title's page, with its scores and awards.</sub>
</td>
</tr>
<tr>
<td width="33%" align="center">
<img src="/docs/media/android/phone-more-10241.jpg" width="100%"><br/>
<sub><b>Phone</b> &middot; More opens Anime, Manga, eBooks, Plugins, and Live TV.</sub>
</td>
<td width="33%" align="center">
<img src="/docs/media/android/phone-menu-10241.jpg" width="100%"><br/>
<sub><b>Phone</b> &middot; Your picture opens Profile, Library, Calendar, Downloads, and Settings.</sub>
</td>
<td width="33%" align="center">
<img src="/docs/media/android/phone-navigation-10241.jpg" width="100%"><br/>
<sub><b>Phone</b> &middot; Customize navigation: drag to reorder, tap the eye to show or hide.</sub>
</td>
</tr>
</table>

<table>
<tr>
<td width="50%" align="center">
<img src="/docs/media/android/tablet-search-10241.jpg" width="100%"><br/>
<sub><b>Tablet</b> &middot; Search results, with award pills and scores on every poster.</sub>
</td>
<td width="50%" align="center">
<img src="/docs/media/android/tablet-title-10241.jpg" width="100%"><br/>
<sub><b>Tablet</b> &middot; The details page with the title's own logo.</sub>
</td>
</tr>
<tr>
<td width="50%" align="center">
<img src="/docs/media/android/tv-home-10241.jpg" width="100%"><br/>
<sub><b>Android TV</b> &middot; Big Picture Home, with the menu across the top or down the left side.</sub>
</td>
<td width="50%" align="center">
<img src="/docs/media/android/tv-title-10241.jpg" width="100%"><br/>
<sub><b>Android TV</b> &middot; A title's page, made for the remote.</sub>
</td>
</tr>
</table>

<table>
<tr>
<td width="37%" align="center">
<img src="/docs/media/android/tablet-upright-10241.jpg" width="100%"><br/>
<sub><b>Tablet</b> &middot; Held upright, with the bottom bar.</sub>
</td>
<td width="63%" align="center">
<img src="/docs/media/android/tv-arabic-10241.jpg" width="100%"><br/>
<sub><b>Android TV</b> &middot; Harbor in Arabic, laid out right to left. One of 16 languages.</sub>
</td>
</tr>
</table>

<br/>

## Feature Tour

<table>
<tr>
<td width="33%" valign="top">

**Browse and discover**

Home, Discover, Movies, Shows, Anime, Manga, eBooks, Plugins, Live TV, Library, Collections, Calendar, and Downloads. Cinemeta rows out of the box, curated lists, Top 10 rows, genre tiles, and richer rows with a TMDB key.

</td>
<td width="33%" valign="top">

**Play anything**

Media3 and mpv, picked for each video. Subtitle and audio panels, Auto sync and live sync, skip intro, next episode, picture-in-picture, casting, and downloads for watching offline.

</td>
<td width="33%" valign="top">

**Make it yours**

Profiles and kids mode, app and poster languages, poster badges, accent colour and fonts, the home rows you want, and the pages you want in the order you want.

</td>
</tr>
</table>

| Area           | What you get                                                                                                                                             |
| -------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Home**       | A rotating hero, Continue Watching, Top 10 on Stremio, and Harbor PC's rows: Popular Movies, Trending Series, Action Hits, Sci-Fi & Fantasy, and more    |
| **Search**     | A Top Match card, filters with counts for movies, shows, and anime, exact names first, and a quick search window on phones and tablets                    |
| **Details**    | The title's logo, IMDb and Simkl scores, awards, cast and crew, seasons and episodes, trailers, and your lists                                           |
| **People**     | Photo, biography, awards, Known For, and the full filmography by role, sortable by popularity, rating, or newest (needs a TMDB key)                     |
| **Awards**     | 18 awards with their winners by year, headline winners as posters, and every category with its nominees                                                 |
| **Streams**    | Sources from your addons and CloudStream plugins ranked by Harbor's Rust core, quality and size tags, "In TorBox" / "Cached on" labels, Stremio-style or Condensed layout, and built-in torrent streaming |
| **Player**     | Media3 or mpv, picked for each video, subtitle search, styling and your own fonts, audio tracks (add your own dub), playback speed, picture-in-picture, and casting  |
| **Auto sync**  | Times a subtitle against the video's own subtitle tracks, other subtitles for the same release, or the dialogue itself (Whisper / Moonshine, on device)   |
| **Manga**      | Tachiyomi/Mihon extensions, Harbor plugins and Mangayomi sources, stores, a Mihon-style reader with zoom and long strip, a page upscaler, and restore from a Mihon backup (phones and tablets) |
| **eBooks**     | Extension repositories and sources, EPUB/PDF import, shelves and collections, page-curl reading, bookmarks and notes, read-aloud, and translation (phones and tablets) |
| **Plugins**    | CloudStream plugins with their own pages, sources page, and subtitles                                                                                     |
| **Calendar**   | A month grid with posters, what's out each day, and reminders for new episodes and seasons                                                                |
| **Notifications** | A list in the app and optional Android notifications for new episodes, messages, community, and app updates (phones and tablets)                       |
| **Library**    | Harbor PC's Library with history, lists, favorites, local files, and Trakt, Simkl, AniList, MAL, Letterboxd, PublicMetaDB, and TorBox tabs                |
| **Servers**    | Plex, Jellyfin, and Emby: found on your Wi-Fi, browse and play with subtitles, fix matches, and progress synced back                                     |
| **Android TV** | Harbor's Big Picture layout with the menu on top or on the left, an on-screen keyboard for search, and settings and panels built for the remote          |
| **Accounts**   | Stremio, Harbor account, Trakt, Simkl, AniList, MyAnimeList, and Letterboxd, with ratings, comments, and transfers between trackers                      |
| **Profiles**   | Profiles with PINs, kids mode with age filter and daily limit, discover other users, shared lists, and Wrapped                                           |
| **Settings**   | Profiles, languages, subtitles and subtitle timing, player, poster badges, streaming services, navigation, keys, backups, and updates                     |

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Privacy

- **No telemetry.** Harbor collects no analytics and sends nothing home.
- **Your keys stay local.** TMDB, RPDB, tracker, DeepSeek, media-server, and debrid credentials live on your device.
- **Speech stays on the device.** When Auto sync listens to the dialogue, Whisper or Moonshine runs on your phone or TV; no audio is uploaded.
- **Send to a TV stays at home.** It goes over your own network, sealed with the code the TV shows.
- **You choose your sources.** What metadata and streams Harbor sees is entirely set by the addons and services you configure.

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Install

Download the latest APK from the [Releases page][releases].

| Device                                     | APK                                      |
| ------------------------------------------ | ---------------------------------------- |
| **Phones and tablets** (64-bit ARM)        | `Harbor_<version>_android.apk`           |
| **Android TV and TV boxes** (32-bit ARM)   | `Harbor_<version>_android-armv7.apk`     |
| **Not sure?** Works on any device; bigger  | `Harbor_<version>_android-universal.apk` |

Harbor needs Android 8.0 or newer. Android asks once to allow installs from your browser or file manager. After that, Harbor finds new versions by itself, or you can check in **Settings > Updates**.

> [!NOTE]
> **On Android 9** (many TVs and TV boxes), Harbor 1.0.24 and older can't install updates from inside the app. Download the newest APK and install it over the app you have, once. Don't uninstall: your accounts and settings stay.

**Out of the box, Harbor lets you browse Cinemeta's metadata catalog.** Playback requires your own media or a configured source you are authorized to access. Adding a free **TMDB key** in Settings is optional and unlocks richer rows. Your installed Stremio addons come in automatically when you sign in.

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Configuration

All keys and preferences live in **Settings** and stay on the device.

| Setting           | Default      | What it does                                                           |
| ----------------- | ------------ | ---------------------------------------------------------------------- |
| `Stremio sign in` | signed out   | Your addons, library, and Continue Watching                            |
| `TMDB API key`    | none         | Trending, in theaters, top rated, per service rows, and richer details |
| `RPDB API key`    | none         | Rating overlays on posters                                             |
| `Debrid keys`     | none         | Real-Debrid, AllDebrid, Premiumize, Debrid-Link, TorBox, Offcloud      |
| `Trackers`        | disconnected | Trakt, Simkl, AniList, MAL, Letterboxd: scrobbling, lists, history     |
| `Subtitle timing` | Auto sync off | Auto sync, and an on-device speech model (Whisper Tiny or Moonshine)  |
| `Customize navigation` | chosen at setup | Order, show, or hide the pages in the bars and menus          |
| `Source picker`   | chosen at setup | Stremio-style list or Condensed, and instant play or picking a source |
| `Player engine`   | Automatic    | Media3 for films and shows, mpv for anime and shaders, or choose one   |
| `Poster & logo language` | device | Which language posters, backdrops, and title logos are in              |
| `App language`    | device       | English and 15 more languages                                          |

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Build from source

You need JDK 21, the Android SDK and NDK, and Rust with the Android targets (the build compiles Harbor's Rust core for each ABI).

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
```

```bash
./android-native/gradlew -p android-native assembleDebug
```

Release builds (`assembleRelease`) make one APK per ABI plus a universal APK, in `android-native/app/build/outputs/apk/release/`. They are signed only when you provide your own signing key.

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## FAQ

**Does Harbor provide content?**
No. Harbor hosts and indexes nothing. It is a client for the Stremio addon protocol, with a metadata catalog for discovery. Playback depends on your own media and the addons and services you configure. Only use sources you are authorized to access.

**Do I need a TMDB key?**
No. Harbor works out of the box on Cinemeta. A free TMDB key is recommended because it unlocks more rows and richer details.

**Which APK do I need?**
Phones and tablets: `Harbor_<version>_android.apk`. Android TV: `-armv7`, since most TVs run 32-bit Android. If you are not sure, take the universal APK; it works everywhere.

**Will it use the TV layout on my TV?**
Yes. Harbor switches to the TV layout by itself on Android TV and Google TV devices.

**The update downloads on my TV but nothing installs. Why?**
That is a bug on Android 9 in older versions. Install the newest APK over the app once, and updates work from inside Harbor again. You don't need to uninstall.

**Is Harbor affiliated with Stremio?**
No. Harbor is an independent open source client built on the open Stremio addon protocol.

**Do I need a debrid account?**
No. Debrid integrations are optional; use them only for content you are authorized to access and in accordance with the service's terms.

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Contributing

Contributions are very welcome, whether that is code, a bug report, or a translation fix.

1. Fork the repo and clone your fork.
2. Follow [Build from source](#build-from-source) to get a debug build running.
3. Create a branch, make your change, and check it on a phone or emulator (and a TV if your change touches the TV layout).
4. Open a pull request with a clear description of what changed and why, with screenshots for UI work.

Found a bug? Open an [issue][issues] with steps to reproduce, or use **Settings > Help & about > Report a problem** in the app.

Questions, help or ideas? Join the [Discord server][discord].

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Disclaimer

> [!IMPORTANT]
> Harbor is an independent, open source media player and a client for the open Stremio addon protocol. It is not affiliated with, endorsed by, or associated with Stremio Ltd. Harbor hosts no media, indexes no media, and ships no content addons. It provides no streams of its own and does not endorse piracy or unauthorized access to copyrighted content. Use Harbor only with media you own or are otherwise authorized to access. You choose which addons and sources to configure, and you are responsible for ensuring that your use complies with the laws of your jurisdiction and with the terms of any service you connect.

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## Acknowledgements

Harbor for Android stands on the shoulders of a generous open ecosystem.

- **[Harbor](https://github.com/Harborofficial/Harbor)** and its contributors, for the desktop app, its design, its translations, and the Rust core this app is built from.
- The **Stremio addon protocol** and the **Stremio** team, for an open, well designed standard worth building on.
- **Cinemeta** and the wider **addon community**, whose work makes the experience possible out of the box.
- **TMDB**, **Trakt**, **Simkl**, **RPDB**, **Kitsu**, and **Wikidata** for the metadata that brings catalogs to life.
- **mpv**, **AndroidX Media3**, and **Jellyfin's FFmpeg decoder** for playback, and the **Anime4K** project for its upscaling shaders.
- **whisper.cpp** and **Moonshine** for on-device speech recognition in Auto sync.
- **Tachiyomi**, **Mihon**, **Mangayomi**, and **CloudStream** and their extension communities.
- **Kotlin**, **Jetpack Compose**, **OkHttp**, **Coil**, and **Rust** for the foundation.
- **OpenSubtitles**, **SubDL**, **SubSource**, **Wyzie**, and **TheIntroDB** for subtitles and skip data.

Thank you to everyone, named and unnamed, whose open work Harbor builds upon.

<p align="right"><a href="#readme-top">&#9650; back to top</a></p>

## License

[MIT](./LICENSE) &copy; 2026 Harbor contributors, and &copy; 2026 9vsv6 for Harbor for Android. Free Speech!

Harbor for Android includes GPL components (FFmpeg, Jellyfin's decoder, NewPipeExtractor), so anyone you share the APK with is entitled to its source code: it is all in this repository.

<br/>

<div align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="/docs/media/harbor-mark.svg">
  <img src="/docs/media/harbor-mark.svg" width="48">
</picture>
<br/><br/>
<sub>Built with care for the people who love good cinema and an open web. <a href="#readme-top">&#9650; back to top</a></sub>
</div>

<!-- reference links -->

[releases]: https://github.com/9vsv6/Harbor/releases
[issues]: https://github.com/9vsv6/Harbor/issues
[discord]: https://discord.gg/sWYxWXfNnB
[license]: ./LICENSE
[kotlin]: https://kotlinlang.org/
[compose]: https://developer.android.com/compose
[rust]: https://www.rust-lang.org/

<!-- badges -->

[badge-version]: https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2F9vsv6%2FHarbor%2Fandroid%2F.github%2Fbadges%2Fandroid-version.json&style=for-the-badge
[badge-downloads]: https://img.shields.io/github/downloads/9vsv6/Harbor/total?style=for-the-badge&label=downloads&color=D9A441&labelColor=1a1a1a
[badge-license]: https://img.shields.io/badge/license-MIT-D9A441?style=for-the-badge&labelColor=1a1a1a
[badge-kotlin]: https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=1a1a1a
[badge-compose]: https://img.shields.io/badge/Jetpack%20Compose-UI-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white&labelColor=1a1a1a
[badge-rust]: https://img.shields.io/badge/core-Rust-DEA584?style=for-the-badge&logo=rust&logoColor=white&labelColor=1a1a1a
[badge-discord]: https://img.shields.io/badge/Discord-join-5865F2?style=for-the-badge&logo=discord&logoColor=white&labelColor=1a1a1a
[badge-platforms]: https://img.shields.io/badge/Phone%20%C2%B7%20Tablet%20%C2%B7%20Android%20TV-8a8a8a?style=for-the-badge&labelColor=1a1a1a
