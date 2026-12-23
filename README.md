# Home Dashboard

A wall display for your home, written in Kotlin with Compose for Desktop. It shows a big clock, the current
weather, a rain radar, US weather alerts, a hurricane page, news headlines and a storm-prep checklist. It runs on Windows and
is meant to run on Linux too, including a Raspberry Pi (see "Known limits").

No account, no API key, no tracking.

> **Personal project, provided as is.** I built this for my own wall screen, with a lot of help from AI coding
> tools. It works for me, but it has not been tested widely. Do not rely on it for safety: for warnings and
> evacuation orders, use official sources. No warranty, no support promise. See [LICENSE](LICENSE).

## Screenshots

Taken with the app's own screenshot mode for the test city (Tampa, Florida) with default settings.
[Weather data by Open-Meteo.com](https://open-meteo.com/), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

![Status screen, dark theme](docs/screens/01_status_dark.png)

| | |
|---|---|
| ![Status screen, light theme](docs/screens/01_status_light.png) | ![Hourly graph](docs/screens/02_hourly.png) |
| ![Daily forecast](docs/screens/03_daily.png) | ![Tropics page](docs/screens/04_tropics.png) |
| ![Alerts](docs/screens/05_alerts.png) | ![News](docs/screens/06_news.png) |
| ![Prep checklist](docs/screens/07_prep.png) | ![Settings](docs/screens/08_settings.png) |

![Radar page](docs/screens/09_radar.png)

To retake them: set `HOME_DASHBOARD_HOME` to an empty scratch folder and run
`.\gradlew :desktop:run --args="--shots=<output folder> --location=27.95,-82.46,Tampa"`.

## What it shows

* **Status screen**: clock, current conditions, alert banner, next 12 hours, tropical storm summary.
* **Hourly**: graph of temperature, rain chance, wind and gusts for 3 to 10 days (about 6 with the weather-service source).
* **Daily**: up to 16 days (7 with the weather-service source), with sunrise and sunset.
* **Radar**: an animated loop of the last hour of rain radar around home, and a wider map that shows what is
  on the way (US only, see "Radar" below).
* **Tropics**: active storms from the US National Hurricane Center, distance from home, outlook maps.
* **Alerts**: active US National Weather Service alerts for your location, checked every 2 minutes.
* **News**: headlines from the RSS/Atom feeds you list.
* **Prep list**: an editable hurricane checklist with notes.
* **Settings**: location, units, feeds, theme, full-screen (kiosk) mode.

All times are shown in the time zone of the location you set, not the computer's.

Alerts, the radar and the tropics page only cover the United States and nearby waters. The forecast works
worldwide. For a place outside the US the Alerts and Radar pages say so and the app stops asking for them.

When a refresh fails, the last data stays on screen with a warning that says how old it is. A failed fetch is
tried again after a minute, then at growing gaps up to the normal interval. The home screen shows a strip
("Alerts not updated since ...") whenever the alert list is not current. In such an old list:

* An alert whose end time has passed is left out of the banner and of the count and colour of the Alerts tab, and
  is marked "End time passed". It may have been extended since then, which the app cannot know.
* An alert for which the weather service gives no end time ("until further notice", as with many floods and with
  hurricane warnings) stays in all three. When its message has run out, the list says that it may still be in effect.

So check weather.gov whenever that strip is there.

## Radar

The Radar page shows two maps with home in the middle (a blue marker labelled "Home"): one about 190 miles
(300 km) across with distance rings at 25 and 50 miles, and one about 1,120 miles (1,800 km) across with a ring
at 250 miles. Both play the same loop: up to seven pictures from the last hour, ten minutes apart, ending with
the newest one, which stays on screen a little longer before the loop cuts back to the oldest. The time of the
newest picture and its age are written next to the maps, in the time zone of your location. The page arranges
itself for the window: maps side by side on a wide screen, one above the other on an upright one. In squarer
windows (1920x1200 or 1280x1024, for example) the time and the loop marks sit under the close map and the colour
key under the wider one. A small window with large text (1024x600 at 140 %, for example) has no room for all of it:
there the page shortens the note and leaves out the wider map.

* **Source**: the MRMS base-reflectivity mosaic of NOAA / the US National Weather Service, fetched as map
  pictures (WMS) from `opengeo.ncep.noaa.gov`. The background map is USGS Topo from The National Map
  (`basemap.nationalmap.gov`). No key and no account. In the dark theme the map colours are inverted by the app.
* **Coverage**: the contiguous United States, Alaska, Hawaii, Puerto Rico and Guam. Near the edge of an area
  (the Canadian border, for example) part of the wide map stays empty. Elsewhere the page says that there is no
  radar and downloads nothing.
* **When it downloads**: only while the Radar page is on screen, every 5 minutes (5 to 10 in Settings; a longer
  interval in `config.json` is treated as 10).
  Opening the page loads about 1.4 MB the first time, most of it the two background maps; after that a refresh
  fetches the list of picture times and one new picture per map, about 0.1 MB with a lot of rain on the map and
  less otherwise (measured on one rainy evening). A failed download is tried again after a minute, like
  everything else.
* **Old pictures never look live**: if a refresh fails or is overdue, or the newest picture is more than
  20 minutes old, the loop stops on the newest picture, the rain turns grey and a bar says how old it is and
  why. The radar service is only named as the cause when the picture was already that old when it was fetched.
* **Memory**: at most 8 pictures per map are kept, each decoded once and freed as soon as it leaves the loop.
  Closing the page frees all of them.
* **Without a graphics card** (software rendering): the dark map and the grey "not current" picture are
  prepared once instead of on every screen frame, so the page costs about as much to draw as the others.
* **Off switch**: Settings → Radar hides the tab; nothing is downloaded for it then.

Radar shows rain and snow in the air, which is not always what reaches the ground, and it can show echoes that
are not rain. For warnings use the Alerts page and official sources.

## Build and run

You need a **JDK 21** to build (for example Eclipse Temurin 21). Point `JAVA_HOME` at it. Java 17 is enough to
run the portable package, but not to build: with only an older JDK installed, Gradle stops with an error like
"Cannot find a Java installation ... matching: {languageVersion=21}" and "toolchain download repositories have
not been configured". Installing a JDK 21 fixes it.

Windows (PowerShell or cmd):

```
.\gradlew :core:test :desktop:test    run the tests
.\gradlew :desktop:run          start the app
```

On Linux and macOS write `./gradlew` instead of `.\gradlew`.

The first build needs internet: the wrapper downloads Gradle and the libraries (several hundred MB) and takes a
few minutes. If a build fails with a Gradle or Kotlin daemon error ("daemon disappeared", "could not connect to
Kotlin compile daemon"), run it again, or add `--no-daemon`.

Packages:

```
.\gradlew :desktop:createDistributable :desktop:windowsZip    Windows app folder + zip (bundles its own Java runtime)
.\gradlew :desktop:portableTar                                plain jars + start scripts for Linux x64/arm64 and Windows (needs Java 17+)
```

The results land in `desktop/build/dist` and `desktop/build/portable`.

These packages bundle third-party software (a Java runtime with Microsoft's C and C++ runtime files in the
Windows zip; Kotlin, Compose/Skia, Ktor, OkHttp, kotlinx, JNA and slf4j in both). [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) lists every bundled
library with its licence and says where the full texts are. The build puts it and `LICENSE` into the Windows zip
and the portable package (not into the bare app folder). If you pass a package on to others, keep those two files
with it, add the licence texts that the notices only link to, and for the Windows zip say which JDK you built it
with. No built packages are published here.

Install from a package:

* Windows: `powershell -ExecutionPolicy Bypass -File install_windows.ps1 -Install` from the unpacked folder.
  It adds Start Menu and Desktop shortcuts.
* Ubuntu, Debian, Raspberry Pi OS: `tar xzf HomeDashboard-portable-1.0.0.tar.gz && cd HomeDashboard && ./install_linux.sh`.
  The script uses `sudo apt-get` to install a Java runtime with desktop support (21, 17 or the system's default,
  the first one that is offered; none if Java 17 or newer is there) and a few libraries, then adds a menu entry.
  **Untested so far:** nobody has let it install anything yet. Only its decisions were checked, with a stand-in
  for `sudo` that does nothing, among others on a Raspberry Pi with Ubuntu 24.04.

Keys: F11 full screen on/off, Esc leave full screen, F5 refresh everything, Ctrl+1 to Ctrl+9 switch tabs
(in the order of the tab bar).

## Set your location

On first start the app asks for a city or ZIP code and lets you pick from the matches; the text you type goes to
the place search of Open-Meteo. Nothing is guessed or looked up before you do that. You can change it later in
**Settings**, where you can also type coordinates.

Your coordinates (rounded to 4 decimals) are sent to the weather services listed below so they can answer.
The radar and map services get less: the corners of two map areas around a point rounded to 2 decimals (about 1 km).
They are stored only in the config file on your computer.

## Set your news feeds

**Settings → News feeds**: add, remove or switch off any RSS or Atom feed by URL. The defaults are NPR News,
BBC News, the National Hurricane Center and the Storm Prediction Center. Tracking parameters are stripped
from article links.

## Config files

Settings are saved in `config.json` in the data folder:

* Windows: `%LOCALAPPDATA%\HomeDashboard`
* Linux: `~/.local/share/home-dashboard`
* or wherever the `HOME_DASHBOARD_HOME` environment variable points
* or `data` next to the app, if a file named `portable.txt` sits next to the app

Main fields: `location` (name, lat, lon, timezone), `weatherSource` (`open-meteo` or `nws`), `units`,
`refresh` (minutes), `secondTimeZone`, `clock24h`, `hourlyHours`, `dailyDays`, `feeds`, `notifyWarnings`,
`outlookBasins`, `radar` (show the Radar tab), `theme`, `kiosk`, `textScale`, `softwareRendering`. The prep checklist is in `prep.json`.

If you edit `config.json` by hand and it can no longer be read, the app starts with default settings, keeps
your file as `config.json.bad` and shows a warning bar that says so. The same bar appears when a file cannot be
saved.

## What leaves your computer

| What | Service | Sent |
|---|---|---|
| Forecast (default) | Open-Meteo | coordinates |
| Forecast (optional, US) | US National Weather Service, `api.weather.gov` | coordinates |
| Air quality, UV | Open-Meteo | coordinates |
| Alerts | US National Weather Service | coordinates |
| Radar pictures (only while the Radar page is open) | NOAA, `opengeo.ncep.noaa.gov` | the corners of two map areas centred within about 1 km of home |
| Radar background map (once per location and start) | US Geological Survey, `basemap.nationalmap.gov` | the same two map areas |
| Storms and outlook maps | US National Hurricane Center | nothing about you |
| News | the feeds you list | nothing about you |
| City / ZIP search | Open-Meteo geocoding | the text you type |

Like any website, each of these services also sees your IP address. Every request carries the same User-Agent,
`home-dashboard (github.com/gainey666/home-dashboard)`, because the National Weather Service asks apps to identify
themselves. It is the same for every install.

## Code layout

* `core/`: data and logic with no UI (network calls, parsers, alert sorting, sun and moon, config files).
* `ui/`: the Compose screens, usable as a library: `HomeDashboard(controller, platform, state)`.
* `desktop/`: the window app, tray notifications and packaging scripts.

## Known limits

* Linux has only had a smoke test: on one Raspberry Pi 4 with 8 GB of memory (arm64, Ubuntu 24.04, OpenJDK 17) the
  portable package loaded live data and drew every page without a display, and its window ran for ten minutes on a
  virtual display with software rendering. At its peak it took about 280 MB of memory for drawing all pages and
  about 330 MB in the window with the Radar page open. It has not been run on a real screen there, nor on a Pi with
  less memory, and Linux x64 has not been tried at all.
* The pages need a screen of about 1366x768 at normal text size, a bigger one for larger text. If a weather warning
  leaves too little room, the status screen draws the clock and the current weather smaller, down to half size. In a
  much smaller window (1024x600 with a warning, for example) that is not enough and their lowest lines are cut off.
  The Daily page squeezes its last columns in a narrower window; at a width of 1024 they cannot be read. The Radar
  page may leave out the wider map in a small window.
* The "Appliances" box on the status screen is an empty slot for your own code; it shows a placeholder. A window
  less than about 900 pixels high leaves the empty box out.
* "Next advisory" on the tropics page is an estimate from the hurricane center's usual schedule.
* Pollen data only exists for Europe, so it is hidden elsewhere.

## Credits

The MIT licence covers this code, not the data. Each service below has its own terms, which can change; the
links go to the service's own page. Checked in December 2026.

* Weather, air quality and geocoding: [Weather data by Open-Meteo.com](https://open-meteo.com/), under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
  The free API is for non-commercial use only, with limits of 10,000 calls a day, 5,000 an hour and 600 a
  minute; a site or app with advertising or subscriptions counts as commercial and needs their paid plan. See
  [their terms](https://open-meteo.com/en/terms). With default settings one install sends roughly 120 requests
  a day (forecast every 15 minutes, air quality every hour).
  [Their licence page](https://open-meteo.com/en/licence) **requires** a link to Open-Meteo next to every place
  that shows its data. The app has that link on the Home, Hourly and Daily pages and under the results of the
  place search, and names the licence in Settings; keep it there if you change the app. The app rounds the values
  and turns them into short hints (rain in the next hour, what to wear); those are not Open-Meteo's words.
* Place names in the city search: [GeoNames](https://www.geonames.org/), Creative Commons Attribution, served
  through Open-Meteo.
* Alerts, US forecasts and tropical storm data: NOAA, the US National Weather Service (`api.weather.gov`) and
  the National Hurricane Center. The weather service describes its API data as open data, free to use for any
  purpose, asks every app to send a User-Agent that identifies it, and does not publish its rate limit
  ([API documentation](https://www.weather.gov/documentation/services-web-api)). NWS material is in the public
  domain unless marked otherwise, must not be changed and then presented as official, and the NWS name and
  emblem must not be used in a way that suggests endorsement ([NWS disclaimer](https://www.weather.gov/disclaimer)).
  This project is not affiliated with or endorsed by NOAA or the NWS.
* Radar imagery: NOAA / National Weather Service MRMS base reflectivity, from NOAA's map server
  `opengeo.ncep.noaa.gov`. The service lists no fees and no access constraints and has no terms page of its own,
  so this project goes by the NWS disclaimer above. The app draws distance rings, labels and a home marker over
  the pictures, blends one into the next, and turns them grey when they are not current. What you see on the page
  is therefore not an official product.
* Radar base map: USGS Topo from The National Map. Map services and data available from U.S. Geological Survey,
  National Geospatial Program; they are [free and in the public domain](https://www.usgs.gov/faqs/what-are-terms-uselicensing-map-services-and-data-national-map),
  and USGS asks for that credit line. In the dark theme the app inverts the colours of the map. Not affiliated
  with or endorsed by USGS.
* News: the default feeds belong to their publishers.
  * NPR allows its feeds on a personal site or in a personal application, for noncommercial use: unchanged, with
    "NPR" named next to them and links that lead straight to the story. See "Content Feeds" and "Use of Content"
    in [NPR's terms of use](https://www.npr.org/about-npr/179876898/terms-of-use).
  * The BBC lets you add its News feed to your own website or social media account, if it is not changed and is
    credited to "BBC News" with a link in a prominent place nearby. Its terms do not mention apps, and business
    use needs the BBC's permission. See section 15 of the
    [BBC terms](https://www.bbc.co.uk/usingthebbc/terms-of-use/#15metadataandrssfeeds).
  * The National Hurricane Center and Storm Prediction Center feeds are NWS material (see above).

  What the app does with them: every headline stands with the name of its feed ("NPR News", "BBC News") and opens
  the publisher's page when you click it. Headlines and summaries are shown as plain text, long ones are cut, and
  tracking parameters are removed from the links; read strictly, "unchanged" may not allow even that. Whether your
  use is allowed is between you and the publisher: check their terms, or replace the feeds in Settings.
* Built with Kotlin, Compose Multiplatform, Ktor, OkHttp, kotlinx.serialization and JNA. Full list and
  licences: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
* The Gradle wrapper files (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`) come from the
  [Gradle](https://gradle.org/) project and are under the Apache License 2.0.

The test files under `core/src/test/resources/fixtures` are recorded responses from Open-Meteo and NOAA for
Tampa, Florida, plus hand-written sample news feeds and a hand-written radar time list. The radar tests use
made-up pictures; no radar or map imagery is stored in the repository apart from the screenshot above.

## Licence

MIT. See [LICENSE](LICENSE).

## Support

If this is useful to you, you can support the work on [Patreon](https://www.patreon.com/c/gainey666) or leave a [one-time tip](https://streamlabs.com/gainey666/tip).

Donations are optional and do not unlock anything in the app.
