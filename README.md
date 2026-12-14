# Rohtas Field Fire Pilot

Android-first Expo app and responsive React/Vite website for wheat-field fire reports in Kargahar, Rohtas, Bihar. Both clients use one Spring Boot API and MySQL database. The attached concept HTML informed the simple location-first report form and the clear emergency disclaimer.

The GitHub Pages site is a **resume preview only**. It shows the website interface with reporting, tracking and officer login disabled; GitHub Pages cannot run this project's Spring Boot API or MySQL database. The full working stack still needs a separate host.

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

Requirements: Docker Engine with the Compose plugin, and a domain for a public TLS deployment. Docker is not installed in the build environment used for this delivery, so this compose stack was not run here.

```sh
cp .env.example .env
# Edit .env: replace all three change-this passwords with unique random values.
# For public deployment, set DOMAIN to a DNS name pointing to this host and ACME_EMAIL to a real email.
docker compose up --build -d
docker compose ps
docker compose logs -f backend gateway
```

Caddy serves the site and `/api` on one HTTPS origin and obtains certificates for the configured public domain. In production, allow inbound ports 80/443, keep 3306 and 8080 private, back up `mysql_data`, and protect `.env`. The backend creates its first admin account from `BOOTSTRAP_ADMIN_USER` and `BOOTSTRAP_ADMIN_PASSWORD` only when that username does not already exist. After first boot, rotate/change credentials through account provisioning before sharing a live pilot; the app intentionally has no public officer signup or password-reset flow. Village list starts with Kargahar and Purahara Barahari as pilot seed entries and admins can add/deactivate entries.

### Railway deployment (optional)

Railway does not run Compose directly. Create one Railway project with a managed MySQL service, an API service connected to this GitHub repository with root directory `/backend`, and a website service connected to the same repository with root directory `/website`. Both application services build from their local Dockerfiles. Give the **website only** a public Railway domain; keep MySQL and the API private. Name the managed database service `MySQL`. In website Variables, set `API_UPSTREAM=backend.railway.internal:8080` and leave Railway's assigned `PORT` intact; nginx will proxy the website's same-origin `/api` requests privately to the API. In API Variables, set `PORT=8080`, `DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}?useSSL=false&serverTimezone=UTC`, `DB_USER=${{MySQL.MYSQLUSER}}`, `DB_PASSWORD=${{MySQL.MYSQLPASSWORD}}`, `DEMO_MODE=true`, `ACK_TIMEOUT_MINUTES=5`, `BOOTSTRAP_ADMIN_USER`, `BOOTSTRAP_ADMIN_PASSWORD` (a newly generated secret), and `CORS_ORIGINS=https://YOUR-WEBSITE-DOMAIN`. Add a health check `/api/health` to the API service. Keep the API and MySQL private. Photos are stored in MySQL so the website does not need a separate persistent upload volume. Confirm MySQL storage is persistent before deploying. Railway's free plan currently provides $5/month in usage and may sleep services; do not upgrade to a paid plan without reviewing its pricing and approving the charge. For the mobile APK, build with `EXPO_PUBLIC_API_URL=https://YOUR-WEBSITE-DOMAIN/api` so it uses the website's same-origin API proxy.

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

Install Node/npm and Expo Go on the phone, then connect the phone and development computer to the same trusted Wi-Fi. Start the backend bound to the LAN (`server.address=0.0.0.0` or configure your Spring server accordingly; the default embedded server binds all interfaces). Find the computer's LAN IP. In a new terminal:

```sh
cd mobile
npm install
EXPO_PUBLIC_API_URL=http://YOUR_COMPUTER_LAN_IP:8080/api npx expo start --lan
```

Scan the QR code with Expo Go. Your firewall must allow port 8080 from that trusted network. For local HTTP only, Expo Go/dev builds need Android cleartext enabled; use an HTTPS development tunnel/reverse proxy for a safer device test. Do not send real residents' data over public Wi-Fi or plain HTTP. On Android emulator, the default API URL is `http://10.0.2.2:8080/api`.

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
- `POST /api/reports` (returns reference + resident token)
- `GET /api/reports/{ref}` with `X-Resident-Token`
- `POST /api/reports/{ref}/photo` multipart, with `X-Resident-Token`
- `POST /api/auth/login`, `GET /api/officer/reports`, `PATCH /api/officer/reports/{ref}/status`
- Admin-only `GET/POST/PATCH /api/admin/officers` and `/api/admin/villages`

Status sequence: `SENT` → `ACKNOWLEDGED` → `TEAM_SENT` → `CLOSED`; admins may mark `FALSE_DUPLICATE` from open states. Every change is recorded in report history. MySQL schema is created/updated by Hibernate at startup; before a real service, replace `ddl-auto=update` with reviewed migrations and a retention/backup policy.

## Verified in this workspace

- `mvn test`: passed, including a Spring MockMvc/H2 resident-to-officer API flow and invalid-login rejection.
- `npm run build` in `website`: passed with Vite production output.
- `npx expo export --platform android` in `mobile`: passed; Metro produced the Android JS bundle. This is not a signed APK.
- Full live website/app → MySQL → officer dashboard flow and Android install were **not** run here. Docker, MySQL, `adb`/Android SDK, Expo account, deployment domain and organizational approval are not available in this environment.
