# Ambient Weather® Station™ (AWS) 
*Hubitat® Integration for Ambient Weather® Stations by SanderSoft™*
### Hubitat AWS Suite Version: 7.1.2

<img src="https://raw.githubusercontent.com/KurtSanders/STAmbientWeather/master/images/readme.png" width="50">[Change-log & Version Release Features](https://github.com/KurtSanders/STAmbientWeather/wiki/Features-by-Version)

#### You must install [Hubitat Package Manager](https://hubitatpackagemanager.hubitatcommunity.com/) and install Ambient Weather Station application via HPM. Search in HPM for the keyword 'Weather'.

[Hubitat Community Support WebLink](https://community.hubitat.com/t/release-ambient-weather-station-app/128838) 

---

### Description:

<img src="https://raw.githubusercontent.com/KurtSanders/STAmbientWeather/master/images/HE%20AWS%20Dashboard.jpg" width="700"> 

A custom Hubitat® SmartApp integrates weather/environmental data generated from one or more personal [Ambient Weather® stations](https://www.ambientweather.com/ambientnet.html), sensors, and accessories.  

This Hubitat® application provides integration to your [AmbientWeather.net](https://ambientweather.net/) weather data via the [AmbientWeather API](https://ambientweather.docs.apiary.io/#) using a single asynchronous poll (`asynchttpGet`) across all stations on your account. The HE user can set the polling rate of their weather and sensor data from either a manual or automatic refresh cycle (1 min to 180 mins (3 hours)).

### What's New in Version 7.1.2
* **Fixed `MissingMethodException` in Notification Throttling (`lastNotifyDT()`):** Replaced `BigDecimal.round(1)` with `.setScale(1, java.math.RoundingMode.HALF_UP)` in both the Parent and Child apps to resolve recurring exceptions on Hubitat C-8 Pro / firmware 2.5.x.
* **Updated `AWSLibrary` Bundle (`1.4.3`):** Repacked `AmbientWeatherStationLibrary.zip` to keep suite library versioning in sync with `7.1.2`.

### What's New in Version 7.1.1
* **Fixed Missing Remote Sensor Name Fields & Devices:** Resolved a Groovy `GString` vs. `String` comparison bug in `remoteSensorPage()`, `addAmbientChildDevices()`, and `addStationChildDevices()` (both Parent and Child apps) that prevented remote temperature/soil sensors (`temp1f`–`temp8f`, `soiltemp*`, `soilhum*`) from appearing on the setup screen and from being created as child devices.
* **Standalone Soil Moisture Sensor (`soilhum*`) Support:** Added `battsm*` battery level mapping (with fallback to `batt*`) plus `date` and `lastSTupdate` timestamp updates for soil moisture-only remote sensors.
* **Tightened Remote Sensor Detection:** Updated `countStationRemoteSensors()` in `AWSLibrary` (`1.4.2`) to require numeric channel digits (`1+`), preventing false matches on unnumbered keys.

### What's New in Version 7.1.0
* **Color-Coded HTML Dashboard Tiles (`comboTile`, `weatherTile`, `windSolarTile`, `rainTile`):**
  * Use any of these attributes in Hubitat Dashboard **Attribute** tiles—including the all-in-one **`comboTile`** (Weather, Wind & Solar, and Rain/Lightning).
  * Configure **Horizontal (Side-by-Side)** or **Vertical (Stacked)** `comboTile` orientation, **Compact / Medium / Large / Extra Large** text sizes, and enable/disable individual tiles under **Options → Configure HTML Device Tile Attributes**.
  
  <img src="https://raw.githubusercontent.com/KurtSanders/STAmbientWeather/master/images/comboTiles.png" width="600">
  
  * Includes temperature trend arrows (**`▲`** rising / **`▼`** falling) compared to the previous reading.
* **Built-In Multi-Station Web Dashboard (`/dashboard`):**
  * OAuth-enabled local HTML/SVG dashboard with auto-refresh, wind direction compass, UV/solar badges, clickable station headers (opens the Hubitat device page), and selectable weather sections (**Options → Multi-Station Web Dashboard**).
* **Performance & Event-Volume Optimizations:**
  * Skips redundant processing when `dateutc` has not changed since the previous poll.
  * Only clears device Current States on **Done** when data-key or legacy-alias settings actually change.
  * Added **Emit legacy SmartThings/SharpTools alias attributes** toggle (default `false`) to suppress duplicate `wind`, `windSpeed`, `windVector`, `winddir2`, `winddirection`, and `dewpoint` events.
  * Consolidated event dispatch into `AWSLibrary` (`1.4.1`), replaced `TimeCategory` with millisecond math, short-circuited Imperial unit conversion, and switched `/dashboard` JSON to a single `currentStates` read.
* **Fixes & Driver Parity:**
  * Fixed `battin` overwriting `battery` with `1` instead of `100%`, rounded `elevation` to an integer, fixed `Web Link` in State Variables, and added debug logging + State Variable links to the Remote Sensor driver.

### What's New in Version 7.0.0
* **Multi-Station Support (Two Flexible Modes, One API Poll):**
  * **Option A — Direct Multi-MAC (Shared Settings):** Select one or more stations directly in the main app. All selected stations share the same units of measure, data-key filter, and alert thresholds.
  * **Option B — Per-Station Child Apps (Independent Settings):** Add an **Ambient Weather Station Child** app for any station that needs its own independent units of measure, data-key filter, sensor labels, or alert thresholds. Stations assigned to a Child App are automatically hidden from Option A (and from other Child Apps) so you never get duplicate devices.
* **Single Asynchronous API Poll (`asynchttpGet`):** Both Option A and Option B share a single non-blocking `/v1/devices` call per polling cycle, keeping hub CPU usage low and avoiding Ambient Weather API rate limits.
* **Leaner `state` & Code Cleanup:** Removed full JSON payload caching from hub `state`, removed ~350 lines of legacy SmartThings/unused NWS code, required explicit inside-console naming (so multiple consoles aren't all defaulted to `Kitchen`), and fixed app label status badge stacking.

```mermaid
flowchart TD
    API["Ambient Weather Cloud API<br/>/v1/devices (Single asynchttpGet Poll)"] --> Parent["Ambient Weather Station<br/>(Parent App v7.0.0)"]
    Parent -->|"Option A: Direct Multi-MAC<br/>(Shared Units, Keys & Alerts)"| DirectMAC1["Station 1 Devices<br/>Console + Remote(s) + PM<br/>(Legacy or MAC-Scoped DNI)"]
    Parent -->|"Option A: Direct Multi-MAC"| DirectMAC2["Station 2 Devices<br/>Console + Remote(s) + PM<br/>(MAC-Scoped DNI)"]
    Parent -->|"Option B: Dispatches by MAC"| Child1["Ambient Weather Station Child<br/>(Independent Units, Keys & Alerts)"]
    Child1 --> ChildDevs["Station N Devices<br/>Console + Remote(s) + PM<br/>(Child App MAC-Scoped DNI)"]
```

### Upgrading from v6.x
* **Existing Single-Station Users (Staying in Option A):** **Nothing breaks.** Your existing `weatherStationMac` setting is preserved, and the app automatically falls back to your legacy Device Network IDs (`MyAmbientWeatherStation`, `MyAmbientRemoteSensorN`, `MyAmbientParticulateMonitor`). All existing devices, dashboards, and Rule Machine rules continue working without any changes.
* **Adding a 2nd Station:**
  * If you add your 2nd station in **Option A**, your 1st station keeps its legacy DNIs and the 2nd station gets new MAC-scoped DNIs.
  * If you add your 2nd station as a **Child App (Option B)** while keeping your 1st station in **Option A**, your existing rules and dashboards remain untouched.
* **Moving an Existing Station into a Child App (Option B):** Because each Child App has its own `app.id`, moving an *already-installed* station from Option A into a Child App creates **new** child devices under that Child App. You'll need to update any rules/dashboards to point to the new Child App devices and remove the old orphaned devices under the parent app.

### Supported Ambient Weather Station Brand Devices and Accessories:

* [Ambient Weather Station](https://ambientweather.com/ws-2902-smart-weather-station) with Internet Access
* [PM25](https://ambientweather.com/ampm25.html)/[AQIN](https://ambientweather.com/indoor-wireless-air-quality-monitor-aqin) Sensors
* Soil Sensors
* Wind Sensor
* Rain Sensor
* Up to 8 Weather Remote Sensors

#### AWS Settings Examples
* Preference Screens

<img src="https://raw.githubusercontent.com/KurtSanders/STAmbientWeather/master/images/Ambient Preferences Settings.jpg" width="700"> 

* Import Selection 
<img src="https://raw.githubusercontent.com/KurtSanders/STAmbientWeather/master/images/Ambient Weather Station Data Key Import Selector.jpg" width="700"> 



#### Ambient Weather Station Device Information :arrow_right: Hubitat™

[View Ambient Weather Station's Device Data Specs](https://github.com/ambient-weather/api-docs/wiki/Device-Data-Specs)

| HE Capability | HE Attribute | Reported Type |
|:------------:|:-------------------|:-------------------:|
|capability|Battery|Battery|
|capability|IlluminanceMeasurement|Illuminance|
|capability|Refresh|Refresh|
|capability|RelativeHumidityMeasurement|Humidity|
|capability|Sensor| N/A |
|capability|TemperatureMeasurement|Temperature|
|capability|UltravioletIndex|Ultraviolet|

| HE Attribute | HE Device State Data Key | Reported Type |
|:------------:|:-------------------|:-------------------:|
|attribute|baromabsin_display|string|
|attribute|baromabsin|number|
|attribute|baromrelin_display|string|
|attribute|baromrelin|number|
|attribute|batt_lightning|number|
|attribute|city|string|
|attribute|comboTile|string|
|attribute|dailyrainin_display|string|
|attribute|dailyrainin|number|
|attribute|date|string|
|attribute|date|string|
|attribute|dateutc|string|
|attribute|dewPoint_display|string|
|attribute|dewpoint|number|
|attribute|dewPoint|number|
|attribute|eventrainin_display|string|
|attribute|eventrainin|number|
|attribute|feelsLike_display|string|
|attribute|feelslike|number|
|attribute|feelsLike|number|
|attribute|hourlyrainin_display|string|
|attribute|hourlyrainin|number|
|attribute|humidity_display|string|
|attribute|humidityin_display|string|
|attribute|humidityin|number|
|attribute|lastRain|string|
|attribute|lastRainDuration|string|
|attribute|lastSTupdate|string|
|attribute|lightning_day|number|
|attribute|lightning_distance|number|
|attribute|lightning_hour|number|
|attribute|lightning_time|number|
|attribute|location|string|
|attribute|macAddress|string|
|attribute|maxdailygust_display|string|
|attribute|maxdailygust|number|
|attribute|monthlyrainin_display|string|
|attribute|monthlyrainin|number|
|attribute|pwsName|string|
|attribute|rainTile|string|
|attribute|scheduleFreqMin|string|
|attribute|solarradiation_display|string|
|attribute|solarradiation|number|
|attribute|tempf_display|string|
|attribute|tempinf_display|string|
|attribute|tempinf|number|
|attribute|totalrainin_display|string|
|attribute|totalrainin|number|
|attribute|ultravioletIndexDisplay|string|
|attribute|version|string|
|attribute|weatherTile|string|
|attribute|windSolarTile|string|
|attribute|weeklyrainin_display|string|
|attribute|weeklyrainin|number|
|attribute|wind_cardinal|string|
|attribute|wind|number|
|attribute|winddir|string|
|attribute|windDirection|number|
|attribute|winddirection|string|
|attribute|windgustmph_display|string|
|attribute|windgustmph|number|
|attribute|windSpeed|number|
|attribute|windspeedmph_display|string|
|attribute|windspeedmph|number|
|attribute|windVector|string|


### Known Limitations
* **Missing Battery Levels on Some Station Models:** Some Ambient Weather station consoles or older firmware versions do not upload battery telemetry (`battout`, `battin`, `batt1..8`, etc.) to the AmbientWeather.net cloud API. If a station's API payload does not include any `batt*` fields, the Hubitat device's `battery` attribute will remain unpopulated. When `batt*` fields *are* reported, Ambient Weather only provides binary OK/Low status (`0%` or `100%`).

### Requirements:
* You must create your own and have access to the following **private data strings** displayed at your [AWS Account](https://ambientweather.net/account)  and [My Devices](https://ambientweather.net/devices) webpages. 
    * [Locate your weather station's MAC address](https://ambientweather.net/devices)
    * [Locate your Ambient API key](https://ambientweather.net/account)
