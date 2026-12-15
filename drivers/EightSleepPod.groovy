/*
 * Eight Sleep Pod (Unofficial) - Hubitat C-8 driver
 * Experimental v0.6.2-beta.1. No endorsement by Eight Sleep.
 * Reference: https://github.com/steipete/eightctl
 *
 * Credentials are entered in Hubitat device preferences, never in source.
 * State and settings are stored locally by Hubitat. Do not share hub backups
 * or diagnostic dumps containing device configuration.
 */
import groovy.json.JsonOutput
import java.net.URLEncoder
import groovy.transform.Field

metadata {
    definition(name: "Eight Sleep Pod (Unofficial)", namespace: "community.eightsleep", author: "Hubitat Eight Sleep Project") {
        capability "Actuator"
        capability "Switch"
        capability "Refresh"
        capability "Initialize"
        command "testPresenceStream"
        command "stopPresenceStream"
        attribute "presenceStreamStatus", "string"
        attribute "presenceProbeResult", "string"
        capability "TemperatureMeasurement"
        command "refreshRoomTemperature"
        attribute "bedTemperature", "number"
        attribute "bedTemperatureStatus", "string"
        attribute "bedTemperatureTimestamp", "string"
        attribute "bedTemperatureAgeMinutes", "number"
        attribute "leftBedTemperature", "number"
        attribute "leftBedTemperatureStatus", "string"
        attribute "leftBedTemperatureTimestamp", "string"
        attribute "leftBedTemperatureAgeMinutes", "number"
        attribute "rightBedTemperature", "number"
        attribute "rightBedTemperatureStatus", "string"
        attribute "rightBedTemperatureTimestamp", "string"
        attribute "rightBedTemperatureAgeMinutes", "number"
        attribute "roomTemperatureTimestamp", "string"
        attribute "roomTemperatureAgeMinutes", "number"
        attribute "roomTemperatureStatus", "string"
        attribute "roomTemperatureDiagnostic", "string"
        command "discover"
        command "setLevel", [[name: "Level (-10 to 10)", type: "NUMBER"]]
        command "setSideLevel", [[name: "Side", type: "ENUM", constraints: ["left", "right", "both"]], [name: "Level (-10 to 10)", type: "NUMBER"]]
        command "sideOn", [[name: "Side", type: "ENUM", constraints: ["left", "right", "both"]]]
        command "sideOff", [[name: "Side", type: "ENUM", constraints: ["left", "right", "both"]]]
        attribute "leftMode", "string"
        attribute "rightMode", "string"
        attribute "soloMode", "string"
        attribute "leftLevel", "number"
        attribute "rightLevel", "number"
        attribute "soloLevel", "number"
        attribute "availableSides", "string"
        attribute "lastError", "string"
    }
    preferences {
        input name: "enablePresenceProbe", type: "bool", title: "Experimental: allow manual 60-second bed sensor stream test", defaultValue: false
        input name: "ambientPolling", type: "bool", title: "Experimental: poll sleep-session temperatures every 15 minutes", defaultValue: false
        input name: "email", type: "string", title: "Eight Sleep account email", required: true
        input name: "password", type: "password", title: "Eight Sleep password", required: true
        input name: "defaultSide", type: "enum", title: "Default control side (Both controls all assigned sides)", options: ["left", "right", "both"], defaultValue: "left", required: true
        input name: "deviceIdOverride", type: "string", title: "Device ID (optional; leave blank for automatic discovery)", required: false
        input name: "createVoiceChildren", type: "bool", title: "Create Alexa voice thermostat child devices (requires child driver)", defaultValue: false
        input name: "logEnable", type: "bool", title: "Enable diagnostic logs (no secrets)", defaultValue: false
    }
}

