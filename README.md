# River Gauges

An independent, original-design Android river-monitoring app for anglers in Colorado and Wyoming.

## Using the dashboard

- **Explore** searches the selected state's stations by river, station name, county or identifier. Choose a measurement to narrow the list. Nearby sorts results on the device after a location request. Colorado results include both USGS and Colorado DWR gauges. Tap the DWR chip to filter by provider. Search for GRABDWCO or South Platte Cheesman to find specific locations. The DWR chip shows the total number of Colorado DWR stations loaded before filters.
- **Map** uses USGS The National Map for roads, rivers, reservoirs, labels and terrain. Blue markers show USGS sites and orange markers show DWR sites. Tap a marker to select a gauge, pinch to zoom or tap Fit to show all results. Search for one gauge to zoom directly to it. Tap Overview for an offline map of loaded stations. The offline overview uses approximate state borders and town locations. Neither view establishes legal access or navigability.
- **Favorites** stores starred stations locally. Check reading ages, especially when offline. Removing a favorite leaves its alert rules intact.
- Tap a station and choose flow, level or water temperature. Select a range from 24 hours to Max. Tap or drag across the chart or use its arrows to inspect samples. The low and high cover loaded samples only. Daily means, gaps and unavailable readings are kept distinct.
- **Alerts** lets you define above or below thresholds. The standard debug build saves local drafts only. Push delivery needs a configured backend, polling and Firebase.
- **Settings** controls display units, permissions and data removal.

## Documents

- [Product specification](docs/specification.md): agreed scope, proposed screen flows, alert behavior, privacy, and acceptance criteria.
- [Supporting research](docs/research.md): public primary sources, data feasibility, licensing constraints, and technical unknowns.
- [Technical validation](docs/technical-validation.md): dated USGS coverage/API checks and unresolved provider, privacy, and cost decisions.

## Implementation status

An initial private-build implementation is in progress. It includes a native Android client, a shared domain module, and an optional Ktor/PostgreSQL backend. No cloud services have been provisioned, no API keys or service-account credentials have been created, and no paid services have been enabled.

The Android build uses the official USGS Water Data OGC API v1 and Colorado DWR telemetry API. No API keys are bundled. USGS discovery covers stream-coded stations in Colorado and Wyoming. Colorado also includes active DWR stream gages, even during gaps in reporting, including Grape Creek below DeWeese Reservoir (GRABDWCO). DWR gauges can have different reporting intervals and some readings may be stale. Check the source and observation timestamp on each station. DWR historical charts use raw observations or DWR daily summaries. Alerts for DWR gauges are currently unavailable because the optional alert backend supports USGS only.

Each provider is fetched independently. If one is unavailable, previously cached stations from that provider may remain visible with their original timestamps. Offline cached values are timestamped and remain visibly stale after two hours. Historical daily charts preserve missing values.

The private build currently uses API 26 as a provisional minimum and targets API 37. Confirm the supported Android-version range before release.

Cached current observations retain one latest record per series; historical pages remain cached until the user clears local data. No automatic cache TTL or backend retention/cleanup period is set yet. These retention and backup choices still need owner approval before release.

The station overview uses provider coordinates and runs without a tile service in Overview mode. Explore provides the equivalent accessible list. Backend alert rules remain pending until that backend acknowledges them. FCM, server-side polling, and remote deletion are opt-in/configuration-dependent; backend polling is disabled by default. Alert-event retry queue expiry/attempt limits are not set, so do not enable production polling until an owner-approved queue policy exists. Retention, USGS quota, tile hosting, privacy periods, and spend approval remain release blockers from the specification.

## Build and test

Requirements: Android Studio with Android SDK API 37 and Build Tools 36, plus the checked-in Gradle wrapper. From PowerShell:

```powershell
Set-Location "C:\Users\goatc\repos\fishing-app"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :androidApp:testDebugUnitTest :domain:test :backend:test
.\gradlew.bat :androidApp:assembleDebug
```

Version 0.2.0 installs as River Gauges (com.fishingapp.android.rivergauges) alongside the earlier FishingApp test build. Each app keeps separate local favorites and history. Keep the old app until you have copied any saved stations. GitHub-hosted builds use disposable debug certificates. To issue future in-place updates, use the same private signing key for each build. Keep that key outside the repository.

The debug APK is written to `androidApp/build/outputs/apk/debug/androidApp-debug.apk`. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT` if Gradle does not find the SDK.

## Optional local backend

The backend is not needed to browse river stations. It requires local PostgreSQL and environment configuration. Copy `.env.example` to `.env`, replace the local database password, and start Docker Desktop before using Compose:

```powershell
docker compose up -d database
```

Then set the backend process environment and run:

```powershell
$env:DATABASE_URL = "jdbc:postgresql://localhost:5432/fishingapp"
$env:DATABASE_USER = "fishingapp"
$env:DATABASE_PASSWORD = "<the same local-only password>"
.\gradlew.bat :backend:run
```

For emulator-to-host testing, set `BACKEND_HOST=0.0.0.0` for the local server and build the Android app with `-Pfishingapp.backendUrl=http://10.0.2.2:8080/`. The release build rejects non-HTTPS backend URLs. The Ktor process does not terminate TLS; any nonlocal deployment must use an approved TLS-terminating proxy or host and must not expose raw HTTP publicly.

Backend alert polling is disabled unless `FISHINGAPP_ALERT_POLLING_ENABLED=true`. Before enabling it, validate the requested USGS workload and quota; an optional `USGS_API_KEY` is read only from the server environment. Push-token storage requires a separately generated 32-byte AES key in `FISHINGAPP_PUSH_TOKEN_KEY`. FCM also requires Firebase app properties in the Android build and a service-account JSON file outside the repository, referenced by `GOOGLE_APPLICATION_CREDENTIALS`. Do not commit either secret. No FCM project or credentials are configured in this repository.

For optional FCM setup, provide `fishingapp.firebaseAppId`, `fishingapp.firebaseApiKey`, `fishingapp.firebaseProjectId`, and `fishingapp.firebaseSenderId` as Gradle properties (prefer `%USERPROFILE%\.gradle\gradle.properties`). Restrict the Firebase API key to the Android app. Store the server service-account file outside the repository. Generate `FISHINGAPP_PUSH_TOKEN_KEY` using a secure random source, for example `python -c "import base64,secrets; print(base64.b64encode(secrets.token_bytes(32)).decode())"`; keep the output in a secret store or ignored `.env`, never in Git. Push delivery has not been tested on a physical device.

MapLibre loads USGS topographic tiles from https://basemap.nationalmap.gov/arcgis/rest/services/USGSTopo/MapServer by default. The service receives requests for the viewed map area. A custom style URL can be supplied as `-Pfishingapp.mapStyleUrl=...`. The style URL is compiled into the APK, so do not put private credentials in it. Review provider terms, attribution, caching, and cost before setting it.

FishingApp is not affiliated with RiverApp or its developer. Public RiverApp features inform the comparison; its source code, private APIs, artwork, and branding are not being copied.
