# Hubitat Eight Sleep

Native Hubitat integration for Eight Sleep Pod devices, initially targeting Pod 5 and Hubitat C-8.

**Status:** Research / pre-release. No native driver has been validated on Hubitat yet.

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
