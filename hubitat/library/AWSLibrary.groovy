/*******************************************************************
*** SanderSoft - Core App/Device Helpers                        ***
/*******************************************************************/


library (
    base: "app",
    author: "Kurt Sanders",
    category: "Apps",
    description: "Core functions for Ambient Weather Station Suite.",
    name: "AWSLibrary",
    namespace: "kurtsanders",
    documentationLink: "https://github.com/KurtSanders/STAmbientWeather/blob/master/README.md",
    version: "1.4.2",
    disclaimer: "This library is only for use with SanderSoft Apps and Drivers."
)

import groovy.json.*
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import groovy.transform.Field
import hubitat.helper.RMUtils
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import java.util.regex.Pattern

@Field static String AUTHOR_NAME                   = "Kurt Sanders"
@Field static String NAMESPACE                     = "kurtsanders"
@Field static final String COMM_LINK               = "https://community.hubitat.com/t/release-ambient-weather-station-app/128838"
@Field static final String GITHUB_LINK             = "https://github.com/KurtSanders/STAmbientWeather?tab=readme-ov-file#ambient-weather-station-aws"
@Field static final String GITHUB_IMAGES_LINK      = "https://raw.githubusercontent.com/kurtsanders/HubitatPackages/master/resources/images/"
@Field static final String DEVICE_DATA_SPECS 	   = "https://github.com/ambient-weather/api-docs/wiki/Device-Data-Specs"
@Field static final Map    POLLING_OPTIONS_MAP     = ['0':'Off','1':'1 min','2':'2 mins','3':'3 mins','4':'4 mins','5':'5 mins','10':'10 mins','15':'15 mins','30':'Every ½ Hour','60':'Every Hour','120':'Every 2 Hours','180':'Every 3 Hours']

@Field static final Integer MAX_REMOTE_SENSORS     = 8
@Field static final List   DATE_KEYS_TO_KEEP       = ["date", "tz", "dateutc"]
@Field static final Pattern PAT_REMOTE_IDX         = ~/^(?:temp|soiltemp)(\d{1,2})f?$/
@Field static final Pattern PAT_HUM_IDX            = ~/^(?:humidity|soilhum)(\d{1,2})$/
@Field static final Pattern PAT_DEW_IDX            = ~/^dewPoint(\d+)$/
@Field static final Pattern PAT_FEEL_IDX           = ~/^feelsLike(\d+)$/
@Field static final Pattern PAT_FEELIN_IDX         = ~/^feelsLikein(\d+)$/
@Field static final Pattern PAT_PM_NUM             = ~/^pm\d\d.*/
@Field static final Pattern PAT_BATT_IDX           = ~/^batt\d.*/

def setLibraryVersion() {
    state.libraryVersion = "1.4.2"
}

def uninstalled() {
    sendLocationEvent(name: "updateVersionInfo", value: "${app.id}:remove")
    unschedule()
    removeChildDevices(getChildDevices())
}

private removeChildDevices(delete) {
    delete.each {deleteChildDevice(it.deviceNetworkId)}
}

String cleanMac(String mac) {
    return mac ? mac.replaceAll(/[^A-Fa-f0-9]/, "").toUpperCase() : ""
}

Float wm2lux(value) { return (value.toFloat() * 126.7f) }
Float wm2fc(value)  { return (wm2lux(value.toFloat()) * 0.0929f) }

String tileLastUpdated() {
    return new Date().format('EEE MMM d, h:mm a', location.timeZone)
}

Integer countStationRemoteSensors(Map lastData) {
    if (!lastData) return 0
    return lastData.keySet().count { it.matches('^temp[1-9][0-9]?f|^soiltemp[1-9][0-9]?|^soilhum[1-9][0-9]?') }
}

Integer countStationParticulateMonitors(Map lastData) {
    if (!lastData) return 0
    return (lastData.keySet().count { it.matches('^pm.*') } > 0) ? 1 : 0
}

Map filterStationLastData(Map lastData, Boolean keepAll, List keepKeys = []) {
    if (!lastData) return [:]
    if (keepAll || !keepKeys) {
        return new LinkedHashMap(lastData)
    }
    Set allowed = new HashSet(keepKeys)
    allowed.addAll(DATE_KEYS_TO_KEEP)
    return lastData.findAll { k, v -> allowed.contains(k) }
}

Map convertStationLastData(Map lastData, Map unitSettings) {
    if (!lastData) return [:]
    String tUnits = unitSettings?.tempUnits ?: "°F"
    String wUnits = unitSettings?.windUnits ?: "mph"
    String mUnits = unitSettings?.measureUnits ?: "in"
    String bUnits = unitSettings?.baroUnits ?: "inHg"
    if (tUnits == "°F" && wUnits == "mph" && mUnits == "in" && bUnits == "inHg") {
        return new LinkedHashMap(lastData)
    }
    Map converted = new LinkedHashMap(lastData)
    lastData.each { k, v ->
        if (v == null) return
        def tempVar = null
        if (tUnits == '°C' && (k.startsWith("temp") || k.startsWith("feelsLike") || k.startsWith("dewPoint"))) {
            tempVar = String.format("%.01f", (v.toFloat() - 32.0f) * 5.0f / 9.0f)
        } else if (mUnits != 'in' && k.contains("rain")) {
            try {
                if (mUnits == 'cm') tempVar = String.format("%.02f", v.toFloat() * 2.54f)
                else if (mUnits == 'mm') tempVar = String.format("%.02f", v.toFloat() * 25.4f)
            } catch (Exception ex) { tempVar = "0" }
        } else if (wUnits != 'mph' && !k.startsWith("winddir") && (k.startsWith("wind") || k == 'maxdailygust')) {
            if (wUnits == 'kph') tempVar = String.format("%.02f", v.toFloat() * 1.609344f)
            else if (wUnits == 'fps') tempVar = String.format("%.02f", v.toFloat() * 2.0f / 3.0f)
            else if (wUnits == 'mps') tempVar = String.format("%.02f", v.toFloat() * 0.44704f)
            else if (wUnits == 'knotts') tempVar = String.format("%.02f", v.toFloat() * 0.86898f)
        } else if (bUnits != 'inHg' && k.startsWith("barom")) {
            if (bUnits == 'mmHg') tempVar = String.format("%.02f", v.toFloat() * 25.4f)
            else if (bUnits == 'hPa') tempVar = String.format("%.02f", v.toFloat() * 33.86389f)
        }
        if (tempVar != null) {
            converted[k] = tempVar.toFloat()
        }
    }
    return converted
}

