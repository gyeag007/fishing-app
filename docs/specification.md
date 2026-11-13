# FishingApp product specification

Approved planning scope: October 23, 2026.

## 1. Goal and evidence boundary

Build an independent Android app that helps anglers monitor river conditions in Colorado and Wyoming. Recreate useful RiverApp functionality with original branding, design, implementation, and appropriately licensed data.

This document records decisions confirmed in the planning interview. Screen layouts and navigation below are **proposed FishingApp designs**, not claims about RiverApp's exact interface. Research so far used public descriptions, not hands-on account access, APK inspection, or private endpoints. See [research](research.md) for sources and qualifications.

Do not request passwords or tokens. Optional future evidence may include user-supplied screenshots or recordings with personal information redacted. Do not bypass access controls or copy proprietary assets.

## 2. Scope

### First release

- Android only; anglers are the primary audience.
- Colorado and Wyoming river-monitoring stations, initially using official USGS data where available.
- Map and station search; station details and charts; local favorites; threshold alerts; settings and source credits.
- Flow, water level, and water temperature where measured. Missing measurements must be explicit.
- Chart ranges: 24 hours, 7 days, 30 days, 1 year, 2 years, and Max.
- No registration or cross-device syncing. Optional foreground location for nearby stations.
- Cached saved stations and last-loaded readings available offline.
- Background push alerts using minimal device-linked backend data.
- Free and ad-free; no advertising trackers. Obtain approval before purchases or paid service provisioning.
- Privately installable Android test build before Google Play publication.

### Broader product / deferred backlog

Consider only after validating the first release: iOS/web, additional regions, forecasts, satellite imagery, widgets, community reports, whitewater route information, catch logs, species guides, fishing regulations, bite predictions, downloadable offline maps, accounts/syncing, and subscriptions.

These are recorded possibilities, not commitments or permission to implement. Forecasts must remain distinct from observations; fishing recommendations and safety guarantees are out of scope.

## 3. Proposed screens and flows

Use original visual assets and layouts. Proposed main navigation: **Explore**, **Favorites**, **Alerts**, **Settings**. A station detail screen is reachable from Explore, Favorites, or an alert notification.

### Explore: map and search

- Show monitoring-station markers within the launch region; selecting a marker opens a station preview and then details.
- Search by station name, river name where supplied, or station ID. Show state and identifier to distinguish similar names.
- Offer a list alongside the map as an accessible fallback, including when map tiles fail.
- Ask for foreground location only when the user chooses a nearby/recenter action. Denial must not block browsing or search.
- Exclude inactive/no-current-data stations from an implied live-results view; historical availability may be shown separately and labeled.
- Show loading, empty search, unavailable map, no connectivity, and data-source error states without fabricating values.

### Station detail

- Show station name, state, source identifier, attribution/source link, and available measurement cards.
- Each card shows value, units, observation time, freshness, and available quality/provisional qualifiers. Retrieval time is not observation time.
- Mark readings older than two hours as **stale**. Missing, invalid, or unsupported data must not display as zero.
- Provide measurement selection and the six agreed chart ranges.
- Show explicit unavailable, loading, partial-history, and error states. Preserve visible gaps; do not join gaps as though observations were continuous.
- Provide favorite and alert-creation actions; alerts are only offered for supported measurements.
- Include a notice that conditions may be delayed or revised and do not establish fishing suitability or safety.

### Chart behavior

- Use higher-resolution observations for short ranges where available. Proposed default: continuous readings for 24h/7d/30d; daily summaries for 1y/2y/Max.
- Clearly identify aggregation and statistic, such as daily mean. Daily values must not be labeled instantaneous observations.
- Max means the full available record for that station and measurement, fetched progressively with bounded requests, pagination, caching, and cancellation.
- Do not promise the same period of record for every measurement. Distinguish "no observations" from a failed fetch.
- Preserve source units/qualifiers internally; display conversions consistently. Show the actual loaded interval when the record is shorter than the selected range.
- A missing daily series must be labeled, not silently substituted with a different statistic. Any aggregation from raw observations needs a documented completeness policy before implementation.

### Favorites

- Store station favorites locally without registration; allow add/remove and navigation to station details.
- Display last-loaded available readings with timestamps and stale/offline labels.
- Make clear that uninstalling or clearing app storage may lose local favorites; no cross-device recovery is promised.
- Favorite folders and custom ordering are deferred unless explicitly approved later.

### Alert list and editor

