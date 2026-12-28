# Native sync

Sanctum syncs the calendars and the address books of its Nextcloud accounts with Android, in the
background and without a separate sync app. This document is the plan for that work: the
architecture, the stages and what each stage has to prove before the next one starts. It replaces
the earlier pilot plan, which covered a single test calendar.

## Goal

- Every calendar of every Sanctum account can appear in the Android calendar, so any calendar
  app on the phone shows and edits it.
- Changes travel both ways: from Nextcloud to the phone and from any calendar app on the phone to
  Nextcloud, also when they were made offline.
- The sync runs without Sanctum being open, within Android's rules for background work.
- On Android, Sanctum's own calendar view reads and writes the same data, so there is one copy.
- Once calendars work, contacts follow the same way.

Done means: an event created, changed or deleted in Nextcloud, in Sanctum or in another calendar
app arrives everywhere else; offline changes survive a restart; a conflict never overwrites a newer
version silently; repeating the same sync creates no duplicates.

## Architecture

```
Nextcloud (CalDAV)  <--  WorkManager job (Kotlin, no WebView)  -->  Android Calendar Provider
                              |                                        ^
                              | credentials, pins, accounts            | read / write
                              v                                        |
                         native stores  <-- written by the app   Sanctum calendar view (plugin)
```

- **Kotlin in the Android app.** The sync lives in `android/app/src/main/java/de/azentrius/sanctum/sync/`
  and runs without the WebView. A Capacitor plugin (`SanctumSync`) connects it to the app.
- **One Android account per Sanctum account** (account type `de.azentrius.sanctum`), shown under
  "Accounts" in the Android settings. Calendars belong to it in the Calendar Provider, as a sync
  adapter owns them. Removing the Sanctum account removes the Android account and its local
  calendars, never data on the server.
- **The Calendar Provider is the store,** as in DAVx5: each server calendar is one provider
  calendar; href, ETag and the sync token are kept in the provider's sync columns. There is no second
  database of events.
- **Mapping between iCalendar and the provider** comes from DAVx5's `synctools` (GPL-3.0-or-later),
  copied into `android/synctools/` at a pinned commit of `bitfireAT/davx5-ose` and built as a Gradle
  module of its own. It brings recurrences, exceptions, all-day events, reminders, attendees and
  the preservation of unknown properties. Changes to the copy are kept small and listed in its
  README, so a later update from upstream stays possible.
- **WebDAV** through dav4jvm (MPL-2.0), on the OkHttp client that already carries Sanctum's
  certificate pins.