String formatElapsedDuration(Date startDate) {
    if (!startDate) return null
    long diffSec = Math.max(0L, ((now() - startDate.time) / 1000L) as long)
    long days = diffSec / 86400L
    long hrs = (diffSec % 86400L) / 3600L
    long mins = (diffSec % 3600L) / 60L
    List<String> parts = []
    if (days > 0) parts << "${days} ${days == 1L ? 'day' : 'days'}"
    if (hrs > 0) parts << "${hrs} ${hrs == 1L ? 'hour' : 'hours'}"
    if (mins > 0 || parts.isEmpty()) parts << "${mins} ${mins == 1L ? 'minute' : 'minutes'}"
    return parts.join(", ")
}

String degToCompass(num, Boolean longTitles = true) {
    if (num != null) {
        def val = Math.floor((num.toFloat() / 22.5f) + 0.5f).toInteger()
        def arr = longTitles
            ? ["N", "North NE", "NE", "East NE", "E", "East SE", "SE", "South SE", "S", "South SW", "SW", "West SW", "W", "West NW", "NW", "North NW"]
            : ["N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"]
        return arr[(val % 16)]
    }
    return "N/A"
}

def displayVersion() {
    setVersion()
    setLibraryVersion()
    section() {
        def currentYear = new Date().format("yyyy", location.timeZone)
        if(state.appType == "parent") { href "removePage", title:"${getImage("optionsRed")} <b>Remove App and all child apps</b>", description:"" }
        paragraph getFormat("line")
        if(state.version) {
            bMes = "<div style='color:#1A77C9;text-align:center;font-size:20px;font-weight:bold'>${state.name} - ${state.version}"
        } else {
            bMes = "<div style='color:#1A77C9;text-align:center;font-size:20px;font-weight:bold'>${state.name}"
        }
        bMes += "<br><small>Library Ver: ${state.libraryVersion}</small>"
        bMes += "</div>"
        paragraph "${bMes}"
        paragraph("<a href='https://www.paypal.com/donate/?hosted_button_id=E4WXT86RTPXDC'>Please consider making a small donation to support the developers application via PayPal™.</a><br>" +
                  "<small><i>Copyright \u00a9 2018-${currentYear} SandersSoft™ Inc - All rights reserved.</i></small><br>")
    }
}

void cleanAppLabel() {
    if (app?.label?.contains('<span')) {
        app.updateLabel(app.label.replaceAll(/<span.*$/, "").trim())
    }
}

void updateMyLabel(key=null) {
    if (!app?.label) return
    def timeStamp = new Date().format("h:mm:ss a", location.timeZone)

    String myLabel = state.weatherStationName
    if ((myLabel == null) || !app.label.startsWith(myLabel)) {
        myLabel = app.label
    }
    if (myLabel.contains('<span')) {
        myLabel = myLabel.replaceAll(/<span.*$/, "").trim()
    }
    String newLabel
    switch (key) {
        case 'unauthorized':
        newLabel = myLabel + " <span style=\"color:red\">Unauthorized at ${timeStamp}</span>"
        break;
        case 'updated':
        newLabel = myLabel + " <span style=\"color:green\">Updated at ${timeStamp}</span>"
        break;
        case 'refreshing':
        newLabel = myLabel + " <span style=\"color:orange\">Refreshing at ${timeStamp}</span>"
        break;
        case 'retry':
        newLabel = myLabel + " <span style=\"color:red\">Re-trying #${state.retry} at ${timeStamp}</span>"
        break;
        default:
            newLabel = myLabel
        break;
    }
    if (newLabel && (app.label != newLabel)) app.updateLabel(newLabel)
}

public String convertToCurrentTimeZone(String dateStr) {
    if (!dateStr) return ""
    TimeZone utc = TimeZone.getTimeZone("UTC");
    SimpleDateFormat sourceFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
    SimpleDateFormat destFormat = new SimpleDateFormat('EEE MMM d, h:mm a');
    sourceFormat.setTimeZone(utc);
    if (location?.timeZone) {
        destFormat.setTimeZone(location.timeZone);
    }
    Date convertedDate = sourceFormat.parse(dateStr);
    return destFormat.format(convertedDate);

}
//get the current time zone

public String getCurrentTimeZone(){
    TimeZone tz = Calendar.getInstance().getTimeZone();
    return tz.getID();
}

String fmtTitle(String str) {
    return "<strong>${str}</strong>"
}
String fmtDesc(String str) {
    return "<div style='font-size: 85%; font-style: italic; padding: 1px 0px 4px 2px;'>${str}</div>"
}
String fmtHelpInfo(String str) {
    String info =     "${PARENT_DEVICE_NAME} v${VERSION}"
    String prefLink = "<a href='${COMM_LINK}' target='_blank'>${str}<br><div style='font-size: 70%;'>${info}</div></a>"
    String topStyle = "style='font-size: 18px; padding: 1px 12px; border: 2px solid Crimson; border-radius: 6px;'" //SlateGray
    String topLink =  "<a ${topStyle} href='${COMM_LINK}' target='_blank'>${str}<br><div style='font-size: 14px;'>${info}</div></a>"
    return "<div style='text-align: center; position: absolute; top: 0px; left: 900px; padding: 0px;'><ul class='nav'><li>${topLink}</ul></li></div>"
}