- List active/paused rules, station, measurement, direction, threshold, units, and notification-permission status.
- Create/edit/delete/pause a rule for a supported measurement. Validate numeric input and prevent ambiguous units.
- Let users choose **above** or **below** a threshold. UI comparisons must match backend comparisons.
- Explain crossing-only behavior, best-effort delivery, stale-data exclusion, and the already-beyond-threshold state when saving.
- Request Android notification permission in context. If denied, explain that notifications cannot be delivered and link to system settings where supported.
- Show whether a rule has synced to the backend; never label an unsaved/offline change active.
- Deleting a favorite must not silently delete a separately configured alert. Explain how to manage its rule.

### Settings, privacy, and credits

- US units by default: cubic feet/second, feet, Fahrenheit. Offer metric: cubic meters/second, meters, Celsius.
- Changing display units must not change the physical meaning of saved thresholds.
- Explain location/notification permissions and how to change them.
- Show data-source and map attribution, provisional-data notices, privacy information, and app version.
- Provide **Delete my device data** for backend identifier/token/rules and **Clear local data** for local storage. Explain each scope and require confirmation.
- Backend deletion requires connectivity: show pending/failure states and do not claim completion before acknowledgement.

### Core flows

1. Open app → browse/search without permissions → station detail → favorite.
2. Choose nearby → optional location permission → nearby stations, or manual browsing if denied.
3. Station detail → choose measurement/range → inspect timestamps, units, aggregation, and history gaps.
4. Station detail → create threshold rule → notification permission → backend acknowledgement → rule active.
5. Threshold crosses → notification → relevant station/measurement, retaining notification event time.
6. Offline → cached favorites/readings with timestamps → reconnect → refresh without implying stale readings are current.
7. Settings → delete backend device data → acknowledge deletion → no further rule evaluation for that installation.

## 4. Alert contract

### Confirmed behavior

- A backend checks for new readings approximately every 15 minutes, sharing source polling where practical.
- Notifications should work with the app closed, but are best-effort. Source transmission delays, polling schedules, push delivery, connectivity, and Android restrictions can delay or prevent delivery. No 15-minute delivery guarantee.
- Evaluate crossings only from valid, sufficiently fresh observations. Readings older than two hours are stale and excluded.
- A newly enabled rule establishes a baseline. If already above/below its threshold, display that condition without sending an immediate threshold notification.
- Notify once when the observed condition changes from not beyond the threshold to beyond it. Do not repeat while it remains beyond.
- Re-arm after a fresh observation returns to the other side.
- After a stale gap, use the first fresh observation as a new baseline; do not infer an unseen crossing.
- No safety-critical or flood-warning claims.

### Proposed precise semantics to validate in technical tests

- Above means strictly `value > threshold`; below means strictly `value < threshold`. Equality is not beyond and re-arms the rule.
- The first valid observation after creation, re-enabling, or changing a rule establishes a new baseline; subsequent fresh observations may trigger.
- Evaluate new observations in observation-time order, not retrieval-time order. Deduplicate repeated polls; old/out-of-order values must not generate retrospective alerts.
- Never evaluate historical chart results or daily summaries as live alerts.
- Missing/invalid data does not become zero or re-arm a rule. On recovery after a gap over two hours, reset the baseline conservatively.
- Track freshness continuously: a successful HTTP fetch does not make an old observation fresh.
- Persist enough evaluation state to prevent repeated notifications after backend restarts. Deduplicate logical notification events; do not promise exactly-once end-to-end push delivery.
- Notification content includes station, measurement, value, threshold direction, units, and observation time. Opening an old notification must not imply its reading is current.

Technical implementation must resolve clock tolerance, provider revisions, queue expiry, and outage recovery without weakening the confirmed behavior.

## 5. Data model and boundaries

These are conceptual requirements, not a committed framework, database, or hosting choice.

| Concept | Required meaning |
| --- | --- |
| Station | Source + stable station ID, name, coordinates, region, attribution |
| Measurement series | Station, parameter, source units, cadence/statistic, period of record, capabilities |
| Observation | Series, value or missing status, observation time, retrieval time, quality/approval flags |
| Favorite | Local reference to station plus cached display metadata |
| Alert rule | Installation, series, physical threshold with units, above/below, enabled state |
| Evaluation state | Last accepted observation, baseline/condition, stale-gap state, event deduplication |
| Installation | Anonymous installation credential/identifier, push token, minimal lifecycle timestamps |

