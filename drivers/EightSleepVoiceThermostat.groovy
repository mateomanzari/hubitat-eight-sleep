/*
 * Alexa-facing signed comfort setpoint, -10..+10.
 * Child of Eight Sleep Pod (Unofficial). Never talks to cloud directly.
 */
metadata {
    definition(name: "Eight Sleep Voice Thermostat", namespace: "community.eightsleep", author: "Hubitat Eight Sleep Project") {
        capability "Thermostat"
        capability "Refresh"
        attribute "comfortLevel", "number"
    }
}
private String targetSide() {
    // Hubitat child data values can be unavailable in some device contexts.
    // The parent creates a stable DNI ending in -voice-left/right/both/solo.
    String dni = device.deviceNetworkId?.toString()?.toLowerCase()
    String side = null
    def match = (dni =~ /-voice-(left|right|solo|both)$/)
    if (match.find()) side = match.group(1)
    if (!(side in ["left", "right", "solo", "both"])) {
        throw new IllegalStateException("Cannot determine voice child side from device network ID")
    }
    return side
}
def installed() {
    sendEvent(name: "thermostatMode", value: "heat")
    if (device.currentValue("heatingSetpoint") == null) {
        sendEvent(name: "heatingSetpoint", value: 0)
        sendEvent(name: "thermostatSetpoint", value: 0)
    }
    sendEvent(name: "thermostatOperatingState", value: "idle")
    sendEvent(name: "thermostatFanMode", value: "auto")
    sendEvent(name: "supportedThermostatModes", value: groovy.json.JsonOutput.toJson(["heat", "off"]))
    sendEvent(name: "supportedThermostatFanModes", value: groovy.json.JsonOutput.toJson(["auto"]))
}
def updated() { installed() }
private void applyLevel(Number value) {
    if (value == null || value.doubleValue() < -10 || value.doubleValue() > 10) {
        log.warn "Comfort setpoint must be between -10 and 10"
        return
    }
    String side = targetSide()
    log.info "Eight Sleep voice child ${device.displayName}: set ${side} comfort level to ${value}"
    // Return to Alexa promptly. Coalesce rapid setpoint changes on this child.
    state.pendingComfortLevel = value
    runIn(1, "applyPendingComfortLevel", [overwrite: true])
    sendEvent(name: "heatingSetpoint", value: value)
    sendEvent(name: "thermostatSetpoint", value: value)
    sendEvent(name: "comfortLevel", value: value)
}
def applyPendingComfortLevel() {
    Number value = state.pendingComfortLevel as BigDecimal
    state.remove("pendingComfortLevel")
    if (value == null) return
    String side = targetSide()
    log.info "Eight Sleep voice child ${device.displayName}: applying ${side} comfort level ${value}"
    parent.setSideLevel(side, value)
}
def setHeatingSetpoint(Number value) { applyLevel(value) }
def setCoolingSetpoint(Number value) { applyLevel(value) }
def setThermostatSetpoint(Number value) { applyLevel(value) }
def setThermostatMode(String mode) {
    if (mode == "off") off()
    else if (mode == "heat" || mode == "auto") heat()
}
def heat() { parent.sideOn(targetSide()); sendEvent(name:"thermostatMode",value:"heat") }
def off() { parent.sideOff(targetSide()); sendEvent(name:"thermostatMode",value:"off") }
def auto() { heat() }
def cool() { heat() }
def emergencyHeat() { heat() }
def setThermostatFanMode(String mode) { fanAuto() }
def fanAuto() { sendEvent(name:"thermostatFanMode",value:"auto") }
def fanOn() { fanAuto() }
def fanCirculate() { fanAuto() }
def refresh() { parent.refresh() }
def syncFromParent(Number level, String mode) {
    if (level != null) {
        sendEvent(name:"heatingSetpoint",value:level)
        sendEvent(name:"thermostatSetpoint",value:level)
        sendEvent(name:"comfortLevel",value:level)
    }
    sendEvent(name:"thermostatMode",value:mode == "off" ? "off" : "heat")
}