String fmtDataFieldsWikiLink() {
    String str = 'Data Fields Wiki'
    String info =     "${PARENT_DEVICE_NAME} v${VERSION}"
    String prefLink = "<a href='${DEVICE_DATA_SPECS}' target='_blank'>${str}<br><div style='font-size: 70%;'>${info}</div></a>"
    String topStyle = "style='font-size: 18px; padding: 1px 12px; border: 2px solid Crimson; border-radius: 6px;'" //SlateGray
    String topLink =  "<a ${topStyle} href='${DEVICE_DATA_SPECS}' target='_blank'>${str}<br><div style='font-size: 14px;'>${info}</div></a>"
    return "<div style='text-align: center; position: absolute; top: 0px; left: 900px; padding: 0px;'><ul class='nav'><li>${topLink}</ul></li></div>"
}

def getImage(type) {
    def loc = "<img src=" + GITHUB_IMAGES_LINK
    if(type == "Blank")          return "${loc}blank.png height=40 width=5}>"
    if(type == "checkMarkGreen") return "${loc}checkMarkGreen2.png height=30 width=30>"
    if(type == "optionsGreen")   return "${loc}options-green.png height=30 width=30>"
    if(type == "optionsRed")     return "${loc}options-red.png height=30 width=30>"
    if(type == "instructions")   return "${loc}instructions.png height=30 width=30>"
    if(type == "logo")           return "${loc}logo.png height=40>"
    if(type == "qmark")          return "${loc}question-mark-icon.png height=16>"
    if(type == "qmark2")         return "${loc}question-mark-icon-2.jpg height=16>"
    if(type == "button-red")     return "${loc}/button-red.png height=30 width=30>"
    if(type == "qmark")          return "${loc}question-mark-icon.png height=16>"
    if(type == "qmark2")         return "${loc}question-mark-icon-2.jpg height=16>"
}

def getFormat(type, myText="") {
    if(type == "header-blue") return "<div style='color:#ffffff;font-weight: bold;background-color:#309bff;border: 1px solid;box-shadow: 2px 3px #A9A9A9'>${myText}</div>"
    if(type == "header-red")  return "<div style='color:#ffffff;font-weight: bold;background-color:#ff0000;border: 1px solid;box-shadow: 2px 3px #A9A9A9'>${myText}</div>"
    if(type == "line")        return "<hr style='background-color:#1A77C9; height: 1px; border: 0;'>"
    if(type == "title")       return "<h2 style='color:#1A77C9;font-weight: bold'>${myText}</h2>"
    if(type == "text-green")  return "<div style='color:green'>${myText}</div>"
    if(type == "text-red")    return "<div style='color:red'>${myText}</div>"
    if(type == "text-blue")   return "<div style='color:blue'>${myText}</div>"
    if(type == "button-blue") return "<a style='color:white;text-align:center;font-size:20px;font-weight:bold;background-color:#03FDE5;border:1px solid #000000;box-shadow:3px 4px #8B8F8F;border-radius:10px' href='${page}'>${myText}</a>"
}

def help() {
    section("${getImage('instructions')} <b>${app.name} Online Documentation</b>", hideable: true, hidden: true) {
        paragraph "<a href='${GITHUB_LINK}#readme' target='_blank'><h4 style='color:DodgerBlue;'>Click this link to view Online Documentation for ${app.name}</h4></a>"
    }
}

def sectionHeader(title){
    return getFormat("header-blue", "${getImage("Blank")}"+" ${title}")
}

def syncLogLevelApp2Children(level, time) {
    device.updateSetting("logLevel"    ,[value: "${level}", type:"enum"])
    device.updateSetting("logLevelTime",[value: "${time}" , type:"enum"])
    checkLogLevel([level:level, time:time])
}

//Logging Level Options
@Field static final Map LOG_LEVELS = [0:"Off", 1:"Error", 2:"Warn", 3:"Info", 4:"Debug", 5:"Trace"]
@Field static final Map LOG_TIMES  = [0:"Indefinitely", 1:"1 Minute", 5:"5 Minutes", 10:"10 Minutes", 15:"15 Minutes", 30:"30 Minutes", 60:"1 Hour", 120:"2 Hours", 180:"3 Hours", 360:"6 Hours", 720:"12 Hours", 1440:"24 Hours"]
@Field static final String LOG_DEFAULT_LEVEL = 0

//Call this function from within updated() and configure() with no parameters: checkLogLevel()
void checkLogLevel(Map levelInfo = [level:null, time:null]) {
    unschedule(logsOff)
    //Set Defaults
    if (app) {
        if (settings.logLevel == null) app.updateSetting("logLevel",[value:LOG_DEFAULT_LEVEL, type:"enum"])
        if (settings.logLevelTime == null) app.updateSetting("logLevelTime",[value:"0", type:"enum"])
    } else {
        if (settings.logLevel == null) device.updateSetting("logLevel",[value:LOG_DEFAULT_LEVEL, type:"enum"])
        if (settings.logLevelTime == null) device.updateSetting("logLevelTime",[value:"0", type:"enum"])
    }
     //Schedule turn off and log as needed
    if (levelInfo.level == null) levelInfo = getLogLevelInfo()
    String logMsg = "Logging Level is: ${LOG_LEVELS[levelInfo.level]}"
    if (levelInfo.level >= 1 && levelInfo.time > 0) {
        logMsg += " for ${LOG_TIMES[levelInfo.time]}"
        runIn(60*levelInfo.time, logsOff, [overwrite: true])
    }
    if (levelInfo.time == 0) logMsg += " (${LOG_TIMES[levelInfo.time]})"
    logInfo(logMsg)
}

