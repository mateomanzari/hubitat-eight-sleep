# Hubitat Eight Sleep

Native Hubitat integration for Eight Sleep Pod devices, initially targeting Pod 5 and Hubitat C-8.

**Status:** Experimental. Tested on Hubitat C-8: OAuth login, left/right discovery, temperature changes, and side on/off commands work.

## Goal

Control an Eight Sleep Pod from Hubitat Rule Machine, independently of Alexa, Home Assistant, a running Mac, or additional hardware. This uses an **unofficial, cloud-dependent Eight Sleep API**; compatibility can change without notice, and a subscription-free experience is a goal rather than a guarantee.

## Requirements

- Authentication and token renewal performed by the Hubitat driver
- Discovery of household devices and user/side assignments
- Left and right temperature setpoints, independently or together; handle a solo-user configuration
- Per-side on/off commands and status reporting
- Hubitat Rule Machine actions
- Useful diagnostics with secrets redacted
- No hardcoded user credentials, tokens, or household/device/user identifiers in committed source

## Existing validation

On a Mac, the [eightctl](https://github.com/steipete/eightctl) CLI authenticated successfully to an Eight Sleep Pod 5 and obtained household device/user assignments. After a guest was configured on the right side, the account showed separate left and right users. A CLI temperature command succeeded, but actual Hubitat HTTP connectivity, OAuth flow, on/off actions, accurate status, and long-running renewal behavior **remain untested**.

## API implementation reference

Source of truth: [steipete/eightctl](https://github.com/steipete/eightctl), especially:

- [internal/client/temperature.go](https://github.com/steipete/eightctl/blob/main/internal/client/temperature.go)
- [internal/client/auth.go](https://github.com/steipete/eightctl/blob/main/internal/client/auth.go)
- [internal/client/eightsleep.go](https://github.com/steipete/eightctl/blob/main/internal/client/eightsleep.go)

The current reference implements:

- `PUT /v1/users/{userId}/temperature` with `{"currentState":{"type":"smart"}}` to turn on
- `PUT /v1/users/{userId}/temperature` with `{"currentState":{"type":"off"}}` to turn off
- Temperature setting requires smart mode first, followed by `{"currentLevel":N}`, where N is an integer from -100 to +100
- `GET /v1/users/{userId}/temperature` for current mode and level
- OAuth password grant at `https://auth-api.8slp.net/v1/tokens`; API host `https://app-api.8slp.net`

**Important:** Implement request headers, OAuth parameters, household endpoints, token lifetime, retries, and user discovery by inspecting the reference source; do not infer them from this summary.

## Security

Enter account credentials only in the Hubitat device preferences. Never commit passwords, OAuth tokens, user IDs, household IDs, or device IDs. Avoid exposing secrets in debug logs. Keep the repository private until ready for public release.

## Development phases

1. Implement minimal standalone Groovy driver: authenticate, select side, get status, on/off, set temperature.
2. Test installation and actual network calls on Hubitat C-8; resolve compatibility issues.
3. Implement household discovery, dual-side/solo handling and Rule Machine ergonomics.
4. Add retry/backoff, secure credential handling, token renewal and diagnostics.
5. Write installation instructions and validate end-to-end bedtime automation.

## License

No license has been selected. Do not copy large sections of upstream code without preserving applicable attribution and license terms.

## Attribution

This independent Hubitat Groovy driver is **not a fork or runtime dependency** of [eightctl](https://github.com/steipete/eightctl) by Peter Steinberger and contributors. Their MIT-licensed project is the principal technical reference for the unofficial Eight Sleep cloud API. We acknowledge and thank its maintainers. Upstream eightctl changes do not automatically affect this driver; Eight Sleep API changes may affect both.

## Driver temperature scale

Commands accept -10 to +10 in 0.1 increments; the driver converts to API levels by multiplying by ten. Status level attributes use the same scale. For example, `setSideLevel(left, -3)` sends API level -30. Side power commands remain separate.

## Physical Pod button investigation

**Not implemented.** The native Hubitat cloud driver currently has no known event stream for Pod 5 center-button presses, so it cannot yet remap single/double/triple presses. Do not claim gesture support without finding and testing a supported or unofficial event mechanism. Research button configuration APIs and device event transport first. A local-firmware replacement such as sleepypod is a separate, more invasive approach, not a dependency of this driver.

## Hubitat token security

Hubitat's State Variables UI can show the cached bearer token to administrators. Do not share screenshots of that area or hub backups. Investigate moving token storage to a less visible mechanism, subject to Hubitat platform constraints, before a public release.

## Hubitat Package Manager (experimental)

`packageManifest.json` and `repository.json` provide HPM package metadata. **This repository is currently private:** the `raw.githubusercontent.com` URLs in these manifests are not publicly downloadable, so HPM installation/update checking cannot work from them yet. Make the source publicly readable or publish a separate public distribution repository before testing HPM installs. For an existing manually installed driver, investigate HPM's Match Up workflow after publication; do not assume an HPM install will automatically adopt the existing driver.

## Cached token protection (v0.3.0)

The driver now uses Hubitat's `encrypt()`/`decrypt()` methods to store the bearer token encrypted in `state.encryptedAccessToken`. It removes the legacy plaintext `state.accessToken` on subsequent API requests and when saving preferences. This is protection against casually exposing the bearer token in State Variables, **not a guarantee against hub administrators or compromised hub backups**. The password preference uses Hubitat's `password` input type. Test the upgraded driver on the hub before relying on it. Avoid copying state screenshots or logging secrets.

## v0.4 beta: Away mode (unverified on physical Pod)

`awayOn(side)` and `awayOff(side)` accept `left`, `right`, `solo`, or `both`. `refresh()` also retrieves `leftAway`, `rightAway`, and `soloAway` when the API responds. Away writes use the documented Eight Sleep `PUT /users/{id}/away-mode` endpoint; status uses `GET` of the same resource. Eight Sleep readback can lag behind writes. Test on one side first and verify in the official app. The additional Away status requests increase cloud API traffic on each refresh.

### Not yet supported

Changing the Pod's own bedtime schedule, controlling the Pod 5 hub light, and remapping physical mattress-cover buttons have **not** been implemented: their applicable writable API endpoints have not been verified. Hubitat Rule Machine can schedule the existing temperature/power commands independently of Eight Sleep's own bedtime settings.

### Beta test procedure

Keep your original driver source available. Replace the installed driver with the latest code, save, and test Refresh and the existing power/temperature commands first. Then run `awayOn(left)` (or the appropriate assigned side) and verify the official app indicates Away; run `awayOff(left)` to restore normal operation. Check Hubitat Logs and `lastError`. Never share credentials, tokens, or state dumps. Do not make the repository public until its complete history has been reviewed.

## v0.5.0 beta: Alexa signed-number voice control (experimental)

Install **both** `drivers/EightSleepPod.groovy` and `drivers/EightSleepVoiceThermostat.groovy` in Hubitat Drivers Code. They are included together in the HPM manifest, but remote HPM install from a private repository remains unavailable. On the existing Pod device, enable **Create Alexa voice thermostat child devices**, then save preferences; discovery creates `Bed Left`, `Bed Right`, and `Bed Both` when both sides are assigned. Expose these children through Hubitat's Amazon Echo Skill app and discover them in Alexa. Try `Alexa, set Bed Left to negative two` and verify both Hubitat and Eight Sleep app values. Child thermostat setpoints are **comfort numbers, not physical degrees**. Do not use these devices in ordinary HVAC thermostat rules. Alexa behavior varies and is not yet tested with these new child drivers. The parent Pod device continues to support normal Hubitat power/temperature commands. A child device may optimistically display a requested setpoint even if the cloud rejects the write; inspect parent `lastError` and verify the Eight Sleep app. The `Bed Both` child displays a requested value but cannot accurately show a single readback when the two sides differ.
