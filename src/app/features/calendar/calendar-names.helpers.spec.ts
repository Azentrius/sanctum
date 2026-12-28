// SPDX-License-Identifier: GPL-3.0-or-later
import { describe, expect, it } from 'vitest';

import type { SyncStatus } from '../../core/caldav/sync.service';
import de from '../../../assets/i18n/de.json';
import { NamedEvent, Speech, chipName, dayName, eventName, taskName } from './calendar-names.helpers';

/** The German texts themselves, as the order of the words is what counts here. */
const speech: Speech = {
  locale: 'de-DE',
  translate: (key, params = {}) => {
    const [section, name] = key.split('.');
    const text = (de as unknown as Record<string, Record<string, string>>)[section][name];
    return text.replace(/{{(\w+)}}/g, (_match, param: string) => params[param]);
  },
};

describe('eventName', () => {
  const event = (overrides: Partial<NamedEvent> = {}): NamedEvent => ({
    title: 'Zahnarzt',
    start: new Date(2026, 11, 28, 14, 0),
    end: new Date(2026, 11, 28, 15, 30),
    allDay: false,
    ...overrides,
  });

  it('says title, day, time and calendar', () => {
    expect(eventName(event(), 'Privat', speech)).toBe(
      'Zahnarzt, Montag, 28. Dezember, 14:00 bis 15:30, Kalender Privat',
    );
  });

  it('leaves out what is not known', () => {
    expect(eventName(event({ end: null }), undefined, speech)).toBe(
      'Zahnarzt, Montag, 28. Dezember, 14:00',
    );
    expect(eventName(event({ start: null }), undefined, speech)).toBe('Zahnarzt');
  });

  it('says one time for an event without a duration', () => {
    expect(eventName(event({ end: new Date(2026, 11, 28, 14, 0) }), undefined, speech)).toBe(
      'Zahnarzt, Montag, 28. Dezember, 14:00',
    );
  });

  it('says both days of an event that ends on another day', () => {
    expect(eventName(event({ end: new Date(2026, 11, 29, 1, 0) }), undefined, speech)).toBe(
      'Zahnarzt, Montag, 28. Dezember, 14:00 bis Dienstag, 29. Dezember, 01:00',
    );
  });

  it('says one day for an all-day event, with or without its end', () => {
    const allDay = { allDay: true, start: new Date(2026, 11, 28) };
    const spoken = 'Zahnarzt, Montag, 28. Dezember, Ganztägig';
    expect(eventName(event({ ...allDay, end: null }), undefined, speech)).toBe(spoken);
    expect(eventName(event({ ...allDay, end: new Date(2026, 11, 29) }), undefined, speech)).toBe(spoken);
  });

  it('ends an all-day event on its last day, not on the day after', () => {
    expect(
      eventName(
        event({ allDay: true, start: new Date(2026, 11, 30), end: new Date(2027, 0, 2) }),
        undefined,
        speech,
      ),
    ).toBe('Zahnarzt, Mittwoch, 30. Dezember bis Freitag, 1. Januar, Ganztägig');
  });
});

describe('dayName', () => {
  it('says the whole date, and which day is today', () => {
    const day = new Date(2026, 11, 28);
    expect(dayName(day, false, speech)).toBe('Montag, 28. Dezember');
    expect(dayName(day, true, speech)).toBe('Montag, 28. Dezember, heute');
  });
});

describe('chipName', () => {
  const status = (patch: Partial<SyncStatus> = {}): SyncStatus => ({
    accountId: 'acc-1',
    isSyncing: false,
    lastSync: new Date(),
    error: null,
    ...patch,
  });

  it('is the name alone while all is well', () => {
    expect(chipName('Privat', undefined, speech)).toBe('Privat');
    expect(chipName('Privat', status(), speech)).toBe('Privat');
  });

  it('adds a sync that runs or failed', () => {
    expect(chipName('Privat', status({ isSyncing: true }), speech)).toBe(
      `Privat, ${de.COMMON.SYNCING}`,
    );
    expect(chipName('Privat', status({ error: 'timeout' }), speech)).toBe(
      `Privat, ${de.CALENDAR.SYNC_FAILED}`,
    );
  });
});

describe('taskName', () => {
  it('adds the day a task is due', () => {
    expect(taskName('Einkaufen', undefined, speech)).toBe('Einkaufen');
    expect(taskName('Einkaufen', new Date(2026, 11, 28), speech)).toBe(
      'Einkaufen, fällig Montag, 28. Dezember',
    );
  });
});