//Function for optional command
void setLogLevel(String levelName, String timeName=null) {
    Integer level = LOG_LEVELS.find{ levelName.equalsIgnoreCase(it.value) }.key
    Integer time = LOG_TIMES.find{ timeName.equalsIgnoreCase(it.value) }.key
    if (app) {
        app.updateSetting("logLevel",[value:"${level}", type:"enum"])
        app.updateSetting("logLevelTime",[value:"${time}", type:"enum"])
    } else {
        device.updateSetting("logLevel",[value:"${level}", type:"enum"])
        device.updateSetting("logLevelTime",[value:"${time}", type:"enum"])
    }
    checkLogLevel(level: level, time: time)
}

Map getLogLevelInfo() {
    Integer level = settings.logLevel as Integer ?: 0
    Integer time = settings.logLevelTime as Integer ?: 0
    return [level: level, time: time]
}

void logsOff() {
    logInfo "Logging auto disabled"
    setLogLevel("Off","Indefinitely")
}

//Logging Functions
def logMessage(String msg) {
    if (app) {
        return "<span style='color: blue'>${app.name}</span>: ${msg}"   
    } else {
        return "<span style='color: green'>${device.name}</span>: ${msg}"           
    }
}

void logErr(String msg) {
    if (logLevelInfo.level>=1) log.error "${logMessage(msg)}"
}
void logWarn(String msg) {
    if (logLevelInfo.level>=2) log.warn "${logMessage(msg)}"
}
void logInfo(String msg) {
    if (logLevelInfo.level>=3) log.info "${logMessage(msg)}"
}

void logDebug(String msg) {
        if (logLevelInfo.level>=4) log.debug "${logMessage(msg)}"
}

void logTrace(String msg) {
        if (logLevelInfo.level>=5) log.trace "${logMessage(msg)}"
}

String tempColorHex(def tempVal, String tUnits = "°F") {
    if (tempVal == null) return "#94a3b8"
    Float tF = (tUnits == "°C") ? (tempVal.toFloat() * 9.0f / 5.0f + 32.0f) : tempVal.toFloat()
    if (tF < 32.0f) return "#38bdf8"
    if (tF < 50.0f) return "#60a5fa"
    if (tF < 70.0f) return "#34d399"
    if (tF < 85.0f) return "#fbbf24"
    return "#f87171"
}

