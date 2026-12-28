// SPDX-License-Identifier: GPL-3.0-or-later

/**
 * Made-up data for the browser test: one account on a server that cannot exist, with calendars,
 * events, task lists and tasks. The clock of the page stands still at `NOW`, so the test sees the same
 * days on every run.
 */

/** A Wednesday. */
export const NOW = new Date('2026-05-13T10:00:00+02:00');

const ACCOUNT = 'acc-1';
const SERVER = 'https://example.invalid';

const at = (day, time) => Date.parse(`2026-05-${day}T${time}:00+02:00`);
/** All-day events begin and end at midnight UTC, see `DeviceEvent` in sanctum-sync.plugin.ts. */
const midnight = (day) => Date.UTC(2026, 4, day);

const calendars = [
  { id: 1, name: 'Home', color: '#C0392B', readOnly: false },
  { id: 2, name: 'Work and projects', color: '#2980B9', readOnly: false },
  { id: 3, name: 'Public holidays', color: '#16A085', readOnly: true },
].map((calendar) => ({ ...calendar, accountId: ACCOUNT, url: `${SERVER}/calendars/${calendar.id}/` }));

const single = (event) => ({ allDay: false, timeZone: 'Europe/Berlin', reminders: [], ...event });

/** One date of a series that ends on 24 June. */
const meeting = (day) =>
  single({
    eventId: 2,
    seriesId: 2,
    calendarId: 2,
    title: 'Team meeting',
    begin: at(day, '09:00'),
    end: at(day, '09:30'),
    rrule: 'FREQ=WEEKLY;UNTIL=20260624T215959Z',
    reminders: [15],
  });

const events = [
  single({
    eventId: 1,
    calendarId: 1,
    title: 'Dentist',
    location: '1 Main Street',
    begin: at(13, '14:00'),
    end: at(13, '15:00'),
    reminders: [30],
  }),
  meeting(14),
  meeting(21),
  meeting(28),
  single({
    eventId: 3,
    calendarId: 2,
    title: 'Trade fair with a title that is much longer than the screen of a small phone is wide',
    begin: midnight(12),
    end: midnight(16),
    allDay: true,
  }),
  single({
    eventId: 4,
    calendarId: 3,
    title: 'Ascension Day',
    begin: midnight(14),
    end: midnight(15),
    allDay: true,
  }),
];

const overview = {
  intervalMinutes: 60,
  permission: true,
  localNetworkBlocked: false,
  contactsAccess: 'granted',
  accounts: [
    {
      accountId: ACCOUNT,
      name: 'sample@example.invalid',
      running: false,
      lastSync: { finishedAt: NOW.getTime() - 600_000, result: 'ok', changes: 3, conflicts: 1 },
      calendars: calendars.map(({ id, name, color, readOnly }) => ({
        id,
        name,
        color,
        readOnly,
        syncEnabled: true,
      })),
      addressBooks: [{ url: `${SERVER}/contacts/1/`, name: 'Contacts', syncEnabled: true }],
    },
  ],
};

const lists = [
  { id: 'shopping', displayName: 'Shopping for the week', color: '#16A085' },
  { id: 'garden', displayName: 'House and garden', color: '#8E44AD' },
  { id: 'holidays', displayName: 'Holiday plans', color: '#D35400' },
].map((list) => ({
  ...list,
  accountId: ACCOUNT,
  url: `${SERVER}/lists/${list.id}/`,
  enabled: true,
  supportedComponents: ['VTODO'],
  readOnly: false,
}));

const tasks = [
  { id: 't1', listId: 'shopping', title: 'Buy milk', due: new Date(at(15, '12:00')).toISOString() },
  { id: 't2', listId: 'shopping', title: 'Bread' },
  { id: 't3', listId: 'garden', title: 'Cut the hedge' },
  {
    id: 't4',
    listId: 'garden',
    title: 'Sharpen the shears, a subtask with a title that needs more than one line on a phone',
    parentUid: 't3',
  },
].map((task) => ({
  ...task,
  uid: task.id,
  accountId: ACCOUNT,
  url: `${SERVER}/lists/${task.listId}/${task.id}.ics`,
  completed: false,
}));

/** What the phone knows when the app starts, see `phone()`. */
export function sampleData(lang) {
  const account = {
    id: ACCOUNT,
    serverUrl: SERVER,
    username: 'sample',
    displayName: 'Sample Person',
    color: '#0082C9',
    isActive: true,
    sortOrder: 0,
    addedAt: 1,
  };
  return {
    preferences: {
      accounts: JSON.stringify([account]),
      app_language: lang,
      'cache:schemaVersion': '2',
      [`account:displayNameRefreshed:${ACCOUNT}`]: NOW.toISOString(),
    },
    secrets: { [`cred:appPassword:${ACCOUNT}`]: 'made-up', 'cred:dbPassphrase': 'made-up' },
    cache: {
      [`db:calendars:${ACCOUNT}`]: lists,
      [`db:tasks:${ACCOUNT}`]: tasks,
      // Just synced, so the app does not ask the server for tasks when it starts
      [`db:sync:tasks:${ACCOUNT}`]: NOW.toISOString(),
    },
    calendars,
    events,
    overview,
    /** Native calls that fail, such as `DavHttp.request`, with the message of the error. */
    broken: {},
  };
}
