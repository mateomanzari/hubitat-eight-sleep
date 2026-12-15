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

HPM can load the public package manifest and display the optional scheduler. Updates have been exercised by the author; full installation and compatibility across hubs remain unverified.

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

Version 0.6.1-beta.6 retains the read-only **Refresh Room Temperature** command and optional 15-minute sleep-session temperature polling (disabled by default). It queries the native trends endpoint for `tempRoomC` and `tempBedC`, not converted heating levels.

- Room and bed readings are processed independently. Left and right bed readings are published separately when discovery identifies their physical sides. The legacy `bedTemperature` attribute represents the newest available bed sample across queried users, not an average.
- Each measurement has its own timestamp, age and status attributes. Only samples within 30 minutes are published as temperature events, in the hub's temperature scale. Previously published values and their metadata may remain visible when unavailable or stale; always check status and timestamp before using a value.
- `roomTemperatureDiagnostic` reports account-to-sleeper assignment, empty history, malformed responses, recognizable HTTP errors and sample counts without exposing identifiers or credentials.
- No scheduler compensation is implemented. The experimental measurement path has not been validated with live nonempty samples on Hubitat.

### Investigation results (December 2026)

On the author's unsubscribed Pod 5, direct authenticated tests using the confirmed owner account returned HTTP 200 but empty sleep intervals and seven- and thirty-day trends for both sleepers. Earlier HTTP 403 responses were resolved by using the correct owner credentials. The Pod was online and `isTemperatureAvailable` was true.

Unfiltered device information and the full current-temperature endpoint returned thermal control levels and operating-state information, but no identifiable physical room or mattress measurements. `currentDeviceLevel`, heating levels and Kelvin structures must not be treated as measured temperatures; the availability flag is not a measurement.

A subscription-related restriction is a plausible explanation for the empty sleep history, but has not been proven. Continuous measurements outside sleep sessions and alternative native telemetry sources remain unverified. Subscription-free comfort control is distinct from access to measured temperature data. Leave polling disabled unless testing an account that returns measurement data.

