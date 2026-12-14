# Rohtas Field Fire Pilot

Android-first Expo app and responsive React/Vite website for wheat-field fire reports in Kargahar, Rohtas, Bihar. Both clients use one Spring Boot API and MySQL database. The attached concept HTML informed the simple location-first report form and the clear emergency disclaimer.

The GitHub Pages site is a **resume preview only**. It shows the website interface with reporting, tracking and officer login disabled; GitHub Pages cannot run this project's Spring Boot API or MySQL database. The full working stack still needs a separate host.

## Pilot improvement phases

Work is being delivered one phase at a time. **Phase 1 (report reliability) is implemented in this codebase**: public village lookup, database-backed idempotent report creation, and local retry for an unconfirmed submission. Phase 2 (farmer alerts) is implemented in this working tree. Phase 3 (farmer-focused interface changes), Phase 4 (voice input), and Phase 5 (electrical hazard reports) have not been started. The public GitHub Pages resume preview does not run these APIs; redeploy the full stack separately to exercise Phase 1 end to end.

### Phase 1 retry and receipt behavior

- `GET /api/villages` is public and returns active village names; officer/admin endpoints remain protected.
- `POST /api/reports` requires an `Idempotency-Key` header (16–128 URL-safe characters). The website and app save a key with the draft and reuse it on retries. The database enforces key uniqueness and stores only a SHA-256 hash of the key, plus a request fingerprint. Repeating the same key and same report returns the original private receipt; reusing a key with edited details returns `409` and creates no second report. A new edited submission gets a new key.
- If the network is unavailable or the request times out, neither client shows success. The resident gets a retry action and the always-visible `Call 112` button. Web retries stay in the current browser tab (`sessionStorage`); mobile retries are stored with Expo SecureStore. Both local queues expire after 24 hours and can be cleared by the resident. Keep the phone secure; anyone with access to the device/browser session may be able to read a retained draft on the web.
- A retry sends the same report payload again; photo upload remains a separate best-effort request after the report receipt is confirmed.

The automated Phase 1 coverage uses H2 and browser/mobile queue unit tests. It does not yet establish behavior against real MySQL, on an Android phone, or under actual weak-network conditions. Those are required manual checks before treating the pilot as operational.

### Phase 2 farmer alerts and verification

- Residents can opt in to a village using the Android app, and can opt out. The app stores the device token in Android SecureStore; the API stores it with the chosen village. A subscription deletion removes the device registration and its delivery references. The app asks for notification permission only after the farmer taps **Turn on village alerts**, and explains that the push token and village go to the pilot server.
- Demo mode rejects subscriptions unless **This is a DEMO test device only** is selected. That checkbox is a self-selected demo enrollment, not identity verification; therefore keep the app and dashboard private to the test group during the pilot. Production mode must be activated only after organizational approval and a tested enrollment process.
- An administrator must designate an active, named alert coordinator after training. Only that coordinator can change verification or send/correct/cancel alerts. Verification (`UNVERIFIED`, `CONFIRMED`, `NOT_CONFIRMED`) is distinct from report response status and stores officer name, account, and timestamp. The dashboard shows verification history.
- A coordinator selects the report village and nearby villages and can send an **Unverified report** warning. Only active opted-in devices in those selected villages are targeted; demo mode further filters to test devices. Push text contains the broad village name and safety instructions, never the report reference, reporter details, exact pin, phone, description, or photo. Corrections and cancellation use the alert's original village targets and current active subscriptions.
- Push response status distinguishes Expo accepting a push request from actual delivery. Expo acceptance does not prove a phone displayed the alert. The server does not query delivery receipts yet, and no alert can guarantee reach. Keep call 112 in an emergency.
- A resident tracking a report can submit **I see smoke from a safe place** using the private report token. A farmer who opens a village push alert can submit the same sighting using that opted-in device token; the backend checks the device is active in one of that alert’s target villages. Sightings are rate limited and deduplicated per report/device; they never change verification automatically. The officer dashboard shows the count.
- The unacknowledged timeout is visible to the reporter as a call-112 reminder. If an active backup coordinator is configured, the report appears with a backup dashboard warning and sound when their dashboard refreshes. No SMS or external paging integration is configured.
- Push requires a real EAS project ID and Android FCM credentials configured in Expo/EAS. `EXPO_PUBLIC_EAS_PROJECT_ID` is intentionally unset in source. Android remote push requires an Expo development/production build; it does not work in Expo Go on Android with SDK 53+. Build after setting the variable and configuring FCM in the Expo project. The Expo push endpoint is used by the backend; configure `EXPO_ACCESS_TOKEN` only if your Expo project requires it. The backend handles request tickets as accepted/failed and does not claim delivery.
- Automated Phase 2 tests use H2 plus a mocked Expo gateway. No real Expo push, Android device, EAS/FCM credential, MySQL deployment, Render account deployment, or weak-network field test has been exercised.


