// SPDX-License-Identifier: GPL-3.0-or-later
import type { SyncStatus } from '../../core/caldav/sync.service';

/** What screen readers say in the calendar and the task list. */
export interface Speech {
  /** Locale for dates and times, such as `de-DE`. */
  locale: string;
  translate: (key: string, params?: Record<string, string>) => string;
}

/** The parts of a FullCalendar event that its name needs. */
export interface NamedEvent {
  title: string;
  start: Date | null;
  /** For all-day events the day after the last one. */
  end: Date | null;
  allDay: boolean;
}

const DAY: Intl.DateTimeFormatOptions = { weekday: 'long', day: 'numeric', month: 'long' };
const TIME: Intl.DateTimeFormatOptions = { hour: '2-digit', minute: '2-digit' };

export function dayName(day: Date, isToday: boolean, speech: Speech): string {
  const name = day.toLocaleDateString(speech.locale, DAY);
  return isToday ? `${name}, ${speech.translate('DATETIME.TODAY')}` : name;
}

/**
 * One name for an event in the month, week and day view, where only its place says the day:
 * "Dentist, Monday 28 December, 14:00 to 15:00, calendar Personal".
 */
export function eventName(event: NamedEvent, calendarName: string | undefined, speech: Speech): string {
  return [
    event.title,
    ...eventTime(event, speech),
    ...(calendarName ? [speech.translate('CALENDAR.EVENT_IN', { calendar: calendarName })] : []),
  ].join(', ');
}

function eventTime({ start, end, allDay }: NamedEvent, speech: Speech): string[] {
  if (!start) {
    return [];
  }
  const day = (date: Date) => date.toLocaleDateString(speech.locale, DAY);
  const time = (date: Date) => date.toLocaleTimeString(speech.locale, TIME);
  const span = (from: string, to: string) => speech.translate('CALENDAR.EVENT_SPAN', { from, to });

  if (allDay) {
    const last = end ? new Date(end.getFullYear(), end.getMonth(), end.getDate() - 1) : start;
    const days = last > start && day(last) !== day(start) ? span(day(start), day(last)) : day(start);
    return [days, speech.translate('EVENT.FIELD_ALL_DAY')];
  }
  if (!end || end <= start) {
    return [day(start), time(start)];
  }
  if (start.toDateString() === end.toDateString()) {
    return [day(start), span(time(start), time(end))];
  }
  return [span(`${day(start)}, ${time(start)}`, `${day(end)}, ${time(end)}`)];
}

/**
 * The name of a chip that shows or hides a calendar or task list. The sync mark on it is a
 * character that would be read out as such; only a sync that runs or failed is worth saying.
 */
export function chipName(name: string, status: SyncStatus | undefined, speech: Speech): string {
  if (status?.isSyncing) {
    return `${name}, ${speech.translate('COMMON.SYNCING')}`;
  }
  return status?.error ? `${name}, ${speech.translate('CALENDAR.SYNC_FAILED')}` : name;
}

export function taskName(title: string, due: Date | undefined, speech: Speech): string {
  return due
    ? speech.translate('TASKS.TASK_DUE', { title, due: due.toLocaleDateString(speech.locale, DAY) })
    : title;
}
