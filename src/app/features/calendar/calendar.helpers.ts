// SPDX-License-Identifier: GPL-3.0-or-later
import { EventInput } from '@fullcalendar/core';
import deLocale from '@fullcalendar/core/locales/de';
import enLocale from '@fullcalendar/core/locales/en-gb';
import type { LocaleInput } from '@fullcalendar/core';

import { AccountCalendar, CalendarEvent } from '../../core/accounts/account.model';
import { SyncStatus } from '../../core/caldav/sync.service';
import { Speech, eventName } from './calendar-names.helpers';

export function getBufferedRangeStart(date: Date): Date {
  const start = new Date(date);
  start.setMonth(start.getMonth() - 1);
  return start;
}

export function getBufferedRangeEnd(date: Date): Date {
  const end = new Date(date);
  end.setMonth(end.getMonth() + 1);
  return end;
}

export function mapEventsToFullCalendar(
  events: CalendarEvent[],
  calendars: AccountCalendar[],
  speech: Speech,
): EventInput[] {
  return events.map((event) => {
    const calendar = calendars.find((item) => item.id === event.calendarId);
    const title = event.title || speech.translate('EVENT.NO_TITLE');
    const spokenName = eventName({ ...event, title }, calendar?.displayName, speech);
    return {
      // FullCalendar keeps the element of an event as long as its id stays the same, and
      // `eventDidMount` names it only once. So an event with a new name has to be a new one.
      id: `${event.id} ${spokenName}`,
      title,
      start: event.start.toISOString(),
      end: event.end?.toISOString(),
      allDay: event.allDay,
      backgroundColor: calendar?.color ?? '#0082c9',
      borderColor: calendar?.color ?? '#0082c9',
      extendedProps: {
        eventId: event.id,
        calendarId: event.calendarId,
        spokenName,
        description: event.description,
      },
    };
  });
}

export function syncStatusIcon(status: SyncStatus | undefined): string {
  if (!status) {
    return '';
  }
  if (status.isSyncing) {
    return '↻';
  }
  if (status.error) {
    return '✕';
  }
  if (status.lastSync) {
    return '✓';
  }
  return '';
}

export function resolveFullCalendarLocale(lang: string): LocaleInput {
  return lang === 'de' ? deLocale : enLocale;
}
