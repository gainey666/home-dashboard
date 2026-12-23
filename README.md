# Home Dashboard

A wall display for your home, written in Kotlin with Compose for Desktop. It shows a big clock, the current
weather, US weather alerts, a hurricane page, news headlines and a storm-prep checklist. It runs on Windows and
is meant to run on Linux too, including a Raspberry Pi (see "Known limits").

No account, no API key, no tracking.

> **Personal project, provided as is.** I built this for my own wall screen, with a lot of help from AI coding
> tools. It works for me, but it has not been tested widely. Do not rely on it for safety: for warnings and
> evacuation orders, use official sources. No warranty, no support promise. See [LICENSE](LICENSE).

## Screenshots

_To be added._

## What it shows

* **Status screen**: clock, current conditions, alert banner, next 12 hours, tropical storm summary.
* **Hourly**: graph of temperature, rain chance, wind and gusts for 3 to 10 days.
* **Daily**: up to 16 days, with sunrise and sunset.
* **Tropics**: active storms from the US National Hurricane Center, distance from home, outlook maps.
* **Alerts**: active US National Weather Service alerts for your location, checked every 2 minutes.
* **News**: headlines from the RSS/Atom feeds you list.
* **Prep list**: an editable hurricane checklist with notes.
* **Settings**: location, units, feeds, theme, full-screen (kiosk) mode.

All times are shown in the time zone of the location you set, not the computer's.

Alerts and the tropics page only cover the United States and nearby waters. The forecast works worldwide.

## Build and run

You need a **JDK 21** (for example Eclipse Temurin 21). Point `JAVA_HOME` at it. Gradle downloads itself through
the wrapper the first time.

```
gradlew :core:test            run the tests
gradlew :desktop:run          start the app
```

On Linux and macOS use `./gradlew`.

Packages:

```
gradlew :desktop:createDistributable :desktop:windowsZip    Windows app folder + zip (bundles its own Java runtime)
gradlew :desktop:portableTar                                plain jars + start scripts for Linux x64/arm64 and Windows (needs Java 17+)
```

The results land in `desktop/build/dist` and `desktop/build/portable`.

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
* Place names in the city search: [GeoNames](https://www.geonames.org/), CC BY 4.0, served through Open-Meteo.
* Alerts, US forecasts and tropical storm data: NOAA, the US National Weather Service and the National
  Hurricane Center. This project is not affiliated with or endorsed by NOAA.
* Built with Kotlin, Compose Multiplatform, Ktor, OkHttp, kotlinx.serialization and JNA.

The test files under `core/src/test/resources/fixtures` are recorded responses from Open-Meteo and NOAA for
Tampa, Florida, plus hand-written sample news feeds.

## Licence

MIT. See [LICENSE](LICENSE).
