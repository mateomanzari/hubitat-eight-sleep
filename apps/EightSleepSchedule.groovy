definition(
    name: "Eight Sleep Schedule",
    namespace: "community.eightsleep",
    author: "Hubitat Eight Sleep Project",
    description: "Optional temperature profile and experimental occupancy automations (0.6.2-beta.6)",
    category: "Convenience",
    singleInstance: false
)

preferences {
    page(name: "mainPage")
}
def mainPage() {
    dynamicPage(name: "mainPage", title: "Eight Sleep Schedule", install: true, uninstall: true) {
        section("Schedule name") {
            label title: "App Name", required: true, defaultValue: "Eight Sleep Schedule"
        }
        section("Bed") {
            input "pod", "capability.actuator", title: "Eight Sleep Pod parent device", required: true, multiple: false
            input "targetSide", "enum", title: "Side (install one app per sleeper)", options: ["left","right","solo"], required: true
        }
        section("Timing") {
            input "relativeTiming", "bool", title: "Relative timing (otherwise fixed clock times)", defaultValue: true
            input "fixedStart", "time", title: "Fixed start time", required: false
            paragraph "Configure up to six stages. Each duration is how long the bed stays at that temperature."
            (1..6).each { n ->
                input "stage${n}Enabled", "bool", title: "Enable stage ${n}", defaultValue: n <= 6, submitOnChange: true
                if (settings["stage${n}Enabled"] != false) {
                    input "stage${n}Level", "decimal", title: "Stage ${n}: temperature (-10 to +10)", defaultValue: [-2,-3,-2,-1,0,1][n-1], required: true
                    input "stage${n}Hours", "number", title: "Stage ${n}: hours", defaultValue: [1,2,1,1,1,1][n-1], required: true
                    input "stage${n}Minutes", "number", title: "Stage ${n}: minutes (0-59)", defaultValue: 0, required: true
                }
            }
            try {
                int total = totalMinutes()
                paragraph "Total scheduled duration: ${(int)(total / 60)} hour(s), ${total % 60} minute(s)"
            } catch (Exception e) {
                paragraph "Check stage values: ${e.message}"
            }
            input "endOff", "bool", title: "Turn bed off at end", defaultValue: true
        }
        section("Manual adjustments") {
            input "resumeAfterManual", "bool", title: "Resume schedule after manual adjustment", defaultValue: true
            input "pollMinutes", "enum", title: "Check for external adjustments every", options: ["2":"2 minutes","3":"3 minutes","5":"5 minutes"], defaultValue: "3"
            paragraph "When enabled, manual changes hold until the next scheduled stage. When disabled, manual changes cancel this side\'s schedule."
        }
        section("Experimental bed occupancy automations") {
            input "occupancyActions", "bool", title: "Enable occupancy actions", defaultValue: false, submitOnChange: true
            if (occupancyActions) {
                paragraph "Whole-bed detection only. Enable the corresponding occupancy detectors on the parent device. Do not use for safety-critical actions."
                input "occupancyActionStart", "time", title: "Action window start (set explicitly)", required: true
                input "occupancyActionEnd", "time", title: "Action window end (set explicitly)", required: true
                input "occupancyLights", "capability.switchLevel", title: "Dimmer lights to turn on when leaving bed", multiple: true, required: false
                input "occupancyBrightness", "number", title: "Light brightness (%)", range: "1..100", defaultValue: 5
                input "occupancyLightsOff", "bool", title: "Turn automation-owned lights off on return", defaultValue: false
                input "occupancyStartSchedule", "bool", title: "Start this side's schedule on confirmed whole-bed entry", defaultValue: false
                input "occupancyStopSchedule", "bool", title: "Stop this schedule on extended vacancy", defaultValue: false
                input "occupancyPowerOff", "bool", title: "Power off this side on extended vacancy", defaultValue: false
                paragraph "Exit lighting requires a prior confirmed occupied state. Unknown states disarm exit actions. Schedule start does not restart an active schedule. Whole-bed occupancy cannot identify which sleeper entered."
            }
        }
        section("Automatic bedtime and morning routines (experimental)") {
            paragraph "Independent of bathroom lighting. Use one app instance per household routine. Requires confirmed occupancy monitoring on the parent."
            ["bedtime", "morning"].each { kind ->
                input "${kind}Enabled", "bool", title: "Enable ${kind} routine", defaultValue: false, submitOnChange: true
                if (settings["${kind}Enabled"]) {
                    input "${kind}Start", "time", title: "${kind} window start", required: true
                    input "${kind}End", "time", title: "${kind} window end", required: true
                    input "${kind}On", "capability.switch", title: "Devices / scene switches / routine triggers to turn on", multiple: true, required: false
                    input "${kind}Off", "capability.switch", title: "Devices to turn off", multiple: true, required: false
                    input "${kind}Buttons", "capability.pushableButton", title: "Scene or routine buttons to push (button 1)", multiple: true, required: false
                    input "${kind}Schedule", "bool", title: kind == "bedtime" ? "Start this temperature schedule" : "Stop this temperature schedule (leave Pod power unchanged)", defaultValue: false
                }
            }
            paragraph "Morning uses the parent's extended vacancy threshold. Bedtime runs once per evening window; morning once per morning window after observed occupancy. Use momentary or automatically resetting virtual switches for repeatable routine triggers. Avoid selecting the existing schedule start/stop switches as routine outputs."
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
    state.occupancyArmed = false
    state.occupancyLast = [:]
    state.routineOccupied = false
    if (occupancyActions || bedtimeEnabled || morningEnabled) {
        subscribe(pod, "bedOccupancy", occupancyChanged)
        subscribe(pod, "quickBedOccupancy", occupancyChanged)
        subscribe(pod, "extendedBedOccupancy", occupancyChanged)
    }
    subscribe(startSwitch, "switch.on", startSchedule)
    if (stopSwitch) subscribe(stopSwitch, "switch.on", stopSchedule)
    subscribe(pod, "${targetSide}Level", observedLevel)
    subscribe(pod, "${targetSide}Mode", observedMode)
    if (state.startAt) { runStage(); runIn(90, "checkManual", [overwrite:true]) }
}
private List<Map> parseStages() {
    List<Map> profile = []
    int offset = 0
    (1..6).each { n ->
        if (settings["stage${n}Enabled"] == false) return
        BigDecimal level = new BigDecimal((settings["stage${n}Level"] != null ? settings["stage${n}Level"] : [-2,-3,-2,-1,0,1][n-1]).toString())
        int hours = (settings["stage${n}Hours"] != null ? settings["stage${n}Hours"] : [1,2,1,1,1,1][n-1]) as int
        int minutes = (settings["stage${n}Minutes"] != null ? settings["stage${n}Minutes"] : 0) as int
        if (level < -10 || level > 10 || level.multiply(10).stripTrailingZeros().scale() > 0)
            throw new IllegalArgumentException("Stage ${n} temperature must be -10 to +10 in 0.1 increments")
        if (hours < 0 || hours > 23 || minutes < 0 || minutes > 59 || hours * 60 + minutes <= 0)
            throw new IllegalArgumentException("Stage ${n} needs a positive duration (minutes 0-59)")
        profile << [minute: offset, level: level]
        offset += hours * 60 + minutes
    }
    if (!profile) throw new IllegalArgumentException("Enable at least one stage")
    if (offset > 1440) throw new IllegalArgumentException("Total duration cannot exceed 24 hours")
    return profile
}
private int totalMinutes() {
    List<Map> profile = parseStages()
    int minutes = 0
    (1..6).each { n ->
        if (settings["stage${n}Enabled"] != false) {
            int h = (settings["stage${n}Hours"] != null ? settings["stage${n}Hours"] : [1,2,1,1,1,1][n-1]) as int
            int m = (settings["stage${n}Minutes"] != null ? settings["stage${n}Minutes"] : 0) as int
            minutes += h * 60 + m
        }
    }
    return minutes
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
    if (now() >= c.timeInMillis + ((totalMinutes()) as long)*60000L) c.add(Calendar.DATE, 1)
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
    // Only an explicit stop-switch event powers off the bed.
    boolean turnOff = (evt != null && evt.name == "switch" && evt.value == "on")
    state.active = false
    state.remove("startAt")
    state.remove("lastStage")
    state.remove("expectedLevel")
    state.remove("mismatchCount")
    unschedule("checkManual")
    unschedule("runStage")
    if (turnOff) {
        try { pod.sideOff(targetSide) }
        catch (Exception e) { log.error "Could not turn off ${targetSide}: ${e.message}" }
    }
    if (stopSwitch && stopSwitch.currentValue("switch") == "on") stopSwitch.off()
}
def runStage() {
    unschedule("runStage")
    if (!state.active || !state.startAt) return
    try {
        long start = state.startAt as long
        long elapsed = now() - start
        long total = ((totalMinutes()) as long)*60000L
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
private boolean nearStageBoundary() {
    if (!state.startAt) return false
    long elapsed = now() - (state.startAt as long)
    // Events arriving around a scheduled transition may report the previous
    // setpoint before the API write has completed. Do not call them overrides.
    return parseStages().any { Math.abs(elapsed - (it.minute as long) * 60000L) < 20000L }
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
        if (nearStageBoundary() || now() - ((state.lastWriteAt ?: 0L) as long) < 90000L) return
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

private boolean occupancyActionHours() {
    if (!occupancyActionStart || !occupancyActionEnd) return false
    def tz = location.timeZone ?: TimeZone.getTimeZone("UTC")
    int current = new Date(now()).format("HHmm", tz) as Integer
    int start = toDateTime(occupancyActionStart).format("HHmm", tz) as Integer
    int end = toDateTime(occupancyActionEnd).format("HHmm", tz) as Integer
    return start == end || (start < end ? current >= start && current < end : current >= start || current < end)
}

def occupancyChanged(evt) {
    if (!occupancyActions && !bedtimeEnabled && !morningEnabled) return
    Map previous = state.occupancyLast ?: [:]
    String prior = previous[evt.name]
    previous[evt.name] = evt.value
    state.occupancyLast = previous
    if (evt.value == "unknown") {
        state.occupancyArmed = false
        state.routineOccupied = false
        return
    }
    if (evt.name == "bedOccupancy" && evt.value == "occupied") state.occupancyArmed = true
    handleRoutineEvent(evt, prior)
    if (!occupancyActions || prior == evt.value || !occupancyActionHours()) return
    if (evt.name == "quickBedOccupancy" && evt.value == "vacant" && prior == "occupied" && state.occupancyArmed) {
        List owned = state.occupancyOwnedLights ?: []
        (occupancyLights ?: []).each { light ->
            try {
                if (light.currentValue("switch") == "off") {
                    light.setLevel((occupancyBrightness ?: 5) as Integer)
                    if (!owned.contains(light.id.toString())) owned.add(light.id.toString())
                }
            } catch (Exception ignored) { log.warn "Occupancy light command failed" }
        }
        state.occupancyOwnedLights = owned
    }
    if (evt.name == "quickBedOccupancy" && evt.value == "occupied" && occupancyLightsOff) {
        List owned = state.occupancyOwnedLights ?: []
        (occupancyLights ?: []).each { light ->
            if (owned.contains(light.id.toString())) {
                try { light.off(); owned.remove(light.id.toString()) }
                catch (Exception ignored) { log.warn "Occupancy light off failed" }
            }
        }
        state.occupancyOwnedLights = owned
    }
    if (evt.name == "bedOccupancy" && evt.value == "occupied" && prior == "vacant" && occupancyStartSchedule && !state.active) startSchedule()
    if (evt.name == "extendedBedOccupancy" && evt.value == "vacant" && prior == "occupied" && state.occupancyArmed) {
        if (occupancyStopSchedule || occupancyPowerOff) stopSchedule()
        if (occupancyPowerOff) {
            try { pod.sideOff(targetSide) }
            catch (Exception ignored) { log.warn "Occupancy power-off failed" }
        }
        state.occupancyArmed = false
    }
}

private String routineWindowKey(String kind) {
    def a = settings[kind + "Start"]
    def b = settings[kind + "End"]
    if (!a || !b) return null
    def tz = location.timeZone ?: TimeZone.getTimeZone("UTC")
    Calendar c = Calendar.getInstance(tz)
    c.timeInMillis = now()
    int current = c.get(Calendar.HOUR_OF_DAY)*60 + c.get(Calendar.MINUTE)
    Date ad = toDateTime(a)
    Date bd = toDateTime(b)
    Calendar t = Calendar.getInstance(tz)
    t.time = ad
    int start = t.get(Calendar.HOUR_OF_DAY)*60 + t.get(Calendar.MINUTE)
    t.time = bd
    int end = t.get(Calendar.HOUR_OF_DAY)*60 + t.get(Calendar.MINUTE)
    if (!(start == end || (start < end ? current >= start && current < end : current >= start || current < end))) return null
    if (start >= end && current < start) c.add(Calendar.DATE, -1)
    return c.time.format("yyyy-MM-dd", tz)
}

private void handleRoutineEvent(evt, String prior) {
    if (evt.name == "bedOccupancy" && evt.value == "occupied") {
        state.routineOccupied = true
        if (bedtimeEnabled && prior == "vacant") runOccupancyRoutine("bedtime")
    }
    if (evt.name == "extendedBedOccupancy" && evt.value == "vacant" && prior == "occupied" && state.routineOccupied) {
        if (morningEnabled) runOccupancyRoutine("morning")
        state.routineOccupied = false
    }
}

private void runOccupancyRoutine(String kind) {
    String key = routineWindowKey(kind)
    if (!key || state[kind + "LastWindow"] == key) return
    state[kind + "LastWindow"] = key
    ["On", "Off", "Buttons"].each { action ->
        (settings[kind + action] ?: []).each { d ->
            try {
                if (d.id.toString() == pod.id.toString() || d.id.toString() == startSwitch?.id?.toString() || d.id.toString() == stopSwitch?.id?.toString()) return
                if (action == "On") d.on()
                else if (action == "Off") d.off()
                else d.push(1)
            } catch (Exception ignored) { log.warn "Occupancy routine device command failed" }
        }
    }
    if (settings[kind + "Schedule"]) {
        if (kind == "bedtime" && !state.active) startSchedule()
        if (kind == "morning" && state.active) stopSchedule()
    }
}
