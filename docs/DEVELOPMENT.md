# Development notes

## Test checklist

- [ ] Hubitat driver source saves/compiles on C-8
- [ ] Eight Sleep account login succeeds from Hubitat
- [ ] Token renewal works after expiration
- [ ] Household device discovery works
- [ ] Left/right or solo mapping is correct
- [ ] Read status accurately reflects current state
- [ ] Turn on and off work per side
- [ ] Temperature command changes actual Pod temperature
- [ ] Command both sides without changing unintended assignments
- [ ] Commands are available in Rule Machine
- [ ] Error handling for 401, 403, 429 and network timeouts
- [ ] Logs never expose credentials or bearer tokens
- [ ] No Mac, Alexa, Home Assistant, or other bridge is required

## Open questions

1. Can Hubitat's HTTP client reproduce the OAuth request format and token lifecycle?
2. Are there per-account subscription or entitlement restrictions for the relevant API methods?
3. How should the driver expose separate sides: a parent with children, independent devices, or side-specific custom commands?
4. Does the API's -100..100 level scale map cleanly to the desired control UX?
5. When the API returns state 'off', what is the correct restart behavior?

## Guiding approach

Build the smallest testable driver first. Mark unverified capabilities clearly rather than presenting untested code as operational.