References: [Home Assistant integration](https://github.com/lukas-clarke/eight_sleep), [measured versus converted bed temperature discussion (Pod 6)](https://github.com/lukas-clarke/eight_sleep/issues/163), and [SleepController cloud adapter](https://github.com/dgkenn/SleepController/blob/8d94cca12f231f39053403240bb99d7101d81cda/sleepctl/adapters/eightsleep_cloud.py).

## Experimental bed occupancy (0.6.2-beta.3)

A stock unsubscribed Pod 5 returned authenticated NDJSON piezo data at approximately one message per second, including with thermal control off. Short controlled tests showed 4.9% active seconds when empty and 100% when occupied on either side. This is not overnight validation, and the observed stream does not identify individual sides.

Beta.1 successfully received a valid piezo NDJSON frame on the author's C-8. The manual transport test remains available. Enable **Experimental: allow manual 60-second bed sensor stream test** in parent preferences, save, and run **testPresenceStream**. Check `presenceProbeResult` and `presenceStreamStatus`. The test stops automatically after 60 seconds or via **stopPresenceStream**. No raw samples are stored or logged, no occupancy events are generated, and no schedule or control actions are triggered. Disabled by default. A valid frame was verified; sustained streaming and beta.2 runtime behavior remain unverified.

Beta.7 retains two independently optional whole-bed detectors, both disabled by default. Save preferences to activate continuous monitoring whenever either detector is enabled. Parent monitoring hours have been removed; all automation time windows are configured in the Eight Sleep Schedule app. Disable both detectors and save to stop continuous monitoring. Previously saved parent time settings are ignored. The native stream supplies approximately one message per second; its frequency is not configurable. Continuous Hubitat resource consumption remains unverified.

| Preference | Default |
|---|---|
| Quick entry / exit | 2 / 2 consecutive active / quiet seconds |
| Confirmed entry | 30 active seconds in a rolling 60-second window (window expands for thresholds above 60) |
| Confirmed vacancy | 60 consecutive quiet seconds |
| Extended vacancy | 5 minutes of consecutive quiet seconds |

The parent exposes `quickBedOccupancy`, `bedOccupancy`, and `extendedBedOccupancy` as occupied, vacant or unknown. Extended vacancy requires confirmed monitoring. Quick detection is experimental and may falsely trigger on ordinary movement or stationary occupants. Cloud transmission alone took approximately 3–4 seconds in local tests. Do not assume a five-second response is guaranteed.

Only fresh timestamped frames contribute to detection; gaps reset evidence. A watchdog checks for stale data every ten seconds (30-second stale threshold). Connection failures reset occupancy to unknown, never vacant. Monitoring attempts to reconnect on the next minute tick while enabled; full authentication recovery, rate-limit handling and backoff are deferred. To stop monitoring persistently, disable both occupancy preferences and save; the stop command alone is temporary. No raw samples are stored or logged; derived activity is held in volatile driver memory. Hubitat memory behavior, sustained callback cost and overnight accuracy remain untested.

Use Rule Machine custom attribute triggers for lighting or other low-consequence experiments. Trigger on explicit occupied/vacant transitions, never unknown, and add your own time restrictions. No automatic actions or schedule changes are included. Do not use this experimental signal for safety/security or unattended critical control. Individual sleeper detection is not established; one sleeper leaving an occupied bed may not register as vacant.

### Example: nighttime pathway lighting

In Rule Machine, create a rule with the parent Eight Sleep device as a Custom Attribute trigger: `quickBedOccupancy` becomes `vacant`. Restrict the rule to your desired nighttime hours, then set your chosen dimmer to a low level (for example 5%). Create a second rule triggered by `quickBedOccupancy` becoming `occupied` to turn that light off. For additional protection, require a previously confirmed occupied state before acting on vacancy. Never trigger on unknown. Test the sensor before enabling these rules; quick vacancy can misclassify a stationary occupant. No lights are selected or controlled by the driver itself.

### Optional built-in occupancy actions (0.6.2-beta.4)

Open an existing Eight Sleep Schedule app instance and enable **Experimental bed occupancy automations**. Set both action-window times explicitly, select optional dimmer lights, set brightness (default 5%), and optionally enable light-off on return, schedule start on confirmed entry, schedule stop or side power-off on extended vacancy. All actions are opt-in. Enable quick and confirmed occupancy on the parent for exit lighting; confirmed occupancy is needed for schedule actions.

Exit lighting requires a prior confirmed occupied state and a quick occupied-to-vacant transition. Unknown disarms exit actions. Only lights observed off before the app turns them on are tracked for return shutoff; manual changes after activation are not tracked. Actions are restricted to the configured window, including return shutoff; lights may need manual shutoff after the window ends. Use only one app instance for a given set of lights. Schedule start requires a confirmed vacant-to-occupied transition and does not restart an active schedule. Whole-bed detection cannot identify individual sleepers; do not enable a partner's schedule expecting side-specific detection.

Existing schedule setup and virtual start switch remain required. No Rule Machine rules are needed for these optional actions. Runtime testing of the new app options is outstanding; test with lighting first before enabling temperature actions.

### Automatic bedtime and morning routines (0.6.2-beta.6)

In the existing Eight Sleep Schedule app, open **Automatic bedtime and morning routines (experimental)**. Enable either routine independently, set its start and end times explicitly, and select devices to turn on/off, scene or routine buttons (button 1), or virtual switches that trigger existing automations. Optional temperature schedule start/stop is separate. Use momentary or automatically resetting virtual switches for repeatable triggers; the app does not reset them. Existing schedule start/stop switches are excluded from routine outputs.

Bedtime requires a confirmed vacant-to-occupied transition within its window. Morning requires observed occupancy followed by extended occupied-to-vacant transition within its window. Each runs at most once per configured window (including windows crossing midnight). Unknown states disarm morning detection until occupancy is observed again. Events outside the window are not replayed. Enable confirmed occupancy monitoring on the parent; routine hours are configured only in this app. Use one app instance per household routine to avoid duplicate actions. Bathroom lighting remains independently configurable under the existing occupancy actions section.

All new actions are off by default. The parent detection algorithm is unchanged. Whole-bed detection cannot distinguish sleepers. Runtime validation is outstanding; test with a virtual switch before controlling real devices. Do not use for critical actions.

## Support

Personal project shared as-is, without a commitment to individual support, feature requests or ongoing maintenance. Community contributions are welcome. Not affiliated with Eight Sleep or Hubitat.

## Buy me a coffee

If this integration has been useful to you and you'd like to buy me a coffee, you can do so via [Venmo (@MauiMateo)](https://venmo.com/u/MauiMateo). Completely optional and always appreciated.

## Attribution

The MIT-licensed [eightctl](https://github.com/steipete/eightctl) project by Peter Steinberger and contributors served as the principal technical reference for the unofficial API. This independent Groovy integration is not a fork or runtime dependency.

## License

MIT. See [LICENSE](LICENSE).