@Field static final String AUTH_URL = "https://auth-api.8slp.net/v1/tokens"
@Field static final String CLIENT_API = "https://client-api.8slp.net/v1"
@Field static final String APP_API = "https://app-api.8slp.net/v1"
// Public mobile app OAuth client credentials, as documented in eightctl.
@Field static final String CLIENT_ID = "0894c7f33bb94800a03f1f4df13a4f38"
@Field static final String CLIENT_SECRET = "f0954a3ed5763ba3d06834c73731a32f15f168f47d4f164751275def86db0c76"

def installed() { sendEvent(name: "switch", value: "off"); sendEvent(name: "lastError", value: "") }
def updated() {
    stopPresenceStream()
    unschedule()
    if (ambientPolling) runEvery15Minutes("refreshRoomTemperature")
    state.remove("accessToken")
    state.remove("encryptedAccessToken")
    state.remove("tokenExpiresAt")
    state.remove("sideUsers")
    state.remove("deviceId")
    state.remove("accountUserId")
    if (email && password) {
        discover()
    }
}
def initialize() { stopPresenceStream(); discover() }

private void reportError(String msg) {
    log.warn "Eight Sleep: ${msg}"
    sendEvent(name: "lastError", value: msg.take(250))
}
private void clearError() { sendEvent(name: "lastError", value: "") }
private void debugMsg(String msg) { if (logEnable) log.debug "Eight Sleep: ${msg}" }

private void authenticate() {
    if (!email || !password) throw new IllegalStateException("Configure email and password first")
    String form = [
        grant_type: "password", username: email, password: password,
        client_id: CLIENT_ID, client_secret: CLIENT_SECRET
    ].collect { k, v -> "${URLEncoder.encode(k, 'UTF-8')}=${URLEncoder.encode(v.toString(), 'UTF-8')}" }.join("&")
    Map result = [:]
    httpPost([
        uri: AUTH_URL,
        requestContentType: "application/x-www-form-urlencoded",
        contentType: "application/json",
        body: form,
        timeout: 20
    ]) { resp ->
        if (resp.status != 200) throw new IllegalStateException("Authentication HTTP ${resp.status}")
        result = resp.data instanceof Map ? resp.data : [:]
    }
    if (!result.access_token) throw new IllegalStateException("Authentication did not return a token")
    state.encryptedAccessToken = encrypt(result.access_token.toString())
    state.remove("accessToken")
    Integer lifetime = (result.expires_in ?: 3600) as Integer
    state.tokenExpiresAt = now() + Math.max(60, lifetime - 90) * 1000L
    if (result.userId) state.accountUserId = result.userId.toString()
    debugMsg("Authenticated successfully")
}

private Object api(String method, String url, Map payload = null, boolean retry = true) {
    // Migrate previously cached plaintext tokens and keep only encrypted state.
    if (state.accessToken) {
        state.encryptedAccessToken = encrypt(state.accessToken.toString())
        state.remove("accessToken")
    }
    if (!state.encryptedAccessToken || now() >= ((state.tokenExpiresAt ?: 0L) as Long)) authenticate()
    Object result = null
    Map args = [
        uri: url, contentType: "application/json", timeout: 20,
        headers: [
            Authorization: "Bearer ${decrypt(state.encryptedAccessToken.toString())}",
            Accept: "application/json",
            "User-Agent": "okhttp/4.9.3"
        ]
    ]
    if (payload != null) {
        args.requestContentType = "application/json"
        args.body = JsonOutput.toJson(payload)
    }
    try {
        Closure callback = { resp ->
            if (resp.status >= 300) throw new IllegalStateException("HTTP ${resp.status}")
            result = resp.data
        }
        if (method == "GET") httpGet(args, callback)
        else if (method == "PUT") httpPut(args, callback)
        else throw new IllegalArgumentException("Unsupported HTTP method")
        return result
    } catch (Exception e) {
        String message = e.message ?: e.class.simpleName
        // Avoid logging request details, which may contain auth headers.
        if (retry && (message.contains("401") || message.contains("Unauthorized"))) {
            state.remove("encryptedAccessToken")
            state.remove("accessToken")
            state.remove("tokenExpiresAt")
            authenticate()
            return api(method, url, payload, false)
        }
        throw new IllegalStateException("API ${method} failed: ${message.replaceAll(/https?:\\/\\/\\S+/, '[URL]')}")
    }
}

