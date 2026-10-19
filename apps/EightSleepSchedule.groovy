definition(
    name: "Eight Sleep Schedule",
    namespace: "community.eightsleep",
    author: "Hubitat Eight Sleep Project",
    description: "Optional temperature profile for the Eight Sleep Pod parent driver",
    category: "Convenience",
    singleInstance: false
)

preferences {
    page(name: "mainPage")
}
def mainPage() {
    dynamicPage(name: "mainPage", title: "Eight Sleep Schedule", install: true, uninstall: true) {
        section("Bed") {
            input "pod", "capability.actuator", title: "Eight Sleep Pod parent device", required: true, multiple: false
            input "targetSide", "enum", title: "Side", options: ["left","right","solo","both"], defaultValue: "both", required: true
        }
        section("Timing") {
            input "relativeTiming", "bool", title: "Relative timing (otherwise fixed clock times)", defaultValue: true
            input "fixedStart", "time", title: "Fixed start time", required: false
            input "duration", "number", title: "Duration (minutes)", defaultValue: 420, required: true
            input "stages", "text", title: "Minute=level stages", defaultValue: "0=-2,60=-3,180=-2,240=-1,300=0,360=1", required: true
            input "endOff", "bool", title: "Turn bed off at end", defaultValue: true
        }
        section("Manual adjustments") {
            input "resumeAfterManual", "bool", title: "Resume schedule after manual adjustment", defaultValue: true
            paragraph "A manual adjustment can be detected through the parent driver's level events. The app checks for changes after each stage; Alexa commands may not always produce distinguishable events."
        }
        section("Triggers") {
            input "startSwitch", "capability.switch", title: "Virtual switch to start schedule", required: true
            input "stopSwitch", "capability.switch", title: "Optional switch to stop schedule", required: false
        }
    }
}
def installed() { initialize() }
def updated() { unschedule(); unsubscribe(); initialize() }
def initialize() {
    subscribe(startSwitch, "switch.on", startSchedule)
    if (stopSwitch) subscribe(stopSwitch, "switch.on", stopSchedule)
    if (state.startAt) runStage()
}
private List<Map> parseStages() {
    int length = (duration ?: 420) as int
    if (length < 1 || length > 1440) throw new IllegalArgumentException("Duration must be 1-1440 minutes")
    List<Map> result = []
    stages.split(",").each { token ->
        String[] p = token.trim().split("=", -1)
        if (p.size() != 2) throw new IllegalArgumentException("Use minute=level")
        int minute = p[0].trim().toInteger()
        BigDecimal level = new BigDecimal(p[1].trim())
        if (minute < 0 || minute >= length || level < -10 || level > 10 || level.multiply(10).stripTrailingZeros().scale() > 0) throw new IllegalArgumentException("Invalid stage")
        if (result.any { it.minute == minute }) throw new IllegalArgumentException("Duplicate minute")
        result << [minute:minute,level:level]
    }
    if (!result.any { it.minute == 0 }) throw new IllegalArgumentException("Stage at minute 0 required")
    result.sort { it.minute }
}
private long clockAnchor() {
    if (!fixedStart) throw new IllegalArgumentException("Set a fixed start time")
    Date selected = toDateTime(fixedStart)
    Calendar c = Calendar.getInstance(location.timeZone)
    Calendar t = Calendar.getInstance(location.timeZone)
    t.time = selected
    c.set(Calendar.HOUR_OF_DAY, t.get(Calendar.HOUR_OF_DAY))
    c.set(Calendar.MINUTE, t.get(Calendar.MINUTE))
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    if (c.timeInMillis > now()) c.add(Calendar.DATE, -1)
    if (now() >= c.timeInMillis + ((duration ?: 420) as long)*60000L) c.add(Calendar.DATE, 1)
    c.timeInMillis
}
def startSchedule(evt = null) {
    try {
        parseStages()
        unschedule("runStage")
        state.startAt = relativeTiming == false ? clockAnchor() : now()
        state.lastStage = -1
        state.active = true
        runStage()
    } catch (Exception e) { log.error "Schedule start failed: ${e.message}" }
    finally { if (startSwitch.currentValue("switch") == "on") startSwitch.off() }
}
def stopSchedule(evt = null) {
    state.active = false
    state.remove("startAt")
    state.remove("lastStage")
    unschedule("runStage")
    if (stopSwitch && stopSwitch.currentValue("switch") == "on") stopSwitch.off()
}
def runStage() {
    unschedule("runStage")
    if (!state.active || !state.startAt) return
    try {
        long start = state.startAt as long
        long elapsed = now() - start
        long total = ((duration ?: 420) as long)*60000L
        if (elapsed < 0) {
            runIn(Math.max(1,Math.ceil(-elapsed/1000.0) as int),"runStage",[overwrite:true])
            return
        }
        if (elapsed >= total) {
            stopSchedule()
            if (endOff != false) pod.sideOff(targetSide ?: "both")
            return
        }
        List<Map> profile = parseStages()
        int current = -1
        for (int i=0;i<profile.size();i++) if (elapsed >= profile[i].minute*60000L) current=i
        if (current >= 0 && state.lastStage != current) {
            pod.setSideLevel(targetSide ?: "both", profile[current].level)
            state.lastStage = current
        }
        long nextAt = start + total
        if (current+1 < profile.size()) nextAt = Math.min(nextAt,start+profile[current+1].minute*60000L)
        runIn(Math.max(1,Math.ceil((nextAt-now())/1000.0) as int),"runStage",[overwrite:true])
    } catch (Exception e) { log.error "Schedule stage failed: ${e.message}" }
}
