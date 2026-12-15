# Hubitat Eight Sleep

Unofficial native Hubitat integration for Eight Sleep Pod 5. Tested by the author on Hubitat C-8 without an active Autopilot subscription. Experimental, shared as-is.

## Compatibility

Pod 5 tested by the author; Pod 4 and Pod 6 reported working by a community user. These reports are not comprehensive compatibility testing.

## Features

- Automatic account authentication, token renewal and household discovery.
- Independent left/right, both-side and solo temperature and power control.
- Comfort levels from -10 to +10 in 0.1 increments; status reports commanded level, not measured surface temperature.
- Rule Machine commands and optional Alexa thermostat child devices.
- Encrypted cached bearer token and password-type preference.
- Optional scheduling app: up to six enabled stages with individual durations, relative or fixed-clock timing, separate named instances per sleeper, optional end-of-schedule shutdown, manual override handling, configurable polling, and virtual start/stop switches. Explicit stop switches cancel the schedule and power off the selected side.

## Manual installation

1. In Hubitat **Drivers Code**, create a new driver, paste [EightSleepPod.groovy](drivers/EightSleepPod.groovy), and save.
2. If using Alexa, also install [EightSleepVoiceThermostat.groovy](drivers/EightSleepVoiceThermostat.groovy) the same way.
3. Under **Devices**, add a virtual device and select **Eight Sleep Pod (Unofficial)** as its type. Enter your Eight Sleep account credentials in Preferences, select the default side, save, and run Discover/Refresh. Verify power and temperature commands in the official app.
4. For Alexa, enable **Create Alexa voice thermostat child devices**, save, and expose the generated children through Hubitat's Amazon Echo Skill app. Discover devices in Alexa. Try “Alexa, set Bed Left to negative two.” These thermostat setpoints are comfort numbers, not physical degrees; do not use them for HVAC. Alexa behavior may vary.
5. For scheduling, install [EightSleepSchedule.groovy](apps/EightSleepSchedule.groovy) under **Apps Code**. Create a virtual start switch and optionally a separate stop switch. Under **Apps → Add User App**, select **Eight Sleep Schedule**, choose the parent device and side, name the instance, configure stages and switches, and click Done. Expose the switches to Alexa if desired. Install a separate instance for the other sleeper if needed.

### Example seven-hour profile

| Level | Duration |
|---|---|
| -2 | 1 hour |
| -3 | 2 hours |
| -2 | 1 hour |
| -1 | 1 hour |
| 0 | 1 hour |
| +1 | 1 hour |

Relative timing starts when the start switch is triggered. Fixed timing uses the configured clock anchor. Manual adjustments can hold until the next stage or cancel the schedule; manual power-off cancels it. External changes are detected through polling and may be delayed or missed near scheduled transitions. Verify the behavior on your own setup.

## Hubitat Package Manager

HPM can load the public package manifest and display the optional scheduler. Full installation and update behavior remain unverified.

1. Open Hubitat Package Manager → Install → From a URL.
2. Enter `https://raw.githubusercontent.com/mateomanzari/hubitat-eight-sleep/main/packageManifest.json`.
3. Select Eight Sleep Schedule if desired and follow the prompts. Then configure the parent device and optional components as described above.

If you already installed manually, avoid duplicate code installations. Match Up has not yet been validated. Manual installation remains the tested approach.

## Limitations and security

- Unofficial cloud API; internet and Eight Sleep service availability are required. Continued access is not guaranteed. Eight Sleep may change authentication, API access or behavior at any time, including alongside app or firmware updates. Such changes could break the driver and scheduler and require substantial rework or rebuilding; a fix may not be possible.
- Subscription-free operation has worked on the author's setup, not guaranteed for every account or future API version.
- Pod compatibility beyond the reports above, long-running token renewal, outage recovery and fixed-clock scheduling have not been comprehensively validated.
- No biometric-driven Autopilot, native Pod schedule editing, hub light control or physical button remapping.
- Enter credentials only in Hubitat preferences. Never share passwords, tokens, state dumps, or hub backups. Token encryption is not protection against a compromised hub or privileged administrator.
- Check parent lastError and official app readback if commands fail. Child thermostat values can be optimistic; the both-side child cannot represent differing side levels accurately.
- The scheduler does not guarantee retries of missed stages after cloud outages.

## Experimental native temperature telemetry

A separate [ambient-temperature-test branch](https://github.com/mateomanzari/hubitat-eight-sleep/tree/ambient-temperature-test) adds a read-only Refresh Room Temperature command and optional 15-minute polling. It reads Eight Sleep's own sleep-session trends (tempRoomC and tempBedC), using the existing account authentication. The temperature attribute uses the hub's temperature scale. Measurement timestamp, age and status distinguish stale or unavailable telemetry; only readings within 30 minutes are published as temperature events. Previously published values may remain visible when stale; check status and timestamp. Availability before sleep and without Autopilot is unverified. No scheduler compensation is implemented. This branch is not distributed through HPM; it is experimental and not yet runtime tested. The API field reference is the MIT-licensed [Home Assistant integration](https://github.com/lukas-clarke/eight_sleep).

## Support

Personal project shared as-is, without a commitment to individual support, feature requests or ongoing maintenance. Community contributions are welcome. Not affiliated with Eight Sleep or Hubitat.

## Buy me a coffee

If this integration has been useful to you and you'd like to buy me a coffee, you can do so via [Venmo (@MauiMateo)](https://venmo.com/u/MauiMateo). Completely optional and always appreciated.

## Attribution

The MIT-licensed [eightctl](https://github.com/steipete/eightctl) project by Peter Steinberger and contributors served as the principal technical reference for the unofficial API. This independent Groovy integration is not a fork or runtime dependency.

## License

MIT. See [LICENSE](LICENSE).