- Keep station discovery distinct from measurement availability. A station may lack temperature or a usable current series.
- Use the current supported USGS API; do not build a new dependency on retiring legacy endpoints.
- History must obey source query-window and pagination limits; Max cannot mean one unbounded request.
- Source-access keys belong in an appropriate protected environment, not bundled as secrets in an Android binary.
- Backend endpoints must authorize installation-specific operations. "No registration" must not mean anyone can read or delete another installation's rules.
- Handle request throttling, retries/backoff, outages, partial results, and cache expiry explicitly.
- Respect source and map-provider attribution, terms, rate limits, and redistribution restrictions.

## 6. Privacy and lifecycle

- Favorites stay local. Backend stores only what delivery requires: installation identifier/credential, push token, rules, minimal evaluation state, and necessary operational metadata.
- No background location, advertising trackers, or routine server storage of precise device location.
- Alert station choices can reveal interests or approximate activity; describe this honestly rather than claiming all data is anonymous.
- Protect transport and stored credentials; do not log push tokens or installation secrets.
- Support push-token rotation and remove invalid delivery tokens.
- Provide backend deletion controls and documented automatic inactive-device cleanup. Exact inactivity/backup/log-retention periods remain a release-blocking privacy decision.
- State Android backup behavior and uninstall limitations before release; uninstall alone must not be claimed as immediate backend deletion.
- Choose diagnostics deliberately and disclose any collection; no analytics service is implicitly authorized.

## 7. Acceptance criteria

### Discovery and readings

- Users can browse/search Colorado and Wyoming stations without registration or location permission.
- Each tested measurement displays correct units, observation timestamp, and source; absent temperature is not shown as zero.
- Readings become visibly stale after two hours even without a new network response.
- Source errors and partial responses leave clear states, not invented current readings.

### History and offline use

- All six ranges handle sufficient, short, missing, and partially failed records correctly.
- Long-range charts label daily aggregation; Max progressively loads the actual available record without unbounded requests.
- Gaps remain visible and unit changes preserve physical values.
- Cached saved stations/readings remain accessible offline and show their actual age; offline map downloads are not offered.

### Alerts

- Test above/below, equality, initial already-beyond, re-arming, repeated polling, duplicate readings, rule edits, and paused rules.
- Test stale cutoff, recovery baseline, out-of-order observations, invalid values, provider outages, backend restarts, and delayed notifications.
- A new baseline after a stale gap produces no inferred-crossing notification.
- Test notifications on physical Android devices with app closed, permission denied, connectivity lost, and battery restrictions; document limitations.
- A device cannot modify another installation's rules. Deleted rules/installations stop future evaluation.

### Privacy and usability

- Denying location or notifications does not crash or block unrelated browsing features.
- Backend deletion only reports success after acknowledgement; local clearing clearly states its separate scope.
- Essential measurement/status information has text alternatives to color; controls and charts have accessible labels and readable units.
- Attribution, privacy disclosures, stale/provisional warnings, and no-safety-guarantee language are available before public release.

## 8. Delivery stages

1. **Specification and research — current deliverable:** this document and primary-source notes. No app code or provisioning.
2. **Technical validation — requires authorization:** verify live regional series coverage, history and quotas, map licensing, alert delivery, privacy retention, and costs; select stack/providers.
3. **Private Android build — requires authorization:** implement approved scope and test on real devices with documented limitations.
4. **Google Play readiness — requires authorization:** user testing, privacy policy/Data Safety form, permission disclosures, release assets, provider compliance, signing and publication decisions.

## 9. Release-blocking checks and unresolved technical choices

- Verify actual Colorado/Wyoming current-series coverage and representative history lengths; do not promise a station count or temperature everywhere.
- Verify API request-window limits, actual key quotas, revision handling, daily-statistic availability, and permissible caching.
- Choose map provider, Android minimum version, application stack, backend hosting/database, push transport, and distribution/signing approach after feasibility work. None is silently committed here.
- Define aggregation completeness rules, maximum chart response budgets, and measured performance targets.
- Validate alert timing and freshness against real source cadence; document device and provider failure modes.
- Select explicit retention, inactivity cleanup, backup deletion, and minimal logging policies.
- Produce monthly infrastructure estimates before any paid-service approval, covering active users, unique monitored stations, polling, history traffic, map tiles, database, and egress. Include low/expected/high usage and quota-exhaustion behavior; no guaranteed zero-cost assumption.
- Check FishingApp name/package availability and branding before publication; the working name is not a trademark clearance.
- If supplied later, use redacted RiverApp recordings to refine the comparison; unobserved screen details remain proposed designs.