private String accountId() {
    if (state.accountUserId) return state.accountUserId.toString()
    Map response = api("GET", "${CLIENT_API}/users/me") as Map
    String id = response?.user?.userId?.toString()
    if (!id) throw new IllegalStateException("Could not resolve account user")
    state.accountUserId = id
    return id
}

def discover() {
    try {
        Map me = api("GET", "${CLIENT_API}/users/me") as Map
        if (me?.user?.userId) state.accountUserId = me.user.userId.toString()
        String deviceId = deviceIdOverride?.trim() ?: (me?.user?.currentDevice?.id ?: me?.user?.devices?.find { it })?.toString()
        // Some accounts lack a currentDevice: use household summary as fallback.
        if (!deviceId) {
            Map household = api("GET", "${APP_API}/household/users/${accountId()}/summary") as Map
            for (def h : (household?.households ?: [])) {
                for (def s : (h?.sets ?: [])) {
                    def d = (s?.devices ?: []).find { it?.deviceId }
                    if (d) { deviceId = d.deviceId.toString(); break }
                }
                if (deviceId) break
            }
        }
        if (!deviceId) throw new IllegalStateException("No Pod device found; enter Device ID override")
        state.deviceId = deviceId
        String filter = URLEncoder.encode("leftUserId,rightUserId,awaySides", "UTF-8")
        Map response = api("GET", "${CLIENT_API}/devices/${URLEncoder.encode(deviceId, 'UTF-8')}?filter=${filter}") as Map
        Map info = (response?.result ?: [:]) as Map
        String left = info?.leftUserId?.toString()
        String right = info?.rightUserId?.toString()
        Map away = info?.awaySides instanceof Map ? info.awaySides : [:]
        if (away.leftUserId && away.rightUserId && away.leftUserId != away.rightUserId) {
            left = away.leftUserId.toString(); right = away.rightUserId.toString()
        } else {
            if (!left && away.leftUserId) left = away.leftUserId.toString()
            if (!right && away.rightUserId) right = away.rightUserId.toString()
        }
        Map sides = [:]
        state.singlePhysicalSide = left && !right ? "left" : (right && !left ? "right" : null)
        if (left && right && left != right) {
            sides.left = left
            sides.right = right
        } else if (left || right) {
            sides.solo = left ?: right
        }
        if (!sides) throw new IllegalStateException("Pod has no resolvable side assignments")
        state.sideUsers = sides
        sendEvent(name: "availableSides", value: sides.keySet().sort().join(","))
        clearError()
        debugMsg("Discovered sides: ${sides.keySet().join(',')}")
        syncVoiceChildren()
        refresh()
    } catch (Exception e) { reportError("Discovery failed: ${e.message}") }
}

private void syncVoiceChildren() {
    if (!createVoiceChildren) return
    List<String> targets = (state.sideUsers?.keySet() ?: []).sort() as List<String>
    if (targets.containsAll(["left", "right"])) targets << "both"
    targets.each { side ->
        String dni = "${device.deviceNetworkId}-voice-${side}"
        if (!getChildDevice(dni)) {
            try {
                addChildDevice("community.eightsleep", "Eight Sleep Voice Thermostat", dni,
                    [name: "Bed ${side.capitalize()}", label: "Bed ${side.capitalize()}", isComponent: false,
                     data: [side: side]])
            } catch (Exception e) {
                reportError("Could not create voice child ${side}: ${e.message}")
            }
        }
    }
}
private List<String> selectedSides(String requested) {
    Map sides = state.sideUsers instanceof Map ? state.sideUsers : [:]
    if (!sides) throw new IllegalStateException("Run Discover first")
    String target = requested?.toLowerCase() ?: "left"
    if (target == "both") return sides.keySet().sort() as List<String>
    if (sides.containsKey("solo") && (target == state.singlePhysicalSide)) return ["solo"]
    if (!sides.containsKey(target)) throw new IllegalArgumentException("Side ${target} unavailable; discovered ${sides.keySet()}")
    return [target]
}

