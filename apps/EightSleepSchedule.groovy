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
            input "targetSide", "enum", title: "Side (install one app per sleeper)", options: ["left","right","solo"], required: true, required: true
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
            input "pollMinutes", "enum", title: "Check for external adjustments every", options: ["2":"2 minutes","3":"3 minutes","5":"5 minutes"], defaultValue: "3"
            paragraph "When enabled, manual changes hold until the next scheduled stage. When disabled, manual changes cancel this side\'s schedule."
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
    subscribe(pod, "${targetSide}Level", observedLevel)
    subscribe(pod, "${targetSide}Mode", observedMode)
    if (state.startAt) { runStage(); runIn(90, "checkManual", [overwrite:true]) }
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
        state.expectedLevel = null
        state.lastWriteAt = 0L
        state.mismatchCount = 0
        state.active = true
        runStage()
        runIn(90, "checkManual", [overwrite:true])
    } catch (Exception e) { log.error "Schedule start failed: ${e.message}" }
    finally { if (startSwitch.currentValue("switch") == "on") startSwitch.off() }
}
def stopSchedule(evt = null) {
    state.active = false
    state.remove("startAt")
    state.remove("lastStage")
    state.remove("expectedLevel")
    state.remove("mismatchCount")
    unschedule("checkManual")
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
            if (endOff != false) pod.sideOff(targetSide)
            return
        }
        List<Map> profile = parseStages()
        int current = -1
        for (int i=0;i<profile.size();i++) if (elapsed >= profile[i].minute*60000L) current=i
        if (current >= 0 && state.lastStage != current) {
            state.expectedLevel = profile[current].level.toString()
            state.lastWriteAt = now()
            state.mismatchCount = 0
            pod.setSideLevel(targetSide, profile[current].level)
            state.lastStage = current
        }
        long nextAt = start + total
        if (current+1 < profile.size()) nextAt = Math.min(nextAt,start+profile[current+1].minute*60000L)
        runIn(Math.max(1,Math.ceil((nextAt-now())/1000.0) as int),"runStage",[overwrite:true])
    } catch (Exception e) { log.error "Schedule stage failed: ${e.message}" }
}

/*
 * One installed app instance controls one side. The parent driver remains
 * unchanged. Polling refreshes cloud state and receives level/mode events.
 * A manual adjustment never affects the other side's app instance.
 */
def checkManual() {
    if (!state.active || !state.startAt) return
    try {
        pod.refresh()
        // Events are delivered by refresh; next check stays independent of stages.
    } catch (Exception e) {
        log.warn "Sleep schedule poll failed: ${e.class.simpleName}"
    }
    if (state.active) runIn(Math.max(120, ((pollMinutes ?: "3") as int)*60), "checkManual", [overwrite:true])
}
def observedLevel(evt) {
    if (!state.active || state.expectedLevel == null) return
    try {
        BigDecimal actual = new BigDecimal(evt.value.toString())
        BigDecimal expected = new BigDecimal(state.expectedLevel.toString())
        if (actual.compareTo(expected) == 0) {
            state.mismatchCount = 0
            return
        }
        // Ignore stale status immediately after the app issues its own command.
        if (now() - ((state.lastWriteAt ?: 0L) as long) < 45000L) return
        state.mismatchCount = ((state.mismatchCount ?: 0) as int) + 1
        if (state.mismatchCount < 2) return
        state.mismatchCount = 0
        if (resumeAfterManual == false) {
            log.info "Manual temperature adjustment detected; stopping ${targetSide} schedule"
            stopSchedule()
        } else {
            // Hold manual level until the next stage. No forced correction.
            state.expectedLevel = actual.toString()
            log.info "Manual temperature adjustment detected; holding until next stage"
        }
    } catch (Exception e) { log.warn "Unable to interpret temperature update: ${e.class.simpleName}" }
}
def observedMode(evt) {
    if (!state.active || evt.value != "off") return
    if (now() - ((state.lastWriteAt ?: 0L) as long) < 45000L) return
    // A deliberate power-off always cancels this side's schedule.
    log.info "Bed side switched off; stopping ${targetSide} schedule"
    stopSchedule()
}
