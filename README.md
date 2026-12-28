# Sanctum

Nextcloud on Android in one app, for several accounts at once. Sanctum starts with the calendar and
the tasks: a calendar view of all accounts, a sync of their calendars with the Android calendar that
runs in the background, so that a separate sync app such as DAVx5 is no longer needed, and the task
lists of all accounts. Contacts, files, Talk and notes follow once these work well.

Sanctum is built with Ionic 9, Angular 21 and Capacitor 9; the Android parts are native. It is in
its 0.x line: usable, but changing quickly. What comes next is in the [roadmap](ROADMAP.md), what
changed in the [changelog](CHANGELOG.md).

## What it does today

- **Accounts:** sign in to one or more Nextcloud servers with Nextcloud Login Flow v2 (an app
  password, no OAuth setup on the server). App passwords are kept in the Android Keystore. When a
  server rejects an app password, the account asks you to sign in again and keeps its data.
- **Calendar:** month, week, day and agenda views of the calendars of all accounts, each in its
  calendar's colour; calendars can be shown or hidden; events can be created, edited and deleted,
  with location, repetition and reminders, and moved to another calendar.
- **Calendar sync on Android:** the calendars of all accounts are kept in the Android calendar and
  synced in the background, so every calendar app on the phone shows and changes them, also
  offline. Changes are written with `If-Match`, so a newer version on the server is never
  overwritten; a conflict keeps both versions. How it works: [docs/native-sync.md](docs/native-sync.md).
- **Tasks:** the task lists of all accounts in one list, with subtasks, due dates, priorities and
  completion; tasks can be created, edited and deleted and are synced with Nextcloud (CalDAV VTODO)
  while the app is open.
- **App lock:** optional biometric unlock after a timeout, screenshot protection, and an encrypted
  local cache (SQLCipher).
- **Languages:** English and German, or the system language.
- **Design:** the Azentrius design system, dark and light following the device or a choice in the
  settings.

The app already contains first versions of modules for files, Talk, notes and contacts. They
are hidden for now and come back one by one; one setting in
`src/app/core/modules/app-modules.ts` decides which modules the app shows.

## Building

You need Node.js 24 with npm, JDK 21 and the Android SDK (compile SDK 37).

```sh
git clone https://github.com/Azentrius/sanctum.git
cd sanctum
npm ci
npm run build
npx cap sync android
cd android
./gradlew assembleFossDebug     # or assemblePlayDebug
```

The APK is in `android/app/build/outputs/apk/`. Two flavors exist: `foss` contains no Google Play
services or Firebase (checked by `scripts/verify-foss-purity.sh`), `play` may use them.

Signed release builds come from the `release` workflow; locally they need `android/key.properties`
(see `android/key.properties.example`). iOS builds are not maintained at the moment.

## Development

```sh
npm start              # the app in a browser, http://localhost:4200
npm run lint
npm test               # unit tests (Vitest through Angular's unit-test builder), watch mode
npm run test:ci        # unit tests once, with a coverage summary
npm run test:scripts   # tests of the Node scripts in scripts/
npm run test:browser   # goes through the web build in www/ with Chromium, see below
```

In the browser, CalDAV and Login Flow requests go through a development proxy
(`src/proxy.conf.js`); the target server comes from the `X-Nextcloud-Server` header. On Android,
WebDAV methods go through the native `DavHttp` plugin (OkHttp), because Capacitor's HTTP layer does
not pass request bodies of methods like `PROPFIND` and `REPORT` reliably.

Unit tests live next to the code as `*.spec.ts`. Angular's runner does not allow `vi.mock()` for
relative imports; use `TestBed` providers there. Packages such as `@capacitor/core` can still be
mocked with `vi.mock()`.

### Browser test

The job `browser` opens the finished web build in Chromium, in a window as small as a phone and in
German and English, and uses it like a person would: `e2e/` with Playwright.

- **Covered:** sign-in, app lock and the error pages; the calendar as month, week, day and agenda; new
  and existing events with date dialog, repetition and reminder; tasks with their due date; the
  settings menu and every page it offers. After each step the page has to answer within five seconds,
  without an error in the console, a request to another address or anything wider than the window.
- **Not covered:** everything native on Android, such as the calendar provider, the sync, the
  notifications and the fingerprint. `e2e/phone.mjs` stands in for the native plugins and answers with
  made-up data from `e2e/sample-data.mjs`, so a changed plugin has to be changed there too. The job
  `sync` tests the real sync on an emulator.

axe-core checks the accessibility of each page. The rules in `KNOWN_RULES` (`e2e/app.mjs`) have findings
from before this test, which the summary of each run lists; a finding of any other rule fails it.

The artifact `sanctum-browser-test` of a run has a screenshot of each page, the accessibility findings
and a trace of each failure (`npx playwright show-trace trace.zip`). To run the test on your computer:
`npm run build`, `npx playwright install --only-shell chromium`, `npm run test:browser`.

## Contributing and security

See [CONTRIBUTING.md](CONTRIBUTING.md). Please report security problems privately as described in
[SECURITY.md](SECURITY.md).

## License

Sanctum is free software under the [GNU General Public License 3.0 or later](LICENSE). The Sanctum
app icon and the Azentrius name and word mark are not covered by that license; see [NOTICE](NOTICE).