Map<String, String> buildStationHtmlTiles(Map infoBase, Map lastData, Map unitSettings, Map extra = [:]) {
    String tU = unitSettings?.tempUnits ?: "°F"
    String wU = unitSettings?.windUnits ?: "mph"
    String mU = unitSettings?.measureUnits ?: "in"
    String bU = unitSettings?.baroUnits ?: "inHg"
    String sU = extra?.solarUnits ?: "W/m²"
    String stationName = (infoBase?.name ?: "Weather Station").toString().take(26)
    String sz = (extra?.tileSize ?: "compact").toString()
    Integer sBody = (sz == "xlarge") ? 17 : ((sz == "large") ? 15 : ((sz == "medium") ? 13 : 11))
    Integer sHero = (sz == "xlarge") ? 32 : ((sz == "large") ? 28 : ((sz == "medium") ? 25 : 22))
    Integer cBody = (sz == "xlarge") ? 16 : ((sz == "large") ? 14 : ((sz == "medium") ? 12 : 10))
    Integer cHero = (sz == "xlarge") ? 26 : ((sz == "large") ? 23 : ((sz == "medium") ? 20 : 17))
    Integer padPx = (sz == "xlarge") ? 12 : ((sz == "large") ? 10 : ((sz == "medium") ? 8 : 6))
    String box = "font-family:sans-serif;background:#0f172a;color:#f1f5f9;border-radius:8px;padding:${padPx}px ${padPx + 2}px;font-size:${sBody}px;line-height:1.35;text-align:left;"

    // 1. weatherTile
    def mainTemp = lastData.tempf != null ? lastData.tempf : (lastData.temp1f != null ? lastData.temp1f : lastData.tempinf)
    def mainHum  = lastData.humidity != null ? lastData.humidity : (lastData.humidity1 != null ? lastData.humidity1 : lastData.humidityin)
    def mainFeel = lastData.feelsLike != null ? lastData.feelsLike : lastData.feelsLikein
    def mainDew  = lastData.dewPoint != null ? lastData.dewPoint : lastData.dewPointin
    String tCol = tempColorHex(mainTemp, tU)
    String trendHtml = extra?.tempTrendHtml ?: ""
    String wHtml = "<div style='${box}'>" +
        "<div style='color:#93c5fd;font-weight:700;font-size:${sBody}px'>${stationName}</div>" +
        "<div style='font-size:${sHero}px;font-weight:700;color:${tCol};margin:2px 0'>${mainTemp != null ? mainTemp + tU : '--'}${trendHtml} <span style='font-size:${sBody + 1}px;color:#cbd5e1'>${mainHum != null ? mainHum + '%' : ''}</span></div>" +
        "<div style='color:#cbd5e1'>Feels: <b>${mainFeel != null ? mainFeel + tU : '--'}</b> | Dew: <b>${mainDew != null ? mainDew + tU : '--'}</b></div>" +
        "<div style='color:#94a3b8'>Baro: <b>${lastData.baromrelin != null ? lastData.baromrelin + ' ' + bU : '--'}</b></div>"
    if (lastData.tempf != null && lastData.tempinf != null) {
        wHtml += "<div style='color:#94a3b8'>Inside: <b>${lastData.tempinf}${tU}</b> / ${lastData.humidityin ?: '--'}%</div>"
    }
    wHtml += "</div>"

    // 2. windSolarTile
    def uvVal = lastData.uv
    String uvCol = "#22c55e"; String uvLbl = "Low"
    if (uvVal != null) {
        Float u = uvVal.toFloat()
        if (u >= 11) { uvCol = "#a855f7"; uvLbl = "Extreme" }
        else if (u >= 8) { uvCol = "#ef4444"; uvLbl = "Very High" }
        else if (u >= 6) { uvCol = "#f97316"; uvLbl = "High" }
        else if (u >= 3) { uvCol = "#eab308"; uvLbl = "Mod" }
    }
    String dirTxt = lastData.winddir != null ? "${degToCompass(lastData.winddir, false)} (${lastData.winddir}º)" : "--"
    String srTxt = extra?.solarDisplay ?: (lastData.solarradiation != null ? "${lastData.solarradiation} ${sU}" : "--")
    String wsHtml = "<div style='${box}'>" +
        "<div style='color:#38bdf8;font-weight:700'>Wind &amp; Solar</div>" +
        "<div style='margin:2px 0'><b style='font-size:${sBody + 3}px;color:#f8fafc'>${lastData.windspeedmph != null ? lastData.windspeedmph + ' ' + wU : '--'}</b> <span style='color:#94a3b8'>${dirTxt}</span></div>" +
        "<div style='color:#cbd5e1'>Gust: <b>${lastData.windgustmph != null ? lastData.windgustmph + ' ' + wU : '--'}</b> | Max: <b>${lastData.maxdailygust != null ? lastData.maxdailygust + ' ' + wU : '--'}</b></div>" +
        "<div style='margin-top:3px'><span style='background:${uvCol};color:#0f172a;font-weight:700;padding:1px 5px;border-radius:4px'>UV ${uvVal != null ? uvVal : '--'} (${uvLbl})</span> <span style='color:#fde047;margin-left:4px'>${srTxt}</span></div>" +
        "</div>"

    // 3. rainTile
    def totRain = lastData.yearlyrainin != null ? lastData.yearlyrainin : lastData.totalrainin
    String rHtml = "<div style='${box}'>" +
        "<div style='color:#60a5fa;font-weight:700'>Rain &amp; Alerts</div>" +
        "<div>Day: <b>${lastData.dailyrainin != null ? lastData.dailyrainin : 0}</b> | Hr: <b>${lastData.hourlyrainin != null ? lastData.hourlyrainin : 0} ${mU}</b></div>" +
        "<div style='color:#cbd5e1'>Wk: <b>${lastData.weeklyrainin != null ? lastData.weeklyrainin : 0}</b> | Yr: <b>${totRain != null ? totRain : 0} ${mU}</b></div>"
    if (extra?.lastRainStr) {
        rHtml += "<div style='color:#94a3b8'>Last: ${extra.lastRainStr}</div>"
    }
    if (lastData.containsKey("lightning_day")) {
        rHtml += "<div style='color:#fcd34d'>⚡ Today: <b>${lastData.lightning_day}</b> (${lastData.lightning_distance ?: '--'} mi)</div>"
    }
    rHtml += "</div>"

    Map<String, String> tiles = [:]
    if (extra.enableWeatherTile != false) tiles.weatherTile = wHtml.take(1020)
    if (extra.enableWindSolarTile != false) tiles.windSolarTile = wsHtml.take(1020)
    if (extra.enableRainTile != false) tiles.rainTile = rHtml.take(1020)
    if (extra.enableComboTile != false) {
        Boolean isVert = (extra.comboOrientation == "vertical")
        String dirCss = isVert ? ";flex-direction:column" : ""
        String divStyle = isVert ? "border-top:1px solid #334155;padding-top:3px" : "border-left:1px solid #334155;padding-left:6px"
        String baroTxt = lastData.baromrelin != null ? "${lastData.baromrelin} ${bU}" : "--"
        String inTxt = (lastData.tempf != null && lastData.tempinf != null) ? " In:<b>${lastData.tempinf}${tU}</b>" : ""
        String rainExtra = lastData.containsKey("lightning_day") ? "<br><span style='color:#fcd34d'>⚡${lastData.lightning_day} (${lastData.lightning_distance ?: '--'}mi)</span>" : (extra?.lastRainStr ? "<br><span style='color:#94a3b8'>${extra.lastRainStr}</span>" : "")
        String c1 = "<div style='flex:1'><b style='color:#93c5fd'>${stationName}</b><br><b style='font-size:${cHero}px;color:${tCol}'>${mainTemp != null ? mainTemp + tU : '--'}</b>${trendHtml} ${mainHum != null ? mainHum + '%' : ''}<br>Feel:<b>${mainFeel != null ? mainFeel + tU : '--'}</b> Dew:<b>${mainDew != null ? mainDew + tU : '--'}</b><br><span style='color:#94a3b8'>Baro:<b>${baroTxt}</b>${inTxt}</span></div>"
        String c2 = "<div style='flex:1;${divStyle}'><b style='color:#38bdf8'>Wind &amp; Solar</b><br><b>${lastData.windspeedmph != null ? lastData.windspeedmph + ' ' + wU : '--'}</b> ${dirTxt}<br>Gust:<b>${lastData.windgustmph != null ? lastData.windgustmph + ' ' + wU : '--'}</b> Max:<b>${lastData.maxdailygust != null ? lastData.maxdailygust + ' ' + wU : '--'}</b><br><span style='background:${uvCol};color:#000;font-weight:700;padding:0 4px;border-radius:3px'>UV ${uvVal != null ? uvVal : '--'}</span> <span style='color:#fde047'>${srTxt}</span></div>"
        String c3 = "<div style='flex:1;${divStyle}'><b style='color:#60a5fa'>Rain</b><br>D:<b>${lastData.dailyrainin != null ? lastData.dailyrainin : 0}</b> H:<b>${lastData.hourlyrainin != null ? lastData.hourlyrainin : 0}${mU}</b><br>W:<b>${lastData.weeklyrainin != null ? lastData.weeklyrainin : 0}</b> Y:<b>${totRain != null ? totRain : 0}${mU}</b>${rainExtra}</div>"
        String combo = "<div style='background:#0f172a;color:#f1f5f9;border-radius:8px;padding:${padPx}px;font:${cBody}px/1.3 sans-serif;text-align:left;display:flex;gap:${padPx}px${dirCss}'>${c1}${c2}${c3}</div>"
        tiles.comboTile = combo.take(1020)
    }
    return tiles
}