## Safety behavior

- Demo mode defaults to **on** (`DEMO_MODE=true`). Every client screen shows **“DEMO: no help will be sent. Call 112.”** Reports can be recorded and reviewed in the pilot dashboard, but this software does not contact 112 or dispatch anyone.
- The website and app keep a prominent `tel:112` button visible on every screen. Call 112 directly for an active emergency; do not wait for a report acknowledgement.
- Only when an authorized officer records `TEAM_SENT` does resident tracking display that an officer marked a team sent. The wording does not claim an external dispatch was verified.
- Phone numbers are not verified by SMS or OTP and are marked unverified. Do not advertise them as verified.
- Photo upload is a separate request after report creation. It cannot delay report creation; if it fails the report remains saved. Photos are limited to JPEG/PNG/WebP, 8 MB, and stored with their report in MySQL.
- Resident access requires the random per-report token. Keep it private. Officers use database-backed BCrypt credentials; only admins can manage accounts and villages or mark a report false/duplicate.
- After the configured acknowledgement timeout, the system alerts active backup officers in the dashboard and asks the resident to call 112 if the fire is active. Dashboard reports poll every 15 seconds; backup alert and new report changes produce a short browser tone.
- Basic authentication is intended to run behind HTTPS in deployment. Never expose the API over public plain HTTP. Set strong secrets in `.env`; there are no passwords or API keys in the source.
- The 3 reports per phone per 10 minutes throttle is in memory on each backend instance. Add a gateway or shared rate limiter before running multiple backend instances.

## What the pilot does not do

There is no connection, agreement, or integration with 112, police, fire services, SMS, WhatsApp, or a dispatch system. “Team Sent” is an officer-entered dashboard status. No official names or contacts are preloaded. Before any real pilot, obtain district/department approval, decide who staffs the dashboard, test escalation and backup coverage, publish a privacy/retention process, provide HTTPS hosting, and review security with the responsible organization. Keep demo mode on until those decisions are complete.

## Run the full stack with Docker

Requirements: Docker Engine with the Compose plugin, and a domain for a public TLS deployment. Docker is not installed in the build environment used for this delivery, so this Compose stack was not run here.

```sh
cp .env.example .env
# Edit .env: replace all three change-this passwords with unique random values.
# For public deployment, set DOMAIN to a DNS name pointing to this host and ACME_EMAIL to a real email.
docker compose up --build -d
docker compose ps
docker compose logs -f backend gateway
```

Caddy serves the site and `/api` on one HTTPS origin and obtains certificates for the configured public domain. In production, allow inbound ports 80/443, keep 3306 and 8080 private, back up `mysql_data`, and protect `.env`. The backend creates its first admin account from `BOOTSTRAP_ADMIN_USER` and `BOOTSTRAP_ADMIN_PASSWORD` only when that username does not already exist. After first boot, rotate/change credentials through account provisioning before sharing a live pilot; the app intentionally has no public officer signup or password-reset flow. Village list starts with Kargahar and Purahara Barahari as pilot seed entries and admins can add/deactivate entries.

### Render full-stack deployment

The GitHub Pages site is only a static preview. To enable its report, tracking, and officer forms, use the checked-in `render.yaml` Blueprint to create the API and persistent MySQL service on Render. The existing Pages workflow detects the `VITE_API_URL` repository variable: while it is unset, the page remains a disabled preview; after setting it to the deployed API URL ending in `/api`, the workflow publishes the connected site.

1. Connect the public `RupeshKumar5008/rohtas` GitHub repository to a Render account and create a Blueprint from `render.yaml`.
2. Render creates a private MySQL 8.4 service with a 10 GB persistent disk and a public Spring API. Keep `DEMO_MODE=true`. Enter a new admin username and password in Render's protected setup form; do not put credentials in GitHub or this chat.
3. Wait for `/api/health` to pass and copy the API's HTTPS URL. Add a GitHub repository Actions variable named `VITE_API_URL` with that URL plus `/api`, such as `https://YOUR-API.onrender.com/api`. The Pages workflow then builds the website with API access enabled. The app's `EXPO_PUBLIC_API_URL` must use the same HTTPS URL when producing an Android build.
4. Verify public village lookup, submit a dummy report, track it with its private token, and sign in as the bootstrap admin. Keep all use test-only until an organization approves data handling.