- **Sync algorithm,** per calendar: WebDAV sync (`sync-collection`) when the server offers a sync
  token, otherwise a listing of ETags; changed resources are fetched with `calendar-multiget` in
  batches. Local changes (the provider's dirty and deleted rows) are uploaded first, with `If-Match`
  for changes and deletions and `If-None-Match: *` for new events. A 412 answer is a conflict:
  the event takes the server's version, the local version is uploaded as a copy, and the user
  decides by deleting one. A listing that is incomplete or fails never leads to local deletions.
- **Scheduling:** a periodic WorkManager job per account, a run after a local change (started by
  Sanctum itself for its own changes, by Android's sync framework for those of other calendar apps,
  also while Sanctum is not running) and a run on request. One sync per account at a time.
- **Credentials:** the app hands each account's app password to a native store when the user signs
  in or signs in again. It is encrypted with a key in the Android Keystore that does not need the
  user to unlock the app, so the job can run after the first unlock of the device. Nothing reads
  the password back into the WebView. Certificate pins are stored natively too.
- **App lock and privacy:** events in the Android calendar can be read by every app the user grants
  calendar access. Sanctum's app lock protects Sanctum, not the Android calendar. The app says so
  where it asks for calendar access and in the sync settings.

## Decisions

- All calendars of an account are synced once its sync is switched on; each one can be switched
  off in Sanctum (2026-11-01). Since 3d every account syncs on Android; single calendars can still
  be left out (2026-11-01).
- On Android, Sanctum's calendar reads and writes only the Android calendar; the JavaScript CalDAV
  sync and its cache are no longer used for calendars there. One copy of the data, and events can
  be changed offline (2026-11-01).
- On Android the phone's calendar app reminds of Sanctum's events, as of any other calendar in the
  Android calendar; Sanctum plans no reminders of its own for them, so none comes twice
  (2026-11-01).
- The editor sets the repetition as a choice with an end: never, every day, every weekday (Monday
  to Friday), every week, every month, every year, ending never, on a date or after a number of
  times. A rule from elsewhere that fits none of these shows as "custom" and stays as it is unless
  another choice is made (2026-11-01).
- An event can have several reminders from a fixed list: at the start, 5, 10, 15 or 30 minutes,
  1 hour, 1 day or 1 week before; all-day events at 9:00 on the day, the day before, two days or a
  week before (2026-11-01).
- Moving a repeating event to another calendar takes its changed and cancelled dates along, so
  nothing is lost (2026-11-01).
- The interval of the background sync is a setting in Sanctum: every 15 minutes (the default),
  hourly, every 4 hours or only on request. After a change on the phone the sync runs at once in any
  case (2026-11-01).
- Events in the Android calendar are readable by apps with calendar access, as with DAVx5; Sanctum
  explains this where it asks for calendar access and in the sync settings (2026-11-01).
- Until uploads came in 3c, the synced calendars were read-only on the phone (2026-11-01). Since
  3c every calendar the user may write on the server can be changed in any calendar app.
- A conflict (an event changed on the phone and on the server since the last sync) keeps both
  versions: the event takes the server's version, and the phone's version is uploaded as a new
  event with "(copy)" ("(Kopie)" on a German phone) after its title. Nothing is lost, there is no
  extra dialog, and the user deletes the version not wanted (2026-11-01).
- Contacts stay off until the user allows them in the sync settings; nothing asks after an update or
  a sign-in, so nobody who still uses DAVx5 gets every contact twice (2026-12-28).
- Once contacts are allowed, the user's own and shared address books sync. The two address books
  Nextcloud makes by itself, all users of the server and "Recently contacted", are listed but off
  (2026-12-28).
- Contact groups are the categories of a contact (`CATEGORIES`), as Nextcloud's own Contacts app
  keeps them and as DAVx5 recommends for Nextcloud. Groups as vCards of their own are not supported
  (2026-12-28).
- A conflict in a contact keeps both versions as for events: the contact takes the server's, the
  phone's becomes a second contact with "(copy)" after its name (2026-12-28).

## Stages

Each stage is one or a few pull requests. It is finished when its checks ran: automated tests in
CI, and the listed checks on a real device.

### 3a Foundation

- Kotlin and the `SanctumSync` plugin in the Android app.
- The Android account type with a minimal authenticator; an Android account for every Sanctum account,
  created, renamed and removed together with it.
- The native credential store and the native, persistent certificate pins.
- Checks: JVM tests for the stores; the debug APK installs, the accounts appear in the Android
  settings and disappear when they are removed in Sanctum.

### 3b Nextcloud to the phone

- `synctools` and dav4jvm in the build; calendar permission in the app.
- Discovery of the calendars of an account; a provider calendar per selected calendar with its
  name, colour and read-only state.
- Download sync with WebDAV sync, recurrences, exceptions, all-day events and reminders.
- WorkManager scheduling and a sync status per account (last success, error).
- Checks: instrumented tests on an emulator against a Nextcloud container in CI; on the device, the
  calendars of two accounts appear in the phone's calendar app and follow changes made in Nextcloud.

How 3b is built:

- **Discovery** on every sync: `current-user-principal` from `remote.php/dav/`, its
  `calendar-home-set`, then the collections there that are calendars and hold events. Calendars
  new on the server are added and sync at once, changed names and colours are taken over,
  calendars gone from the server are removed with their events (`LocalCalendars`).
- **Read-only until 3c:** every calendar was read-only on the device, so no change made in another
  calendar app could get lost. A calendar the user switches off keeps its row with `SYNC_EVENTS=0`
  and loses its events; switching it on again downloads them.
- **Download** per calendar (`CalendarDownload`): `sync-collection` with the stored token, the
  whole listing when there is no token or the server rejects it, followed up while the server
  truncates (507); a `PROPFIND` listing for a server without `sync-collection`. Changed events come
  in batches of 20 by `calendar-multiget` and are stored with their exceptions through synctools;
  the file name is the event's `_SYNC_ID`, its ETag decides whether it changed. An event that
  cannot be read is skipped, not the sync. The new token is saved last.
- **What the server calls deleted is asked for again:** Nextcloud sums up the changes since a token
  with the highest operation per file name, so an event deleted and made again in between is
  reported as deleted. Before an event goes from the device, the names reported as deleted are
  fetched once more with `calendar-multiget`; what the server still returns is kept (and stored if
  it changed), only the rest is deleted.
- **Jobs:** a periodic WorkManager job per account at the chosen interval, a single run on request,
  both needing a network; one sync per account at a time. Network and server errors are retried
  with backoff. A rejected app password stops the background sync until the user signs in again,
  so the server's brute-force protection is not fed every 15 minutes.
- A server in the local network needs the permission `ACCESS_LOCAL_NETWORK` since Android 17. Without it
  a connection only times out, so a failed sync checks whether the server's address is local and ends
  as `local_network` instead of `network`, without a retry. The app asks for the permission.
- **Sync adapter:** Sanctum is registered as the sync adapter of its accounts' calendars, as DAVx5
  is, so Android treats them as synced calendars and a calendar app's "refresh" starts a run. In 3b
  it did not react to changes on the device (`supportsUploading="false"`); 3c switched that on.
- **App:** "Calendar sync" in the settings menu of the Android app: calendar access, the interval,
  per account the switch, the status of the last sync and "Sync now", and per calendar its switch,
  with the notes on privacy, read-only calendars and DAVx5.
- **Tests against Nextcloud:** the CI job `sync` (see below) runs `NextcloudSyncTest` on an
  emulator.
- **Still open in 3b:** the checks on the device.

### 3c The phone to Nextcloud

- Upload of created, changed and deleted events with `If-Match` / `If-None-Match`.
- Conflicts keep both versions: the server's in the event, the phone's as a copy next to it.
- A sync right after local changes, also when Sanctum is not running.
- Checks: tests for lost answers, repeated uploads and 412; on the device, events made in another
  calendar app, also offline, arrive in Nextcloud.

How 3c is built:

- **Writable calendars:** a calendar gets owner access in the Calendar Provider when the user may
  write it on the server (`current-user-privilege-set`), read access otherwise; discovery takes over
  a change on every sync. The settings mark read-only calendars.
- **Upload first** (`CalendarUpload`), per calendar and before its download: changed or deleted
  single dates of a repeating event mark their event as changed (synctools); then deletions go to
  the server with `If-Match` (or `If-Schedule-Tag-Match`), then new and changed events. A new event
  gets a UID if it has none, saved before the upload, and its file name comes from the UID (a UUID
  made from the UID when the UID is not a good file name), so a repeated upload uses the same name.
  After the upload the event takes the server's ETag and is no longer marked as changed. Exceptions
  added to a series before its first upload (by Sanctum or another calendar app) know it by its
  row only, and Android expands the dates they replace next to them until they carry the series'
  name in `ORIGINAL_SYNC_ID`. So the upload keeps no ETag for such a series, and the download in
  the same sync fetches it again and stores it with its exceptions tied to its name, as it stores
  any series from the server.
- **When the server has another version** (412, or 404 for a change):
  - its version is fetched; if it says the same as the device (apart from `DTSTAMP`, `PRODID` and
    line folding), an earlier upload went through and only its answer was lost: nothing else
    happens;
  - otherwise the device's version is uploaded as a new event with "(copy)" after its title, under
    a UID made from the original UID and the content, so a repeated attempt finds the copy it made
    before; then the event takes the server's version, and the copy arrives with the download;
  - a change to an event the server no longer has is uploaded again under the same name;
  - a deletion of an event the server changed (412) or refuses (403) is dropped: the next download
    lists the whole calendar, and the event comes back.
- **The server refuses the data** (another 4xx answer, for example 403 or 409 with a reason): its
  own version stays, as DAVx5 does it; a new event the server refuses stays on the phone only. A
  calendar that cannot be written any more gets back the server's version of anything changed.
- **The download leaves alone** an event changed or deleted on the device and not uploaded yet, so
  a change made during a sync is uploaded next time instead of being overwritten.
- **After a change on the phone:** the sync adapter supports uploads, and the Android account syncs
  the calendar authority automatically, so the sync framework calls Sanctum after a calendar app
  changed an event, also while Sanctum is not running. The sync runs right in the sync adapter,
  under the same lock per account as the WorkManager job, and only when one of the account's
  calendars has a change; a network or server error hands the next try to WorkManager.
- **Switching off** a calendar or an account removes its events from the phone. While changes are
  not uploaded yet, the settings ask first, and switching off anyway drops them.
- **Waiting for a sync:** switching a calendar and removing an account take the lock of the account.
  They wait for it off the thread Capacitor runs all native calls on (`PluginWork`), in the order the
  app made them. A switch lets the running sync finish. A removal stops it: the calendars go anyway,
  and the app has revoked the app password by then, unless the server does not answer. Adding an
  account waits for a removal before it, because after signing in again both have the same name in
  Android.
- **App:** the settings say that calendar apps can change the events, how conflicts end, and how
  many conflicts the last sync had.
- **Tests against Nextcloud:** `NextcloudSyncTest` also covers what calendar apps change on the
  device (see below).
- **Still open in 3c:** the checks on the device.

### 3d Sanctum's calendar on the same data

- On Android, the calendar view reads the provider (its instances already expand repetitions) and
  writes through it; the JavaScript CalDAV path is no longer used for calendars there.
- The editor gains location, reminders, repetition, moving to another calendar and read-only
  calendars.
- Checks: the view shows the same events as the phone's calendar app; edits in Sanctum show up
  there and in Nextcloud.

How 3d is built, in two steps: first the calendar screens on the Android calendar with the editor
as it was (3d-1), then the new fields of the editor (3d-2).

- **Every account syncs:** registering an account with the native side starts its sync, and the
  plugin switches on accounts of earlier versions when it loads. The settings keep the switch per
  calendar, the interval and "Sync now"; the switch per account is gone. Without calendar access
  the calendar screen asks for it; granting it starts the sync of every account.
- **One source for the calendar screens:** `CalendarSource` with two implementations, chosen once
  at start: `NativeCalendarSource` on Android, `CaldavCalendarSource` elsewhere (the earlier path
  through `CalendarService`, `EventService` and the sync service, unchanged). The calendar page and
  the editor use only the source.
- **Reading** (`DeviceEvents`, plugin `listCalendars`, `listEvents`, `getEvent`): the calendars of
  Sanctum's accounts that sync, and the provider's instances of the visible range, repetitions
  expanded by Android. A calendar's id is its URL as on the CalDAV path, so whether the calendar
  screen shows it carries over. All-day dates (midnight UTC in the provider) show on their calendar
  day in any time zone.
- **Writing** as a calendar app does, not as the sync adapter, so the provider marks each change
  and the upload of 3c takes it to the server. The plugin starts a WorkManager job for it right
  after the write: the sync framework waits at least 30 seconds and, as seen on a Pixel, minutes.
  A single event is changed in its row.
  For a date of a repeating event, "this event" adds an exception through
  `CONTENT_EXCEPTION_URI` (or changes the exception there is), and deleting it adds a cancelled
  exception, which goes to the server as an `EXDATE`. The provider takes only some columns for a
  new exception: a start and a duration, from which it computes the end, never an end; and
  without a status it marks the date as tentative, so the exception gets the status of its
  series; "all events" changes the series, and a new
  time moves every date by as much as the edited one; deleting removes the series. Writes to
  calendars that are read-only on the server are refused (`READ_ONLY`), and the editor offers only
  writable calendars for new events and as targets of a move.
- **Live:** while the app runs, the plugin watches the Android calendar and reports changes
  (`calendarChanged`, debounced), so the screen follows the sync, other calendar apps and its own
  writes. Writes work offline; pull to refresh asks every account for a sync.
- **No second sync, no second reminder:** on Android the sync service leaves the calendars alone
  (task lists still come through CalDAV while that module is hidden) and hands no events to the
  reminders.
- **Tests:** `NextcloudSyncTest.followsSanctumsCalendar` writes through `DeviceEvents` and checks the
  server; specs cover the mapping between the provider and the app, all-day days and the sync
  service on Android.

What 3d-2 adds to the editor, on Android only (the CalDAV path keeps its fields):

- **Location** in the event row (`EVENT_LOCATION`), also for a single date of a series.
- **Repetition** (`event-details.helpers.ts`): the choices of the decision above become a rule with
  `FREQ`, `BYDAY` only for weekdays, and `COUNT` or `UNTIL`; the day of a weekly, monthly or yearly
  repetition is the event's own. `UNTIL` includes its day: a date for all-day events, the last
  second of that day in UTC otherwise. The editor reads the rule of the series back and keeps one
  it cannot show. A rule turns a single event into a series (with a duration instead of an end);
  no rule turns a series into a single event on its first date, and its changed dates go. A new
  rule or calendar for a date of a series applies to the whole series, so the editor does not ask
  then.
- **Reminders** as pop-up rows in the provider's reminders table, in minutes before the start
  (negative after it; all-day events count from midnight at the start of the day, so 9:00 on the
  day is -540). Saving replaces the pop-up reminders and leaves others (e-mail) alone; the provider
  marks the event as changed, and synctools uploads them as `VALARM`. A changed single date gets
  its own reminders, by default those of its series. Switching between all-day and timed starts
  the list over, since the two count differently.
- **Moving** to another calendar: the event, a whole series, is added there with the editor's
  values and deleted here; on the server a new event in one calendar and a deletion in the other.
  A series takes its changed and cancelled dates along as exceptions of the new series, moved by as
  much as the series. Its extra and left-out dates (`RDATE`, `EXDATE`) come along while its rule and
  times stay.
- **Tests:** `NextcloudSyncTest.followsSanctumsEditor` checks location, rule and reminder on the
  server, what the editor reads back for a date, a date with its own place and reminder, a move
  with that date, and a series that no longer repeats; specs cover the rules, their ends and the
  names of the reminders.

### 3e Contacts

The address books of all accounts in the Android contacts, with the same building blocks: the
contacts mapping of `synctools`, CardDAV through dav4jvm, and the accounts, credentials, pins, jobs
and the lock per account of the calendars. In two parts, each a pull request of its own:

- **3e-1, server to phone:** discovery, download, photos, groups, the address books in the sync
  settings, the permission. The contacts are read-only on the phone.
- **3e-2, phone to server:** upload with `If-Match` and `If-None-Match`, conflicts with a copy,
  address books the user may write become editable, new contacts and groups from any contacts app.
  Before that an update of the `synctools` copy: since 2026-10-29 upstream has fixed how phone types,
  messenger links and a department without a company are written back.

Sanctum's own contacts screens stay hidden; showing them again, on the Android contacts, is a step
after 3e.

**Checked against DAVx5 (`95276238`, 2026-12-28) and Android's documentation:**

- The Contacts Provider knows accounts, but no address books inside an account. DAVx5 makes an Android
  account of its own for every address book, with an account type of its own, and Sanctum does the
  same: type `de.azentrius.sanctum.addressbook`. The alternatives do not hold: one Android account for
  all address books of a Sanctum account loses which contact belongs where and mixes read-only with
  writable ones, and the column `data_set` is meant for several sync adapters of one account, is not
  shown by contacts apps and has no sync state of its own.
- **`SyncAccounts`** lists only the type `de.azentrius.sanctum`. The app compares that list with its
  accounts at start and removes what it does not know, so it never sees, and never removes, an address
  book account. The other way round these need a clean-up of their own: an address book account
  whose Sanctum account is gone is removed when the app starts and on the next background run.
- **Removing an account** removes its address book accounts first, under the lock of the account,
  then the account itself. Nothing changes on the server.
- **The app password** stays in `CredentialStore` under the id of the Sanctum account. An address book
  account holds that id and the URL of its address book, no password.
- **Android 17 QPR2** (37.2) has the permission `MANAGE_CONTACTS`: no dialog, but a switch in the
  Android settings ("Special app access"). Google says that apps for the Android release after 17 can
  write contacts only with it. DAVx5 asks for it from 37.2 on instead of `READ_CONTACTS` and
  `WRITE_CONTACTS`, and Sanctum does the same; whoever has granted the old ones keeps them.

How 3e-1 is built:

- **Discovery** (`AddressBookDiscovery`) on every sync: the principal, its `addressbook-home-set`,
  the collections there that are address books. What the user chose is kept per account in a store of
  its own (`AddressBookStore`), because an address book that is switched off has no Android account
  that could remember it. New address books are on, except the two Nextcloud makes by itself (their
  names start with `z-server-generated--` and `z-app-generated--`).
- **Android accounts** (`LocalAddressBooks`): one per address book that syncs, named
  "Contacts (alice@cloud.example.com)". Two address books with the same name get their folder name
  added. A new name on the server moves the contacts to an account with the new name, as DAVx5 does:
  renaming an account would make the provider drop its contacts. Switched off, the account and its
  contacts go; switched on, they are downloaded again.
- **Download** (`ContactDownload`): the same steps as for a calendar, now shared
  (`CollectionDownload`): `sync-collection` or a listing, `addressbook-multiget` in batches, and
  asking again for what the server calls deleted. The contacts come as vCard 4 where the server offers
  it, as in DAVx5. File name, ETag and UID are in the sync columns of the raw contact, the sync token
  in the provider's sync state of the account.
- **Photos** inside the vCard are stored in full size. The provider processes a photo after the contact
  is saved, so the ETag is written last: a sync that stops in between fetches the contact again. A
  photo that is only a link is not loaded: in a shared address book the link comes from someone else,
  and the phone would open it with the user's address or app password. 3e-2 must keep such a link when
  it uploads the contact.
- **Groups:** each category is a group of the address book, visible from the start, because Android
  hides contacts that are only in hidden groups from some apps, for example car kits. Groups without
  members go after the sync. A group that is a vCard of its own arrives as a contact, as in DAVx5
  with this setting.
- **Read-only until 3e-2:** the sync adapter of the address books does not support uploads and names no
  fields to edit, so contacts apps offer neither editing nor these accounts for new contacts; the
  rows are marked read-only as well. What an app changes or deletes anyway is undone by the next sync;
  a contact an app adds anyway stays on the phone, and switching its address book off asks first.
- **Favourites and ringtones** are only on the phone and stay there (`ContactMarks`): the provider keeps
  them at the merged contact but not in read-only raw contacts, from which it works them out again when
  a contact changes. So each sync copies them there first, for the address books of all accounts at
  once. A mark that a contact of another account carries stays with that one, except with DAVx5's, which
  may go soon.
- **Permission:** contacts and calendars are independent. Without calendar access only the address
  books sync, without contacts access only the calendars. An error in one part does not hold up the
  other, unless the server cannot be reached or rejects the password; the first error is what the
  settings show. New access starts a sync wherever the user gave it, also while another one runs. When
  the access is taken away, the contacts stay as they are, and the switches still remove them.
- **Uploads** of calendar changes leave the address books out, so an event does not wait for them.
- **App:** the sync settings, now "Calendars and contacts" in the settings menu, gain the access to the
  contacts with a note on privacy, and per account the address books with a switch each.

## Tests in CI

- JVM unit tests of the Kotlin code run in the job `android`.
- The job `sync` starts Nextcloud (SQLite, pinned image) behind an nginx proxy that speaks TLS with
  a certificate made for the run (`scripts/start-ci-nextcloud.sh`), then an Android emulator (API 34,
  KVM on GitHub's Linux runners) and runs the instrumented tests in `android/app/src/androidTest/`
  with `connectedFossDebugAndroidTest`. The emulator reaches the server as `10.0.2.2`; the server's
  address, user, password and certificate reach the tests as instrumentation arguments, and the
  tests trust only that certificate. A missing emulator, server or argument fails the job, never
  passes it.
- `PluginHttpTest` covers the requests of the app itself (`PluginHttp`, for the sign-in and the tasks): in
  the running app a server that does not answer holds up no other native call, and every request is
  answered exactly once, also after an error or with a wrong certificate pin.
- `WaitingCallsTest` covers the native calls that may wait: during a sync with a server that does not
  answer, switching a calendar waits and other native calls do not, switches keep their order,
  removing the account stops the sync, signing in again works right after it, and every call is
  answered exactly once. It also covers the calls for address books.
- `NextcloudSyncTest` covers discovery (a task list is left out), the first download with an
  all-day event and a weekly event with a moved instance, a repeated sync without duplicates,
  changes and deletions on the server, an event deleted and made again on the server between two
  syncs, a sync token the server rejects, switching a calendar off
  and on, a calendar removed on the server, and a rejected app password. For the way back it
  inserts, changes and deletes events as a calendar app does, and checks the upload, an upload
  whose answer was lost, a conflict with its copy (and no second copy on the next sync), a deletion
  of an event changed on the server, and a change to an event deleted on the server. For
  Sanctum's own calendar it writes through `DeviceEvents`: a new event, one date of a weekly series
  changed and one cancelled (an exception and an `EXDATE` on the server), the series renamed with
  its dates kept and then deleted, and no write to a read-only calendar. For its editor: location,
  rule and reminder of a new series, one date with its own place and reminder, the series moved
  with that date into another calendar, and the series made a single event.
- `ContactsSyncTest` covers the address books: discovery with the two that are off, the first download
  with a photo and a group, a repeated sync without duplicates, a contact changed, deleted, and made
  again on the server, a sync token the server rejects, changes made on the phone against the
  read-only marks, favourites and ringtones, an address book renamed, switched off and on and removed on the server, a Sanctum
  account removed with its address books, and that the calendars and the other contacts on the device
  stay as they are.

## Living with DAVx5 during the switch

The calendars of a Sanctum account should no longer be synced by DAVx5 on the same phone; otherwise
every event appears twice in the phone's calendar app. Sanctum cannot see what DAVx5 syncs, so it
says this where it asks for calendar access and in the sync settings. Since 3d every account
syncs without being switched on, so whoever used DAVx5 for the same accounts switches it off there
when updating. Contacts are different: they stay off until they are allowed in the sync settings, where
Sanctum says the same about DAVx5. Favourites and ringtones set with DAVx5's contacts carry over if
Sanctum has synced the address book before it is switched off in DAVx5, as long as Android shows both as
one person.
