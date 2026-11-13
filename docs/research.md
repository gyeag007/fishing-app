# FishingApp research

Sources checked: **October 23, 2026**. Scope: research and specification only for an independent Colorado/Wyoming fishing app; no implementation, purchases, accounts, or credentials. Evidence below is first-party documentation and public API metadata, not hands-on testing of RiverApp.

## RiverApp: verified reference, not a template to copy

- The [Google Play listing](https://play.google.com/store/apps/details?id=de.android.riverapp) identifies **RiverApp – River levels**, package `de.android.riverapp`, developer **Florian Bessière**. The [official website](https://www.riverapp.net/en) links to that listing.
- The listing advertises free current flow and level readings, temperature **where available**, gauge/whitewater maps, station threshold alerts, and favorites. Whitewater features include section conditions, access points, hazards, difficulty, and community editing. Premium advertises multiyear history, forecasts at **selected** stations, satellite layers, home-screen widgets, and monthly streamflow statistics. These are **publisher claims**, not independently validated behavior or guaranteed feature parity.
- Actual installed-app UI, navigation, refresh behavior, alert latency, subscription prices, and current paywall boundaries were **not observed**. Public marketing imagery is not evidence of complete workflows. Website and store aggregation claims differ; do not reuse their worldwide counts as FishingApp coverage estimates.
- [Terms](https://www.riverapp.net/en/terms_and_conditions) disclaim accuracy, completeness, and uninterrupted availability. The [disclaimer](https://www.riverapp.net/en/disclaimer) warns that information can be outdated and is not a safety guarantee. Neither establishes FishingApp's legal protection.
- **Project boundary:** create original branding, layouts, text, assets, and code; obtain readings directly from authorized public sources. Do not copy RiverApp assets/code, scrape its curated dataset, or access its private API. Its terms' user-content licensing language is not a blanket license for the app or every displayed dataset. FishingApp is not affiliated with RiverApp or USGS.

## USGS: recommended initial observation source

Use `https://api.waterdata.usgs.gov/ogcapi/v1/`. USGS [announced v1](https://waterdata.usgs.gov/blog/api-v1-release/) in September 2026; the current [getting-started guide](https://api.waterdata.usgs.gov/docs/ogcapi/) points to v1. Legacy WaterServices is [scheduled for retirement in the first quarter of 2027](https://waterdata.usgs.gov/blog/api-waterservices-decom/); do not build a new dependency on it. These are published schedules, not immutable promises.

The [live v1 OpenAPI document](https://api.waterdata.usgs.gov/ogcapi/v1/openapi?f=json) confirms these collections:

| Collection under `/collections/` | Intended use |
| --- | --- |
| `monitoring-locations` | Gauge identity, geography, and location metadata |
| `latest-continuous` | Most recent observation **per time series**, not necessarily a fresh reading |
| `continuous` | Timestamped sensor history for charts |
| `daily` | Daily summaries; preserve statistic identity rather than mixing mean/minimum/maximum |
| `time-series-metadata` | Available series and their periods of record |

V1 changes time-series metadata `begin`/`end` to timezone-aware UTC and removes redundant `begin_utc`/`end_utc` and location fields; consult location or combined metadata instead of assuming v0 fields remain. [Release notes](https://waterdata.usgs.gov/blog/api-v1-release/)

Verified parameter definitions:

| Code | Measurement | Source unit |
| --- | --- | --- |
| [`00060`](https://api.waterdata.usgs.gov/ogcapi/v1/collections/parameter-codes/items/00060?f=json) | Discharge | Cubic feet per second (`ft3/s`, cfs) |
| [`00065`](https://api.waterdata.usgs.gov/ogcapi/v1/collections/parameter-codes/items/00065?f=json) | Gage height | Feet |
| [`00010`](https://api.waterdata.usgs.gov/ogcapi/v1/collections/parameter-codes/items/00010?f=json) | Water temperature | Degrees Celsius |

Read each observation's actual units and series metadata; display conversion must not relabel raw Celsius as Fahrenheit. **Documentation pitfall:** the getting-started/efficiency prose calls `00065` discharge in an example, but the parameter definition identifies it as gage height. Prefer the authoritative parameter records.

### Query and operational constraints

- Use explicit geographic, parameter, series, and time filters. Follow pagination `rel=next`; a first page is not the complete inventory. [Query guide](https://api.waterdata.usgs.gov/docs/ogcapi/)
- Reduce requested fields and overlapping downloads, cache shared results, and split long history into bounded windows. The [efficiency guide](https://api.waterdata.usgs.gov/docs/ogcapi/efficiency/) recommends page-sized requests and gives annual history chunks as an example.
- **Prior claim not verified:** a universal maximum of three years per request was not found in the checked v1 OpenAPI, getting-started, or efficiency documentation. Do not state it as fact. Confirm endpoint-specific behavior before implementation; annual chunks are a planning choice, not a verified hard limit.
- [API-key documentation](https://api.waterdata.usgs.gov/docs/ogcapi/keys/) supports `X-Api-Key` or `api_key`, describes higher limits with a key, and specifies `429` rate-limit responses. Read `X-RateLimit-Limit` and `X-RateLimit-Remaining`; illustrative header values are **not a guaranteed quota**. Plan backoff and request consolidation; request provider guidance if projected traffic exceeds available limits. No key was requested or created.

### Coverage, freshness, and interpretation

- The [continuous collection](https://api.waterdata.usgs.gov/ogcapi/v1/collections/continuous?f=json) says measurements are often collected every 15 minutes, but transmission can be delayed and some stations cannot transmit automatically. This is not a universal refresh interval or latency SLA.
- The [latest collection](https://api.waterdata.usgs.gov/ogcapi/v1/collections/latest-continuous?f=json) returns the latest reading per series. Therefore show **observation time, age, source, units, and quality status** independently of fetch time. Cached or stale values must remain visibly distinguishable from fresh observations.
- USGS [provisional-data guidance](https://waterdata.usgs.gov/provisional-data-statement/) warns that instrument problems and physical changes can cause inaccuracies and substantial revisions. Preserve approval/qualifier information; do not treat provisional values, ice-related gaps, missing readings, or outages as zero or safe conditions.
- **Unknown:** usable CO/WY gauge totals, temperature availability, historical completeness, and per-station freshness. Before promising coverage, enumerate and paginate state-filtered location/series metadata, join the three target parameters, inspect latest timestamps and representative history, and produce a dated availability matrix. Deduplicate by station and series, not river name. A station measures conditions at its location, not every reach of that river.
- Fishing suitability, access rights, closures, and safety are not established by a flow reading. Do not market threshold alerts as emergency warnings or infer universal safe/fishable thresholds.

## Maps, licensing, and notifications

- **USGS:** USGS-authored/produced information is U.S. public domain, with exceptions for marked third-party content. Provide source credit; the USGS identifier is trademarked and public-domain data does not imply endorsement. [Copyrights and credits](https://www.usgs.gov/information-policies-and-instructions/copyrights-and-credits)
- **OpenStreetMap:** data is licensed under ODbL with attribution and applicable share-alike obligations. Data rights are separate from hosted map/tile service access; OSM explicitly directs third-party users to service usage policies rather than promising free map hosting. Choose a hosting provider only after checking attribution, caching/offline permissions, mobile use, billing units, and terms. [OSM copyright and licensing](https://www.openstreetmap.org/copyright). The linked OSM tile-policy page failed to load during this check; specific tile-policy restrictions remain to be verified.
- **Android local checks:** periodic WorkManager execution is inexact and can be delayed by constraints, battery optimization, and Doze. It is suitable for best-effort refresh, not an exact threshold-alert timer. [Android `PeriodicWorkRequest` reference](https://developer.android.com/reference/androidx/work/PeriodicWorkRequest)
- **Server push:** FCM expects an app server/trusted environment to send requests; that environment must protect authorization credentials and registration tokens and support retries/backoff. This enables shared server-side polling and threshold evaluation, but does not guarantee timely observation or notification delivery. [FCM server documentation](https://firebase.google.com/docs/cloud-messaging/server)
- **Deferred:** NOAA forecasts, satellite imagery, widgets, monthly statistics, and community/whitewater datasets are not verified initial integrations. Forecasts require a separate NOAA product/API review and observed-to-forecast station mapping; do not imply every USGS station has a forecast.

## Costs: obtain an estimate before paid approval

No monthly dollar quote, guaranteed free tier, fixed quota, or station count is established here. FCM is currently listed as no-cost, but its polling backend, storage, logs, and networking are separate cost drivers. [Firebase pricing](https://firebase.google.com/pricing)

**Estimation worksheet, not an implementation authorization:**

1. Model three illustrative usage levels: **100 / 1,000 / 10,000 monthly active users**. For each, explicitly record active days, sessions per active day, map opens and billable map units per session, chart requests, alert subscriptions, unique watched series, polling interval, cache-hit rate, payload sizes, retention, region, and retry allowance. These levels are scenarios, not adoption forecasts.
2. Calculate monthly map units as users × active days × sessions × map opens × billable units/open. Calculate backend client requests similarly; upstream history traffic depends on cache misses. Shared polling requests are approximately polling batches × polls/day × days/month, **not users × favorite gauges** when readings are shared. Include pagination and retries.
3. Translate the worksheet into compute execution time/memory, scheduled jobs, database reads/writes and storage, network egress, logs/backups, and any map-provider minimum or overage fees. Include fixed operational/distribution costs separately from usage charges.
4. Compare dated official map-provider price sheets and the selected backend's official pricing calculator; [Google Cloud's calculator](https://cloud.google.com/products/calculator) is one option, not a provider selection. Save region/currency, assumptions, billable-unit definitions, low/base/high totals, and scenarios both with and without temporary credits/free allowances. Use a provider quote if public terms cannot resolve the usage pattern; do not fabricate one.
5. Present the resulting monthly estimate and a proposed spending ceiling to the owner **before** any paid plan, deployment, billing account, or credentials. Recheck prices/quotas at that gate. Any later measurement/prototype requires separate implementation approval; current research does not authorize it.

## Decisions still needing evidence

Confirm the CO/WY coverage matrix; representative v1 response schemas and query behavior; handling of multiple series at a station; freshness/alert expectations; a legally and operationally suitable tile provider; and the usage-based estimate above. Keep these unknowns explicit rather than importing RiverApp marketing claims into FishingApp requirements.