private void writeState(String side, String mode) {
    String userId = state.sideUsers[side]
    api("PUT", "${APP_API}/users/${userId}/temperature", [currentState: [type: mode]])
}

private void runPower(String requested, boolean enabled) {
    try {
        selectedSides(requested).each { side -> writeState(side, enabled ? "smart" : "off") }
        clearError()
        refresh()
    } catch (Exception e) { reportError("Power command failed: ${e.message}") }
}
def on() { runPower(defaultSide, true) }
def off() { runPower(defaultSide, false) }
def sideOn(String side) { runPower(side, true) }
def sideOff(String side) { runPower(side, false) }

def setLevel(Number level) { setSideLevel(defaultSide, level) }
def setSideLevel(String side, Number level) {
    try {
        if (level == null || level.doubleValue() < -10 || level.doubleValue() > 10 || (level.doubleValue() * 10) != Math.round(level.doubleValue() * 10)) {
            throw new IllegalArgumentException("Level must be -10 to +10 in 0.1 increments")
        }
        selectedSides(side).each { selected ->
            writeState(selected, "smart")
            api("PUT", "${APP_API}/users/${state.sideUsers[selected]}/temperature", [currentLevel: Math.round(level.doubleValue() * 10) as Integer])
        }
        clearError()
        refresh()
    } catch (Exception e) { reportError("Temperature command failed: ${e.message}") }
}

def refresh() {
    try {
        List<String> sides = selectedSides("both")
        boolean anyOn = false
        sides.each { side ->
            String userId = state.sideUsers[side]
            Map status = api("GET", "${APP_API}/users/${userId}/temperature") as Map
            String mode = status?.currentState?.type?.toString() ?: "unknown"
            sendEvent(name: "${side}Mode", value: mode)
            if (status?.currentLevel != null) sendEvent(name: "${side}Level", value: ((status.currentLevel as BigDecimal) / 10).stripTrailingZeros())
            if (mode != "off" && mode != "unknown") anyOn = true
            if (createVoiceChildren) {
                def child = getChildDevice("${device.deviceNetworkId}-voice-${side}")
                if (child) child.syncFromParent(status?.currentLevel != null ? (status.currentLevel as BigDecimal) / 10 : null, mode)
            }

        }
        if (createVoiceChildren && sides.containsAll(["left", "right"])) {
            def bothChild = getChildDevice("${device.deviceNetworkId}-voice-both")
            if (bothChild) bothChild.syncFromParent(null, anyOn ? "smart" : "off")
        }
        sendEvent(name: "switch", value: anyOn ? "on" : "off")
        clearError()
    } catch (Exception e) { reportError("Refresh failed: ${e.message}") }
}


