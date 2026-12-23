# Home Dashboard

A wall display for your home, written in Kotlin with Compose for Desktop. It shows a big clock, the current
weather, US weather alerts, a hurricane page, news headlines and a storm-prep checklist. It runs on Windows and
is meant to run on Linux too, including a Raspberry Pi (see "Known limits").

No account, no API key, no tracking.

> **Personal project, provided as is.** I built this for my own wall screen, with a lot of help from AI coding
> tools. It works for me, but it has not been tested widely. Do not rely on it for safety: for warnings and
> evacuation orders, use official sources. No warranty, no support promise. See [LICENSE](LICENSE).

## Screenshots

Taken with the app's own screenshot mode for the test city (Tampa, Florida) with default settings.

![Status screen, dark theme](docs/screens/01_status_dark.png)

| | |
|---|---|
| ![Status screen, light theme](docs/screens/01_status_light.png) | ![Hourly graph](docs/screens/02_hourly.png) |
| ![Daily forecast](docs/screens/03_daily.png) | ![Tropics page](docs/screens/04_tropics.png) |
| ![Alerts](docs/screens/05_alerts.png) | ![News](docs/screens/06_news.png) |
| ![Prep checklist](docs/screens/07_prep.png) | ![Settings](docs/screens/08_settings.png) |

To retake them: set `HOME_DASHBOARD_HOME` to an empty scratch folder and run
`.\gradlew :desktop:run --args="--shots=<output folder> --location=27.95,-82.46,Tampa"`.

## What it shows

* **Status screen**: clock, current conditions, alert banner, next 12 hours, tropical storm summary.
* **Hourly**: graph of temperature, rain chance, wind and gusts for 3 to 10 days (about 6 with the weather-service source).
* **Daily**: up to 16 days (7 with the weather-service source), with sunrise and sunset.
* **Tropics**: active storms from the US National Hurricane Center, distance from home, outlook maps.
* **Alerts**: active US National Weather Service alerts for your location, checked every 2 minutes.
* **News**: headlines from the RSS/Atom feeds you list.
* **Prep list**: an editable hurricane checklist with notes.
* **Settings**: location, units, feeds, theme, full-screen (kiosk) mode.

All times are shown in the time zone of the location you set, not the computer's.

Alerts and the tropics page only cover the United States and nearby waters. The forecast works worldwide.
For a place outside the US the Alerts page says so and the app stops asking the weather service.

When a refresh fails, the last data stays on screen with a warning that says how old it is. The home screen
shows a strip ("Alerts not updated since ...") whenever the alert list is not current. A failed fetch is tried
again after a minute, then at growing gaps up to the normal interval.

## Build and run

You need a **JDK 21** to build (for example Eclipse Temurin 21). Point `JAVA_HOME` at it. Java 17 is enough to
run the portable package, but not to build: with only an older JDK installed, Gradle stops with an error like
"Cannot find a Java installation ... matching: {languageVersion=21}" and "toolchain download repositories have
not been configured". Installing a JDK 21 fixes it.

Windows (PowerShell or cmd):

```
.\gradlew :core:test            run the tests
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

These packages bundle third-party software (a Java runtime in the Windows zip; Kotlin, Compose/Skia, Ktor,
OkHttp, kotlinx, JNA and slf4j in both). This repository has no third-party notices file yet, so if you pass a
built package on to others, add the licence notices of those components yourself. No built packages are
published here.

Install from a package:

* Windows: `powershell -ExecutionPolicy Bypass -File install_windows.ps1 -Install` from the unpacked folder.
  It adds Start Menu and Desktop shortcuts.
* Ubuntu / Raspberry Pi OS: `tar xzf HomeDashboard-portable-1.0.0.tar.gz && cd HomeDashboard && ./install_linux.sh`.

Keys: F11 full screen on/off, Esc leave full screen, F5 refresh everything, Ctrl+1 to Ctrl+8 switch tabs.

## Set your location

On first start the app asks for a city or ZIP code and lets you pick from the matches. Nothing is guessed or
looked up before you do that. You can change it later in **Settings**, where you can also type coordinates.

Your coordinates (rounded to 4 decimals) are sent to the weather services listed below so they can answer.
They are stored only in the config file on your computer.

## Set your news feeds

**Settings → News feeds**: add, remove or switch off any RSS or Atom feed by URL. The defaults are NPR News,
BBC World, the National Hurricane Center and the Storm Prediction Center. Tracking parameters are stripped
from article links.

## Config files

Settings are saved in `config.json` in the data folder:

* Windows: `%LOCALAPPDATA%\HomeDashboard`
* Linux: `~/.local/share/home-dashboard`
* or wherever the `HOME_DASHBOARD_HOME` environment variable points
* or `data` next to the app, if a file named `portable.txt` sits next to the app

Main fields: `location` (name, lat, lon, timezone), `weatherSource` (`open-meteo` or `nws`), `units`,
`refresh` (minutes), `secondTimeZone`, `clock24h`, `hourlyHours`, `dailyDays`, `feeds`, `notifyWarnings`,
`outlookBasins`, `theme`, `kiosk`, `textScale`, `softwareRendering`. The prep checklist is in `prep.json`.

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
| Storms and outlook maps | US National Hurricane Center | nothing about you |
| News | the feeds you list | nothing about you |
| City / ZIP search | Open-Meteo geocoding | the text you type |

Every request carries the same User-Agent, `home-dashboard (github.com/gainey666/home-dashboard)`, because the
National Weather Service asks apps to identify themselves. It is the same for every install.

## Code layout

* `core/`: data and logic with no UI (network calls, parsers, alert sorting, sun and moon, config files).
* `ui/`: the Compose screens, usable as a library: `HomeDashboard(controller, platform, state)`.
* `desktop/`: the window app, tray notifications and packaging scripts.

## Known limits

* The Linux and Raspberry Pi builds have not been properly tested.
* The "Appliances" box on the status screen is an empty slot for your own code; it shows a placeholder.
* "Next advisory" on the tropics page is an estimate from the hurricane center's usual schedule.
* Pollen data only exists for Europe, so it is hidden elsewhere.

## Credits

* Weather, air quality and geocoding: [Open-Meteo](https://open-meteo.com/) (data under CC BY 4.0).
  Open-Meteo's free API is for non-commercial use; see [their terms](https://open-meteo.com/en/terms) before
  using this app for anything commercial. The MIT licence covers this code, not the data services.
* Place names in the city search: [GeoNames](https://www.geonames.org/), CC BY 4.0, served through Open-Meteo.
* Alerts, US forecasts and tropical storm data: NOAA, the US National Weather Service and the National
  Hurricane Center. This project is not affiliated with or endorsed by NOAA.
* News: the default feeds (NPR, BBC) belong to their publishers and are offered by them for personal use.
  Check each publisher's terms before any other use, or replace the feeds in Settings.
* Built with Kotlin, Compose Multiplatform, Ktor, OkHttp, kotlinx.serialization and JNA.
* The Gradle wrapper files (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`) come from the
  [Gradle](https://gradle.org/) project and are under the Apache License 2.0.

The test files under `core/src/test/resources/fixtures` are recorded responses from Open-Meteo and NOAA for
Tampa, Florida, plus hand-written sample news feeds.

## Licence

MIT. See [LICENSE](LICENSE).
