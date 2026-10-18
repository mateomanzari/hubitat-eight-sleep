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
def installed() {
    sendEvent(name: "thermostatMode", value: "heat")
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
    parent.setSideLevel(device.getDataValue("side"), value)
    // Reflect requested value; subsequent parent refresh will reconcile actual state.
    sendEvent(name: "heatingSetpoint", value: value)
    sendEvent(name: "thermostatSetpoint", value: value)
    sendEvent(name: "comfortLevel", value: value)
}
def setHeatingSetpoint(Number value) { applyLevel(value) }
def setCoolingSetpoint(Number value) { applyLevel(value) }
def setThermostatSetpoint(Number value) { applyLevel(value) }
def setThermostatMode(String mode) {
    if (mode == "off") off()
    else if (mode == "heat" || mode == "auto") heat()
}
def heat() { parent.sideOn(device.getDataValue("side")); sendEvent(name:"thermostatMode",value:"heat") }
def off() { parent.sideOff(device.getDataValue("side")); sendEvent(name:"thermostatMode",value:"off") }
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
