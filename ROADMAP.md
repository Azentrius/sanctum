# Roadmap

Sanctum is meant to bring Nextcloud to Android in one app. It starts with the calendars of several
accounts, in the app and in the Android calendar, kept in sync in the background without a separate
sync app, and with their tasks. The other modules (files, Talk, notes, the contacts screens) are
hidden until this works well and then come back one by one.

## 1. Focus on the calendar (done in 0.8.0)

- One place decides which modules are visible; tasks, files, Talk, notes, contacts, the dashboard
  and the search are hidden, together with their background syncs, push registration and reminders.
- The calendar is the start screen; the settings keep accounts, appearance and security.
- A server answer "401 Unauthorized" no longer removes the account. The account is marked "sign in
  again" and keeps its data; signing in again with the same server and user updates it.
- The same account cannot be added twice.

## 2. Azentrius design and app icon (done in 0.9.0)

- The app follows the Azentrius design system: its dark and light colour themes, DM Sans, its
  buttons, lists and dialogs, also in the calendar views.
- A new app icon: the shield of the earlier icon, gold on ink, with the dot of the word mark as the
  light inside; the start screen in ink and the notification icon follow it.

## 3. Sync with Android (calendars done in 0.9.0, contacts in progress)

A native sync for Android, in stages; each stage is checked on a real device before the next one.
The architecture, the stages and their checks are in [docs/native-sync.md](docs/native-sync.md).

- **Foundation:** Kotlin in the Android app; one Android account per Nextcloud account; app
  passwords and certificate pins available to the sync without the app being open.
- **Server to device:** the selected calendars of all accounts appear in the Android calendar
  (CalendarContract), including recurring events and their exceptions, all-day events and reminders.
  Changes are fetched with WebDAV sync (`sync-collection`), not limited to a time window, by
  WorkManager in the background and on request.
- **Device to server:** changes from any calendar app, also made offline, are uploaded with
  `If-Match` and `If-None-Match`. A conflict keeps both versions: the server's applies, the
  device's stays as a copy marked "(copy)", and the user deletes the one not wanted.
- **The app on the same data:** on Android, Sanctum's own calendar view and editor read and write
  the Android calendar, so there is one copy of the data, and every account syncs. The phone's
  calendar app reminds of the events. The editor sets location, repetition and reminders, moves
  events between calendars and leaves read-only calendars alone.
- **Contacts:** the address books of all accounts in the Android contacts, the same way, in two
  parts: first from the server to the device, read-only there, then the changes made on the device.

The mapping between iCalendar or vCard and Android builds on DAVx5's open source
libraries, which are also licensed under the GPL 3.0.

## 4. Tasks in Sanctum (shown again since 0.9.0)

The tasks stay in Sanctum: there is no sync with Android task apps (see below).

- **Shown again:** the task lists of all accounts, with subtasks, due dates, priorities and
  completion, synced with Nextcloud while the app is open. The calendar leads to them.
- **Background sync:** a WorkManager job keeps the tasks current while Sanctum is closed, the same
  way as the calendars, and keeps them encrypted on the device.
- **Reminders:** Sanctum reminds of due tasks itself, because no other app on the phone knows them.

## 5. Push notifications from Nextcloud

- Notifications of the Nextcloud servers (invitations, shared calendars, assigned tasks) arrive
  through UnifiedPush and the Web Push of Nextcloud's notifications app (Nextcloud 34 and later),
  without Google services, so also in the `foss` build.
- Every kind of notification is shown, not only Talk.

## After that

- The hidden modules come back one by one, each in the same design and with the same accounts.

## Not planned for now

- iOS builds (iOS syncs CalDAV and CardDAV accounts by itself).
- A tasks sync with Android task apps.