**Cost and availability:** Render currently lists the smallest paid private compute at $7/month and persistent disks at $0.25/GB/month. The configured 10 GB MySQL disk is about $2.50/month, for an estimated minimum of about **$9.50/month** before taxes, bandwidth, or other account usage. The API is on Render's free plan, which can sleep after 15 idle minutes and take about a minute to wake; it is not an emergency-grade availability guarantee. Check Render's current [pricing](https://render.com/pricing) before creating the Blueprint. Do not approve an upgrade or add-ons without reviewing their cost.

The database is private; do not enable a public database endpoint. Render's persistent disk is single-instance storage, so this MySQL service must remain one instance. Back up MySQL with `mysqldump`; do not treat disk snapshots as a safe MySQL restore method.

Set `DEMO_MODE=false` only after the responsible organization approves live collection and staffs the officer dashboard. This still does **not** create any 112 integration or dispatch. It only changes the demo label on stored pilot records; use an official emergency channel separately.

## Local development

Requirements: Java 21, Maven, Node.js 22+, npm, and a MySQL 8 server. Create the `rohtas_fire` database and a `fire_app` user, then set environment variables in the shell (never commit them):

```sh
export DB_URL='jdbc:mysql://localhost:3306/rohtas_fire?createDatabaseIfNotExist=true&useSSL=false&serverTimezone=UTC'
export DB_USER='fire_app'
export DB_PASSWORD='your-local-db-password'
export BOOTSTRAP_ADMIN_USER='pilot-admin'
export BOOTSTRAP_ADMIN_PASSWORD='a-long-unique-password'
export DEMO_MODE=true
export ACK_TIMEOUT_MINUTES=5
```

Terminal 1, backend:

```sh
cd backend
mvn spring-boot:run
```

Terminal 2, website:

```sh
cd website
npm ci
npm run dev
```

Open <http://localhost:5173>. Vite proxies `/api` to the backend on port 8080. The officer dashboard uses the bootstrap credentials above.

## Test the report flow

With the backend, MySQL and website running:

1. Submit a report from the website with a callback phone, village and description (GPS/photo are optional). The receipt includes a reference and a private token.
2. Open **Track a report**, enter both values, and confirm the initial status is `Sent`.
3. Sign in to the website as an admin. The dashboard refreshes reports every 15 seconds and sounds on new reports. Acknowledge the report, then set `Team Sent` only if that is true operationally.
4. Track the same report again. Confirm status history and the `Team Sent` text. Try another browser/device with the wrong token and confirm it cannot read that report.
5. Repeat submission from the mobile app; both clients share the same database and dashboard.

The automated H2 integration test covers report creation, token ownership, officer authentication, status changes and resident status refresh. It does not replace the manual real-device/MySQL flow.

## Test on an Android phone

For report submission, install Node/npm and Expo Go on the phone, then connect the phone and development computer to the same trusted Wi-Fi. Start the backend bound to the LAN (`server.address=0.0.0.0` or configure your Spring server accordingly; the default embedded server binds all interfaces). Find the computer's LAN IP. In a new terminal:

```sh
cd mobile
npm install
EXPO_PUBLIC_API_URL=http://YOUR_COMPUTER_LAN_IP:8080/api npx expo start --lan
```

Scan the QR code with Expo Go. Farmer remote push needs an EAS development build and will not work in Expo Go on Android. Your firewall must allow port 8080 from that trusted network. For local HTTP only, Expo Go/dev builds need Android cleartext enabled; use an HTTPS development tunnel/reverse proxy for a safer device test. Do not send real residents' data over public Wi-Fi or plain HTTP. On Android emulator, the default API URL is `http://10.0.2.2:8080/api`.

The app requests foreground location only when the user taps GPS. If permission/GPS fails, village and landmark entry continue to work. Selecting a photo is optional; it uploads after the report POST returns. For a locally prebuilt Android development app using plain HTTP on trusted Wi-Fi, run `APP_ALLOW_HTTP=true npx expo prebuild --platform android`; leave this unset for HTTPS/prod builds. Do not distribute an HTTP-enabled build.

## Build an Android APK

An APK build needs Android build tooling or an Expo Application Services account. EAS cloud builds require your Expo account and accepting its build credentials/terms. For a local debug APK with Android Studio/SDK installed:

```sh
cd mobile
npm install
npx expo prebuild --platform android
npx expo run:android
# For an APK file without installing it:
cd android && ./gradlew assembleDebug
```

For a shareable cloud APK, configure an EAS project with your own Expo account, set `EXPO_PUBLIC_API_URL` to the deployed **HTTPS** API (for example `https://your-domain.example/api`), then run `npx eas-cli build -p android --profile preview`. Review the generated app permissions and signing credentials. This workspace has no `adb`, Android SDK, physical device, or Expo account attached; no APK has been built or installed here.

## API overview

- `GET /api/health`, `GET /api/villages`
- `POST /api/reports` with required `Idempotency-Key` header (returns reference + resident token; same key and same body returns the same receipt)
- `GET /api/reports/{ref}` with `X-Resident-Token`
- `POST /api/reports/{ref}/photo` multipart, with `X-Resident-Token`
- `POST /api/auth/login`, `GET /api/officer/reports`, `PATCH /api/officer/reports/{ref}/status`, `PATCH /api/officer/reports/{ref}/verification`, `POST /api/officer/reports/{ref}/alerts`, `POST /api/officer/alerts/{id}/correction`, `POST /api/officer/alerts/{id}/cancel`, `GET /api/officer/alerts`, `POST/DELETE /api/alerts/subscription`, `POST /api/reports/{ref}/observations`, `POST /api/alerts/{id}/observations`
- Admin-only `GET/POST/PATCH /api/admin/officers` and `/api/admin/villages`

Status sequence: `SENT` → `ACKNOWLEDGED` → `TEAM_SENT` → `CLOSED`; admins may mark `FALSE_DUPLICATE` from open states. Every change is recorded in report history. MySQL schema is created/updated by Hibernate at startup; before a real service, replace `ddl-auto=update` with reviewed migrations and a retention/backup policy.

## Verified in this workspace

- `mvn test`: passed, including Spring MockMvc/H2 report and Phase 2 flows: demo-only subscriptions, coordinator-only verification with history, safe smoke observations that do not auto-confirm, alert send/correct/cancel (Expo gateway mocked), invalid-login rejection, public village lookup, idempotent replay and changed-details conflict.
- `npm test` and `npm run build` in `website`: passed, including browser retry-queue expiry/clear behavior.
- `npm test` in `mobile`: tests the SecureStore-backed retry queue's key reuse, edited payload key rotation, expiry and clear behavior.
- `EXPO_HOME=/tmp/rohtas-expo EXPO_NO_TELEMETRY=1 npx expo export --platform android --output-dir /tmp/rohtas-mobile-phase2-check`: passed; Metro produced the Android JS bundle including the opt-in and notification code. This is not a signed APK, EAS build or device test.
- Full live website/app → MySQL → officer dashboard flow and Android install were **not** run here. Docker, MySQL, `adb`/Android SDK, Expo account, deployment domain and organizational approval are not available in this environment.

### Phase 1 manual checks still required

1. Start the API against real MySQL and open the website; confirm village names load without logging in.
2. Submit one report, then retry the same request with its saved key. Confirm one database row and the same reference/private token are returned. Reuse the key with edited details and confirm HTTP `409`.
3. Use the Android app against the same HTTPS API, turn off the network, type a report and submit. Confirm the receipt is **not** shown, the draft survives app restart, `Call 112` remains available, and retry after restoring the network creates one report visible to the officer dashboard.
4. Repeat with throttled/slow internet, check a request timeout followed by retry, then delete a queued draft and confirm it is gone. Do not use real resident information during these checks.

### Phase 2 manual checks still required

1. Create an Expo EAS project, configure Android FCM credentials, set `EXPO_PUBLIC_EAS_PROJECT_ID`, create a development build, and install it on a real Android phone. Do not test remote notifications using Android Expo Go.
2. With `DEMO_MODE=true`, opt in a test phone, select its village and tick the demo test-device box. Verify notification permission appears only after tapping the opt-in button, then check the API stores the subscription. Opt out and verify it is removed.
3. Add named officer accounts and have the admin designate a trained coordinator. Verify an ordinary officer gets `403` for verification and alert controls.
4. Submit a test report; send an unverified alert to selected villages. Confirm only opted-in demo devices receive it; inspect content for broad area only. Correct and cancel, confirming same targets and no reporter details/exact location. Check Expo ticket status versus actual notification receipt on each phone.
5. Submit a smoke observation from the reporter's safe place and another from an opted-in farmer who opened the alert. Confirm officer dashboard count increments but verification stays `UNVERIFIED`; repeat and confirm it does not create a duplicate observation. Confirm a device outside the selected village audience is rejected.
6. Repeat against real MySQL, weak internet and multiple low-cost Android devices. Verify acknowledgement timeout behavior with an intentionally short test timeout. Never use real incident data before organizational approval and a privacy/retention procedure.
