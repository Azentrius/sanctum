# Changelog

## Unreleased

- On Android, Sanctum can put the address books of its accounts into the Android contacts, so the phone
  app and other apps know the names. They stay off until you allow it in the sync settings, now
  called "Calendars and contacts" in the settings menu.
  - Your own and shared address books sync, with photos and with the categories as groups, and each can
    be left out. "Accounts" and "Recently contacted", which Nextcloud makes by itself, are listed but
    off.
  - For now contacts only come from the server. What another app changes or deletes there is undone by the
    next sync. Favourites and ringtones are only on the phone and stay.
  - A photo that a contact only links to is not loaded, because the link may come from someone else.
  - In the Android settings, each address book shows as an account of its own next to the one of Sanctum.
  - If DAVx5 already syncs these address books, switch them off there, or every contact shows twice.

## 0.9.1 – 2026-12-28

Sanctum works with a screen reader, tasks can get a due date, and a server that does not answer no
longer holds up the app. This also fixes what stood out in 0.9.0 on a phone.

- The settings button on the tasks page opens the settings menu. It opened behind the page, so nothing
  seemed to happen.
- The choices in events and tasks, such as calendar, repetition or priority, show "Cancel" in the
  language of the app.
- The buttons of the task lists above the tasks keep their full name. With several lists they were
  squeezed and cut off.
- A task without a due date can get one, and a due date can be removed again. The field had no button
  before. The day counts, without a time; a task that was due at a certain time keeps that time.
- An all-day event shows only the day of its start, without a time next to it.
- Ticking off a task shows a short message with its title, as the task leaves the list right away.
- The settings menu shows the state of the app lock and of the screenshot protection below the entry.
  Next to it, the entry was cut off.
- On phones with Android 17, Sanctum asks for access when your Nextcloud is in your home network.
  Android keeps apps out of the local network otherwise, and its question speaks of nearby devices.
  Without the access, the calendar sync says why it stops, and its settings offer to allow it.
- A server that does not answer no longer holds up the whole app. Everything that needs the phone, such
  as opening the calendar or saving a setting, waited up to 30 seconds for it, and so did the tasks
  of other accounts. The same goes for switching a calendar or removing an account during a calendar
  sync; removing an account now stops its sync.
- The round button and the end of long pages no longer lie under the navigation bar of the phone.
- The app passwords move to a new store on the first start. Going back to 0.9.0 after that needs a
  new sign-in.
- With a screen reader such as TalkBack:
  - A task can be ticked off. Its checkbox and the button that opens it are two separate controls.
  - Events in the month, week and day view are one stop each, with title, day, time and calendar,
    and the days of the month say their whole date.
  - The buttons that show or hide a calendar or a task list say whether they are on.
  - Date and time fields say what they are for, such as start or end, and the date picker says which
    day is chosen.
  - A new page starts on its title, so it says which page it is.
  - The button for a new event is called "New event", and the entries of the settings menu say
    whether the app lock is on.
  - The back button and the date and time pickers speak the language of the app.
  - After a task is ticked off, the focus goes on to the next one instead of the top of the page.
  - Choices such as list, priority or status are found by touching them, not only by swiping.
  - The settings menu starts on its title, and closing it leads back to the settings button.
  - The arrows above the calendar are plain buttons, and the language and appearance pages say which
    option is chosen.
- The libraries were updated: Capacitor is on version 9, Ionic on 9.1, and the app targets Android 17.
  No security advisory is open for the packages that ship in the app; the open ones concern build and
  test tools only.

## 0.9.0 – 2026-12-28

On Android, Sanctum syncs the calendars of its accounts with the Android calendar itself, without a
separate sync app, and it shows the tasks again, next to the calendar. It also follows the Azentrius
design system, has its new icon and brings the security fixes of its libraries.

