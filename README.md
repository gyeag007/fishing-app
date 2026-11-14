# FishingApp

An independent, original-design Android river-monitoring app for anglers in Colorado and Wyoming.

## Documents

- [Product specification](docs/specification.md): agreed scope, proposed screen flows, alert behavior, privacy, and acceptance criteria.
- [Supporting research](docs/research.md): public primary sources, data feasibility, licensing constraints, and technical unknowns.
- [Technical validation](docs/technical-validation.md): dated USGS coverage/API checks and unresolved provider, privacy, and cost decisions.

## Implementation status

An initial private-build implementation is in progress. It includes a native Android client, a shared domain module, and an optional Ktor/PostgreSQL backend. No cloud services have been provisioned, no API keys or service-account credentials have been created, and no paid services have been enabled.

The default Android build uses the official USGS Water Data OGC API v1. It does not bundle an API key. Station discovery is limited to stream-coded USGS stations in Colorado and Wyoming and the Explore view filters to fresh, supported readings. Offline cached values are timestamped and remain visibly stale after two hours. Historical daily charts use the source's daily mean series; missing daily means are not replaced with derived values.

The private build currently uses API 26 as a provisional minimum and targets API 37. Confirm the supported Android-version range before release.

Cached current observations retain one latest record per series; historical pages remain cached until the user clears local data. No automatic cache TTL or backend retention/cleanup period is set yet. These retention and backup choices still need owner approval before release.

The map screen intentionally falls back to the station list until a licensed tile style is approved and configured. Backend alert rules remain pending until that backend acknowledges them. FCM, server-side polling, and remote deletion are opt-in/configuration-dependent; backend polling is disabled by default. Alert-event retry queue expiry/attempt limits are not set, so do not enable production polling until an owner-approved queue policy exists. Retention, USGS quota, tile hosting, privacy periods, and spend approval remain release blockers from the specification.

## Build and test

Requirements: Android Studio with Android SDK API 37 and Build Tools 36, plus the checked-in Gradle wrapper. From PowerShell:

```powershell
Set-Location "C:\Users\goatc\repos\fishing-app"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :domain:test :backend:test
.\gradlew.bat :androidApp:assembleDebug
```

The debug APK is written to `androidApp/build/outputs/apk/debug/androidApp-debug.apk`. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT` if Gradle does not find the SDK.

## Optional local backend

The backend is not needed to browse USGS stations. It requires local PostgreSQL and environment configuration. Copy `.env.example` to `.env`, replace the local database password, and start Docker Desktop before using Compose:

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

Map rendering requires a licensed style URL supplied as `-Pfishingapp.mapStyleUrl=...`; no tile provider is selected by default. The style URL is compiled into the APK, so do not put private credentials in it. Review provider terms, attribution, caching, and cost before setting it.

FishingApp is not affiliated with RiverApp or its developer. Public RiverApp features inform the comparison; its source code, private APIs, artwork, and branding are not being copied.
