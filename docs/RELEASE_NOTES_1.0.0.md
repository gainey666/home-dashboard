# Home Dashboard 1.0.0

First public version. A wall display for the home, written in Kotlin with Compose for Desktop: a big clock,
current weather and forecast, rain radar, US weather alerts, a hurricane page, news headlines and a storm-prep
checklist. No account, no API key, no tracking.

**Personal project, provided as is.** It was built for one wall screen, with a lot of help from AI coding
tools, and has not been tested widely. Do not rely on it for safety: for warnings and evacuation orders use
official sources. No warranty and no support promise (MIT licence).

## What is in it

* **Home**: clock, current conditions, alert banner, the next 12 hours, tropical storm summary.
* **Hourly** and **Daily**: temperature, rain chance, wind and gusts for up to 10 days; daily outlook for up to
  16 days with sunrise and sunset. Forecast from Open-Meteo (worldwide) or, for US locations, the National
  Weather Service.
* **Radar** (US): an animated loop of the last hour around home and a wider regional map, with distance rings.
  Downloads only while the page is open. Radar that could not be refreshed stops, turns grey and says how old
  it is.
* **Tropics**: active storms from the US National Hurricane Center with distance from home and outlook maps.
* **Alerts** (US): active National Weather Service alerts for the location, checked every 2 minutes, with an
  optional desktop notification for new warnings.
* **News**: headlines from the RSS and Atom feeds you list.
* **Prep list**: an editable hurricane checklist with notes.
* **Settings**: location, units, feeds, light and dark theme, full-screen (kiosk) mode.

Data that could not be refreshed stays on screen with a warning that says how old it is; nothing old is shown
as current. All times are in the time zone of the location you set.

## Getting it

Build it from source; the README has the steps. You need a JDK 21 to build. No built packages come with this
release.

```
.\gradlew :desktop:run                                          start the app
.\gradlew :desktop:createDistributable :desktop:windowsZip      Windows app folder and zip, with its own Java runtime
.\gradlew :desktop:portableTar                                  jars and start scripts for Linux x64/arm64 and Windows, needs Java 17 or newer
```

On Linux and macOS write `./gradlew`.

On first start the app asks for a city or ZIP code. Nothing is looked up before that.

## What has been tested

* Windows 11: developed and used on one computer.
* 79 automated tests (parsers, refresh and retry logic, alert ordering, radar memory use, page layout in large
  and small windows and with large text, the credit links, which Java the Linux install script asks for, drawing
  cost without a graphics card).
* The packaged Windows app, with its own Java runtime: loads live data and draws every page.
* Raspberry Pi 4 with 8 GB of memory (arm64, Ubuntu 24.04, OpenJDK 17): a smoke test of the portable package. It
  loaded live data and drew all pages without a display (about 280 MB of memory at its peak), and its window ran for
  ten minutes on a virtual display with software rendering and the Radar page open (about 330 MB). It has not been
  run on a real screen there, nor on a Pi with less memory.
* Not tested: Linux x64, macOS, other Java versions than 17 and 21. The Linux install script has not installed
  anything on a real system yet; only its decisions were checked.

## Known limits

* Alerts, radar and the tropics page cover the United States and nearby waters only. The forecast works
  worldwide.
* Radar shows rain and snow in the air, which is not always what reaches the ground, and it can show echoes
  that are not rain.
* "Next advisory" on the tropics page is an estimate from the hurricane center's usual schedule.
* The "Appliances" box on the home screen is an empty slot for your own code. A window less than about 900 pixels
  high leaves the empty box out.
* Pollen data exists only for Europe and is hidden elsewhere.
* The pages need a screen of about 1366x768 at normal text size, a bigger one for larger text. If a weather warning
  leaves too little room, the home page draws the clock and the current weather smaller, down to half size. In a much
  smaller window (1024x600 with a warning, for example) that is not enough and their lowest lines are cut off. The
  Daily page squeezes its last columns in a narrower window; at a width of 1024 they cannot be read. The Radar page
  may leave out the wider map in a small window.
* In some window shapes a strip at the bottom left of the Radar page stays empty: about 50 pixels high at
  1440x900, about 80 at 1280x1024, more in a window that is as tall as it is wide.

## What leaves your computer

Your coordinates (rounded to 4 decimals) go to the weather services so they can answer, and the city or ZIP code
you type into the place search goes to Open-Meteo. The radar and map services get the corners of two map areas
around a point rounded to about 1 km. News feeds and the hurricane center get nothing about you. Like any website,
each of these services also sees your IP address. Every request carries the same User-Agent for every install. The
README has the full table.

## Safety of what comes in

The app opens no network port and takes no input from the network other than the answers of the services it
asks. Feed and alert text is shown as plain text, a link is handed to the browser only if it is an http or
https address, and XML is parsed with external entities switched off.

Not defended: a request ends after 30 seconds but there is no size limit, so a feed server that sends a huge
answer can make the app run out of memory, and a feed can redirect the app to any other address, including one in
your own network. Only add feeds you trust. The app also does not protect against someone who can already change
its files on your computer.

## Data and licences

* Code: MIT.
* Weather data by [Open-Meteo.com](https://open-meteo.com/)
  ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). Their licence requires a link to them next to the
  data, which the weather pages show. Their free API is for non-commercial use only.
* Alerts, US forecasts, radar and storm data: NOAA / US National Weather Service / National Hurricane Center.
  Base map: U.S. Geological Survey, National Geospatial Program. This project is not affiliated with or
  endorsed by any of them.
* The default news feeds belong to NPR, the BBC and the National Weather Service. NPR allows its feeds in a
  personal, noncommercial application. The BBC allows its News feed on your own website or social media account
  and does not mention apps. Both set conditions: see the README, and replace the feeds in Settings if your use
  does not fit.
* A package you build bundles third-party libraries, and the Windows package a Java runtime: see
  `THIRD_PARTY_NOTICES.md`.

The Credits section of the README links to each service's terms.