- On Android, Sanctum keeps the calendars of all its accounts in the Android calendar and syncs
  them in the background, also while Sanctum is closed: every calendar app and widget on the phone
  shows them, and changes made there, also offline, go to Nextcloud. Sanctum's own calendar shows
  and changes the same events, so it works offline too. The background sync runs every 15 minutes,
  hourly, every 4 hours or only on request; single calendars can be left out in "Calendar sync" in
  the settings.
- An event made, changed or deleted in Sanctum goes to Nextcloud right away. For a change made in
  another calendar app, Android decides when, which can take a few minutes.
- If an event was changed on the phone and on the server at the same time, the server's version
  applies, and the phone's stays in the calendar as a copy with "(copy)" after its title.
- The event editor sets the location, the repetition (every day, every weekday, week, month or
  year, ending never, on a date or after a number of times) and several reminders, and moves an
  event, also a whole series, to another calendar. Calendars that are read-only on the server stay
  read-only.
- On Android the phone's calendar app reminds of the events; Sanctum no longer schedules reminders
  of its own for them, so none comes twice.
- Every app with calendar access can read these events, as with DAVx5. If DAVx5 already syncs the
  same accounts, switch it off there, or every event appears twice.
- The tasks of all accounts are back: the task lists of every account, with subtasks, due dates,
  priorities and completion, created, changed and deleted in Sanctum and synced with Nextcloud
  (CalDAV). The tasks are opened from the button next to the calendar's title, and back leads to the
  calendar, which stays the start screen.
- The tasks sync while Sanctum is open, when it comes back to the foreground and on a pull to
  refresh, as before 0.8.0. A sync in the background and reminders for due tasks come next.
- Screen readers get the names of the fields, switches and add buttons in the sign-in, events and
  tasks and of the checkboxes in the task list, and they know which language Sanctum is set to. They
  only got the placeholder or no name at all.
- Colours, type and controls come from the design system: its dark and light themes, DM Sans, pill
  buttons, flat cards and lists, tabs with a line under the selected one, no ripple on touch. The
  calendar views use the same colours.
- New app icon: a gold shield on ink with the dot of the word mark as the light inside. The start
  screen is ink with the icon, the notification icon is the white shield.
- The sign-in and lock screens show the name as "Sanctum." with the dot in the signature colour.
- The README and the roadmap describe Sanctum as what it is meant to become: Nextcloud on Android in
  one app, starting with the calendar.
- Security updates: Capacitor 8.6 no longer lets remote content load at the app's own origin through
  its proxy path ([GHSA-rvm3-566m-v7fv](https://github.com/advisories/GHSA-rvm3-566m-v7fv)), and
  Angular 21.2.25 fixes the cross-site scripting through event-handler attributes in translated
  templates ([GHSA-jj27-h5hq-8x99](https://github.com/advisories/GHSA-jj27-h5hq-8x99)). The
  Capacitor plugins and the other libraries were updated as well, and Ionic is on version 9.
- The web part is built with Angular's application builder (esbuild) instead of webpack, and
  packages nothing used any more are gone: old fonts, test reporters, lint plugins and an icon
  generator. No security advisory is open for the packages that ship in the app; the open ones
  concern build and test tools only.

## 0.8.0 – 2026-10-31

Sanctum shows only the calendar for now, and an account no longer disappears when its server
rejects the app password.

- The calendar is the start screen. Tasks, files, Talk, notes, contacts, the dashboard and the
  search are hidden, together with their background syncs, push registration and birthday
  reminders.
- When the server answers "401 Unauthorized", the account stays with its data and is marked
  "Sign in again" in the account settings instead of being removed. Until then it is not synced.
- Signing in again to an account that exists already updates it instead of adding it twice; the
  previous app password is revoked on the server.
- Removing the last account no longer tries to remove it twice.

## 0.7.1 – 2026-10-31

Sanctum is open source under the GNU GPL 3.0 or later, in a new public repository.

- Rejected CalDAV and CardDAV writes now show an error instead of passing as saved.
- Crash reports are no longer sent.
- The Android version comes from `package.json`, so debug builds show the right version too.
- Earlier versions were developed in a private repository; their history is not part of this one.