// Experimental read-only telemetry; never changes Pod comfort or power.
def refreshRoomTemperature() {
    try {
        def tz = location.timeZone ?: TimeZone.getTimeZone("UTC")
        String zone = URLEncoder.encode(tz.ID, "UTF-8")
        String from = new Date(now() - 7L * 86400000L).format("yyyy-MM-dd", tz)
        String to = new Date(now()).format("yyyy-MM-dd", tz)
        Map users = state.sideUsers instanceof Map ? state.sideUsers : [:]
        String account = accountId()
        Map targets = [:]
        users.each { side, id -> if (id) targets[side] = id.toString() }
        if (!targets.values().contains(account)) targets.account = account
        Map cache = [:]
        Map latest = [:]
        Map outcomes = [:]
        List responses = []
        targets.each { label, id ->
            if (!cache.containsKey(id)) {
                Map entry = [:]
                try {
                    String uid = URLEncoder.encode(id.toString(), "UTF-8")
                    def result = api("GET", "${CLIENT_API}/users/${uid}/trends?tz=${zone}&from=${from}&to=${to}&include-main=false&include-all-sessions=true&model-version=v2")
                    if (!(result instanceof Map) || !(result.days instanceof List)) {
                        entry.status = "Malformed days response"
                    } else {
                        entry.status = result.days.isEmpty() ? "Empty history" : "History returned"
                        entry.days = result.days
                    }
                } catch (Exception e) {
                    // Report only a recognized HTTP status, never the raw error or identifiers.
                    String message = e.message ?: ""
                    def match = message =~ /(?i)(?:HTTP\s*|status(?: code)?[ :=]+|\b)([45][0-9]{2})\b/
                    entry.status = match.find() ? "HTTP ${match.group(1)}" : "Request failed"
                }
                cache[id] = entry
            }
            Map entry = cache[id]
            outcomes[label] = entry.status
            int sessions = 0
            int roomPoints = 0
            int bedPoints = 0
            (entry.days ?: []).each { day ->
                (day?.sessions ?: []).each { session ->
                    sessions++
                    ["tempRoomC", "tempBedC"].each { key ->
                        def points = session?.timeseries?.get(key)
                        if (points instanceof List) {
                            if (key == "tempRoomC") roomPoints += points.size()
                            else bedPoints += points.size()
                            points.each { point ->
                                def sample = temperatureSample(point)
                                if (sample) {
                                    String dest = key == "tempRoomC" ? "room" : "bed"
                                    if (!latest[dest] || sample.stamp > latest[dest].stamp) latest[dest] = sample
                                    if (key == "tempBedC") {
                                        String physical = label == "solo" ? state.singlePhysicalSide : label
                                        if (physical in ["left", "right"]) {
                                            String sideKey = physical + "Bed"
                                            if (!latest[sideKey] || sample.stamp > latest[sideKey].stamp) latest[sideKey] = sample
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            responses.add("${label}:${entry.status},days=${entry.days?.size() ?: 0},sessions=${sessions},roomPoints=${roomPoints},bedPoints=${bedPoints}")
        }
        String relationship = users.findAll { side, id -> id?.toString() == account }.keySet().join(",") ?: "not assigned"
        sendEvent(name: "roomTemperatureDiagnostic", value: ("account=" + relationship + "; " + responses.join(" | ")).take(900))
        String overall = outcomes.values().join(", ")
        publishMeasuredTemperature("roomTemperature", "temperature", latest.room, overall, tz)
        publishMeasuredTemperature("bedTemperature", "bedTemperature", latest.bed, overall, tz)
        ["left", "right"].each { side ->
            String label = users.containsKey(side) ? side : (users.containsKey("solo") && state.singlePhysicalSide == side ? "solo" : null)
            publishMeasuredTemperature(side + "BedTemperature", side + "BedTemperature", latest[side + "Bed"], label ? outcomes[label] : "Side not assigned", tz)
        }
    } catch (Exception ignored) {
        ["roomTemperature", "bedTemperature", "leftBedTemperature", "rightBedTemperature"].each { prefix ->
            sendEvent(name: prefix + "Status", value: "Telemetry request failed")
        }
        sendEvent(name: "roomTemperatureDiagnostic", value: "Telemetry request failed before completion")
    }
}

private Map temperatureSample(def point) {
    if (!(point instanceof List) || point.size() < 2 || !(point[1] instanceof Number)) return null
    try {
        Long stamp
        if (point[0] instanceof Number) {
            stamp = point[0].longValue()
            if (stamp < 100000000000L) stamp *= 1000L
        } else {
            stamp = java.time.OffsetDateTime.parse(point[0].toString()).toInstant().toEpochMilli()
        }
        if (stamp <= 0 || stamp > now() + 60000L) return null
        return [stamp: stamp, value: point[1] as BigDecimal]
    } catch (Exception ignored) { return null }
}

private void publishMeasuredTemperature(String prefix, String attributeName, Map sample, String outcome, def tz) {
    if (!sample) {
        sendEvent(name: prefix + "Status", value: "Unavailable: " + (outcome ?: "No history") + "; no usable sample")
        return
    }
    BigDecimal age = Math.max(0L, now() - (sample.stamp as Long)) / 60000.0
    sendEvent(name: prefix + "Timestamp", value: new Date(sample.stamp as Long).format("yyyy-MM-dd HH:mm:ss z", tz))
    sendEvent(name: prefix + "AgeMinutes", value: age.setScale(1, java.math.RoundingMode.HALF_UP))
    sendEvent(name: prefix + "Status", value: age <= 30 ? "Current (within 30 min)" : "Stale")
    if (age <= 30) {
        String unit = location.temperatureScale == "C" ? "C" : "F"
        BigDecimal value = sample.value as BigDecimal
        if (unit == "F") value = value * 9 / 5 + 32
        sendEvent(name: attributeName, value: value.setScale(1, java.math.RoundingMode.HALF_UP), unit: unit)
    }
}

// Bounded transport probe only. No occupancy inference, raw sample storage or automation.
def testPresenceStream() {
    if (!enablePresenceProbe) {
        sendEvent(name: "presenceStreamStatus", value: "disabled")
        return
    }
    stopPresenceStream()
    try {
        if (!state.deviceId) discover()
        if (!state.deviceId) throw new IllegalStateException("No device")
        if (!state.encryptedAccessToken || now() >= ((state.tokenExpiresAt ?: 0L) as Long)) authenticate()
        state.presenceProbeActive = true
        sendEvent(name: "presenceProbeResult", value: "Waiting for valid NDJSON")
        sendEvent(name: "presenceStreamStatus", value: "connecting")
        runIn(60, "stopPresenceStream")
        String id = URLEncoder.encode(state.deviceId.toString(), "UTF-8")
        interfaces.eventStream.connect("${APP_API}/devices/${id}/live", [
            headers: [Authorization: "Bearer ${decrypt(state.encryptedAccessToken.toString())}", Accept: "application/x-ndjson"],
            rawData: true, readTimeout: 90
        ])
    } catch (Exception ignored) {
        stopPresenceStream()
        sendEvent(name: "presenceStreamStatus", value: "connection failed")
    }
}

def stopPresenceStream() {
    boolean wasActive = state.presenceProbeActive == true
    state.presenceProbeActive = false
    unschedule("stopPresenceStream")
    if (wasActive) {
        try { interfaces.eventStream.close() } catch (Exception ignored) {}
    }
    sendEvent(name: "presenceStreamStatus", value: enablePresenceProbe ? "stopped" : "disabled")
}

def parse(String message) {
    if (!enablePresenceProbe || state.presenceProbeActive != true || !message) return
    // Only inspect until the first valid frame; never log or persist incoming samples.
    if (device.currentValue("presenceProbeResult") == "Valid piezo NDJSON received") return
    message.readLines().each { line ->
        try {
            def frame = new groovy.json.JsonSlurper().parseText(line.trim())
            if (frame instanceof Map && frame.type == "piezo" && frame.timestamp && frame.samples instanceof List && frame.samples.size() == 10 && frame.samples.every { it instanceof Number }) {
                sendEvent(name: "presenceProbeResult", value: "Valid piezo NDJSON received")
                sendEvent(name: "presenceStreamStatus", value: "receiving")
            }
        } catch (Exception ignored) {}
    }
}

def eventStreamStatus(String message) {
    if (state.presenceProbeActive != true) return
    String status = (message ?: "").toLowerCase()
    if (status.contains("error") || status.contains("closed") || status.contains("disconnect")) {
        stopPresenceStream()
        sendEvent(name: "presenceStreamStatus", value: "stream ended or failed")
    }
}