Map dispatchStationEvents(Map stationObj, Map devices, Map unitSettings, Map opts) {
    def d = devices?.station
    if (!d) return [:]
    Map rawLastData = (stationObj.lastData instanceof Map) ? stationObj.lastData : [:]
    if (!rawLastData) return [:]
    def prevMainTemp = d.currentValue("temperature")

    Boolean keepAll = (opts?.keepAll != false)
    List keepKeys = (opts?.keepKeys instanceof List) ? opts.keepKeys : []
    Map filtered = filterStationLastData(rawLastData, keepAll, keepKeys)
    Map lastData = convertStationLastData(filtered, unitSettings)

    String tU = unitSettings?.tempUnits ?: "°F"
    String wU = unitSettings?.windUnits ?: "mph"
    String mU = unitSettings?.measureUnits ?: "in"
    String bU = unitSettings?.baroUnits ?: "inHg"
    String srUnits = opts?.solarUnits ?: "W/m²"
    Integer srDec = (opts?.solarDecimalFormat != null) ? (opts.solarDecimalFormat as Integer) : null
    Boolean showBatt = (opts?.showBattery != false)
    Boolean legacyAliases = (opts?.emitLegacyAliases == true)
    Map remotes = devices?.remotes ?: [:]
    def pmDev = devices?.pm

    String serverDate = convertToCurrentTimeZone(rawLastData.date?.toString())
    String updatedStr = tileLastUpdated()
    String lastRainDisplayStr = null

    if (lastData.containsKey('lastRain')) {
        try {
            Date dateRain = Date.parse("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", lastData.lastRain.toString())
            String dur = formatElapsedDuration(dateRain)
            if (dur) d.sendEvent(name: "lastRainDuration", value: dur, displayed: false)
        } catch (ignored) {}
    }

    d.sendEvent(name: "scheduleFreqMin", value: opts?.schedulerFreq ?: 15, descriptionText: "AWS Polling Interval")
    d.sendEvent(name: "lastSTupdate", value: updatedStr)
    d.sendEvent(name: "macAddress", value: stationObj.macAddress)

    if (!lastData.containsKey('tempf') && lastData.containsKey('temp1f')) {
        d.sendEvent(name: "temperature", value: lastData.temp1f, units: tU)
    }
    if (!lastData.containsKey('tempf') && lastData.containsKey('humidity1')) {
        d.sendEvent(name: "humidity", value: lastData.humidity1, units: "%", displayed: false)
        d.sendEvent(name: "humidity_display", value: "${lastData.humidity1}%")
    }
    if (!lastData.containsKey('tempinf') && lastData.containsKey('temp1f')) {
        d.sendEvent(name: "tempinf", value: lastData.temp1f, units: tU, displayed: false)
        d.sendEvent(name: "tempinf_display", value: "${lastData.temp1f}${tU}")
    }
    if (!lastData.containsKey('humidityin') && lastData.containsKey('humidity1')) {
        d.sendEvent(name: "humidityin", value: lastData.humidity1, units: "%", displayed: false)
        d.sendEvent(name: "humidityin_display", value: "${lastData.humidity1}%")
    }

    Map infoBase = (stationObj.info instanceof Map) ? stationObj.info : [:]
    d.sendEvent(name: 'pwsName',   value: infoBase?.name)
    d.sendEvent(name: 'location',  value: infoBase?.location ?: infoBase?.coords?.location)
    d.sendEvent(name: 'lat',       value: infoBase?.coords?.coords?.lat)
    d.sendEvent(name: 'lon',       value: infoBase?.coords?.coords?.lon)
    d.sendEvent(name: 'address',   value: infoBase?.coords?.address)
    def elev = infoBase?.coords?.elevation
    d.sendEvent(name: 'elevation', value: (elev != null) ? Math.round(elev as Double).toInteger() : null)

    String solarDispVal = null
    lastData.each { k, v ->
        if (v == null) return
        if (k.contains("rain")) {
            d.sendEvent(name: "${k}_display", value: "${v} ${mU}")
        } else if (k.startsWith("barom")) {
            d.sendEvent(name: "${k}_display", value: "${v} ${bU}")
        } else if (k == 'tempf' || k == 'tempinf' || k == 'dewPoint' || k == 'feelsLikein' || k == 'feelsLike') {
            d.sendEvent(name: "${k}_display", value: "${v}${tU}")
        } else if (k.startsWith("winddir")) {
            d.sendEvent(name: "${k}_display", value: "${v}º")
        } else if (k.startsWith("wind") || k == 'maxdailygust') {
            d.sendEvent(name: "${k}_display", value: "${v} ${wU}")
        } else if (k == 'humidity' || k == 'humidity1' || k == 'humidityin') {
            d.sendEvent(name: "${k}_display", value: "${v}%")
        } else if (k.startsWith("batt") && !showBatt) {
            v = 1
            lastData[k] = 1
        }

        Boolean okToSendEvent = true
        def remoteSensorDev = null
        if (k == 'dateutc') {
            okToSendEvent = false
        } else if (k == 'date') {
            v = serverDate
        } else if (k == 'battin') {
            d.sendEvent(name: 'battery', value: v.toInteger() * 100, units: '%', displayed: false)
            okToSendEvent = false
        } else if (k == 'battout') {
            k = 'battery'
            v = v.toInteger() * 100
        } else if (k == 'battrain') {
            d.sendEvent(name: k, value: (!showBatt ? 100 : v.toString().toInteger() * 100), units: '%', displayed: false)
            okToSendEvent = false
        } else if (k == 'batt_lightning') {
            d.sendEvent(name: k, value: (!showBatt ? 100 : (v.toInteger() == 0 ? 100 : 0)), units: '%', displayed: false)
            okToSendEvent = false
        } else if (PAT_BATT_IDX.matcher(k).matches()) {
            okToSendEvent = false
        } else if (k == 'lastRain') {
            v = convertToCurrentTimeZone(v.toString())
            lastRainDisplayStr = v
        } else if (k == 'lightning_time') {
            v = new Date(v as Long).toString()
        } else if (k == 'tempf') {
            k = 'temperature'
        } else if (k == 'windspeedmph') {
            if (legacyAliases) {
                d.sendEvent(name: "wind", value: v, displayed: false)
                d.sendEvent(name: "windSpeed", value: v, displayed: false)
            }
        } else if (k == 'winddir') {
            d.sendEvent(name: 'wind_cardinal', value: degToCompass(lastData?.winddir, false), displayed: false)
            d.sendEvent(name: 'windDirection', value: lastData?.winddir, displayed: false)
            if (legacyAliases) {
                String windDirLong = degToCompass(lastData?.winddir, true)
                d.sendEvent(name: 'winddirection', value: windDirLong, displayed: false)
                d.sendEvent(name: 'winddir2', value: "${windDirLong} (${lastData.winddir}º)")
                d.sendEvent(name: 'windVector', value: lastData?.winddir, displayed: false)
            }
        } else if (k == 'uv') {
            String uviRange
            switch (v) {
                case { it < 3 }:  uviRange = "Low (${v})"; break
                case { it < 6 }:  uviRange = "Medium (${v})"; break
                case { it < 8 }:  uviRange = "High (${v})"; break
                case { it < 11 }: uviRange = "Very High (${v})"; break
                default:          uviRange = "Extreme (${v})"; break
            }
            d.sendEvent(name: 'ultravioletIndexDisplay', value: uviRange)
            k = 'ultravioletIndex'
        } else if (k == 'yearlyrainin') {
            k = 'totalrainin'
        } else if (k == 'solarradiation') {
            def vDisplay = null
            Float sr = v.toFloat()
            if (srUnits == 'lux') sr = wm2lux(sr)
            else if (srUnits == 'fc') sr = wm2fc(sr)
            if (srDec != null && sr > 0) {
                sr = String.format("%.${srDec}f", sr).toFloat()
                vDisplay = String.format("%,.${srDec}f", sr)
            }
            v = sr
            solarDispVal = "${vDisplay ?: String.format('%,.0f', v)} ${srUnits}"
            d.sendEvent(name: k, value: v, units: srUnits)
            d.sendEvent(name: 'solarradiation_display', value: solarDispVal, units: srUnits)
            k = 'illuminance'
        } else if (k == 'tempinf') {
            remoteSensorDev = remotes[0]
            if (remoteSensorDev) {
                remoteSensorDev.sendEvent(name: "temperature", value: v, units: tU)
                remoteSensorDev.sendEvent(name: "date", value: serverDate, displayed: false)
                remoteSensorDev.sendEvent(name: "lastSTupdate", value: updatedStr, displayed: false)
                def consoleBatt = lastData.containsKey('battout') ? lastData.battout : (lastData.containsKey('battin') ? lastData.battin : null)
                if (consoleBatt != null) {
                    remoteSensorDev.sendEvent(name: "battery", value: consoleBatt.toInteger() * 100, displayed: false)
                }
            }
        } else if (k == 'humidityin') {
            remoteSensorDev = remotes[0]
            if (remoteSensorDev) {
                remoteSensorDev.sendEvent(name: "humidity", value: v, units: "%", displayed: false)
                remoteSensorDev.sendEvent(name: "humidity_display", value: "${v}%")
            }
        } else if (PAT_REMOTE_IDX.matcher(k).matches()) {
            Integer idx = (k =~ /\d+/)[0].toInteger()
            remoteSensorDev = remotes[idx]
            if (remoteSensorDev) {
                remoteSensorDev.sendEvent(name: "temperature", value: v, units: tU)
                remoteSensorDev.sendEvent(name: "lastSTupdate", value: updatedStr, displayed: false)
                remoteSensorDev.sendEvent(name: "date", value: serverDate, displayed: false)
                String battKey = "batt${idx}"
                if (lastData.containsKey(battKey)) {
                    remoteSensorDev.sendEvent(name: "battery", value: lastData[battKey].toInteger() * 100, displayed: false)
                }
            }
            okToSendEvent = false
        } else if (PAT_DEW_IDX.matcher(k).matches()) {
            Integer idx = (k =~ /\d+/)[0].toInteger()
            remoteSensorDev = remotes[idx]
            if (remoteSensorDev) {
                if (legacyAliases) remoteSensorDev.sendEvent(name: "dewpoint", value: v, units: tU)
                remoteSensorDev.sendEvent(name: "dewPoint", value: v, units: tU)
                remoteSensorDev.sendEvent(name: "dewPoint_display", value: "${v}${tU}", units: tU)
            }
            okToSendEvent = false
        } else if (PAT_FEEL_IDX.matcher(k).matches()) {
            Integer idx = (k =~ /\d+/)[0].toInteger()
            remoteSensorDev = remotes[idx]
            if (remoteSensorDev) {
                remoteSensorDev.sendEvent(name: "feelsLike", value: v, units: tU)
                remoteSensorDev.sendEvent(name: "feelsLike_display", value: "${v}${tU}", units: tU)
            }
            okToSendEvent = false
        } else if (PAT_FEELIN_IDX.matcher(k).matches()) {
            Integer idx = (k =~ /\d+/)[0].toInteger()
            remoteSensorDev = remotes[idx]
            if (remoteSensorDev) {
                remoteSensorDev.sendEvent(name: "feelsLikein", value: v, units: tU)
                remoteSensorDev.sendEvent(name: "feelsLikein_display", value: "${v}${tU}", units: tU)
            }
            okToSendEvent = false
        } else if (PAT_HUM_IDX.matcher(k).matches()) {
            Integer idx = (k =~ /\d+/)[0].toInteger()
            remoteSensorDev = remotes[idx]
            if (remoteSensorDev) {
                remoteSensorDev.sendEvent(name: "humidity", value: v, units: "%", displayed: false)
                remoteSensorDev.sendEvent(name: "humidity_display", value: "${v}%")
                if (k.startsWith("soilhum")) {
                    remoteSensorDev.sendEvent(name: "lastSTupdate", value: updatedStr, displayed: false)
                    remoteSensorDev.sendEvent(name: "date", value: serverDate, displayed: false)
                    String smBattKey = "battsm${idx}"
                    String battKey = "batt${idx}"
                    def smBatt = lastData.containsKey(smBattKey) ? lastData[smBattKey] : (lastData.containsKey(battKey) ? lastData[battKey] : null)
                    if (smBatt != null) {
                        remoteSensorDev.sendEvent(name: "battery", value: smBatt.toInteger() * 100, displayed: false)
                    }
                }
            }
            okToSendEvent = false
        } else if (k.startsWith("pm") || k.startsWith("co2") || k.startsWith("aqi")) {
            if (pmDev) {
                String sensorUnits = ''
                if (k.startsWith('co2')) sensorUnits = 'ppm'
                else if (PAT_PM_NUM.matcher(k).matches()) sensorUnits = 'µg/m3'
                else if (k.contains('temp')) sensorUnits = tU
                else if (k.contains('humidity')) sensorUnits = '%'
                pmDev.sendEvent(name: k, value: v, units: sensorUnits)
                pmDev.sendEvent(name: "lastSTupdate", value: updatedStr, displayed: false)
                pmDev.sendEvent(name: "date", value: serverDate, displayed: false)
                if (lastData.containsKey("batt_25")) {
                    pmDev.sendEvent(name: "battery", value: lastData.batt_25.toInteger() * 100, displayed: false)
                } else if (lastData.containsKey("batt_co2")) {
                    pmDev.sendEvent(name: "battery", value: lastData.batt_co2.toInteger() * 100, displayed: false)
                }
            }
            okToSendEvent = false
        }

        if (okToSendEvent) {
            if (k == 'battery' || k == 'date') {
                d.sendEvent(name: k, value: v, displayed: false)
            } else if (k.startsWith("temp")) {
                d.sendEvent(name: k, value: v, units: tU, displayed: false)
            } else if (k == 'feelsLike' || k == 'feelsLikein') {
                d.sendEvent(name: k, value: v, units: tU)
            } else if (k == 'dewPointin' || k == 'dewPoint') {
                d.sendEvent(name: k, value: v, units: tU, displayed: false)
                if (legacyAliases) d.sendEvent(name: k.toLowerCase(), value: v, units: tU, displayed: false)
            } else if (k == 'illuminance') {
                d.sendEvent(name: k, value: v, units: srUnits, displayed: false)
            } else if (k.startsWith("humidity")) {
                d.sendEvent(name: k, value: v, units: '%', displayed: false)
            } else if (k.contains("rain")) {
                d.sendEvent(name: k, value: v, units: mU, displayed: false)
            } else if (k == 'winddir') {
                d.sendEvent(name: k, value: v, units: 'º', displayed: false)
            } else if (k.startsWith("wind") || k == 'maxdailygust') {
                d.sendEvent(name: k, value: v, units: wU, displayed: false)
            } else if (k.startsWith("barom")) {
                d.sendEvent(name: k, value: v, units: bU, displayed: false)
            } else {
                d.sendEvent(name: k, value: v)
            }
        }
    }

    def currMainTemp = lastData.tempf != null ? lastData.tempf : (lastData.temp1f != null ? lastData.temp1f : lastData.tempinf)
    String tempTrendHtml = ""
    if (prevMainTemp != null && currMainTemp != null) {
        Float diff = currMainTemp.toFloat() - prevMainTemp.toFloat()
        if (diff > 0.01f) tempTrendHtml = "<span style='color:#f87171'>▲</span>"
        else if (diff < -0.01f) tempTrendHtml = "<span style='color:#38bdf8'>▼</span>"
    }
    Map htmlTiles = buildStationHtmlTiles(infoBase, lastData, unitSettings, [
        solarUnits         : srUnits,
        solarDisplay       : solarDispVal,
        lastRainStr        : lastRainDisplayStr,
        tempTrendHtml      : tempTrendHtml,
        enableWeatherTile  : (opts?.enableWeatherTile != false),
        enableWindSolarTile: (opts?.enableWindSolarTile != false),
        enableRainTile     : (opts?.enableRainTile != false),
        enableComboTile    : (opts?.enableComboTile != false),
        comboOrientation   : opts?.comboOrientation ?: "horizontal",
        tileSize           : opts?.tileSize ?: "compact"
    ])
    ["weatherTile", "windSolarTile", "rainTile", "comboTile"].each { tileName ->
        if (htmlTiles.containsKey(tileName)) {
            d.sendEvent(name: tileName, value: htmlTiles[tileName])
        } else if (d.currentValue(tileName) != null) {
            d.deleteCurrentState(tileName)
        }
    }
    return lastData
}