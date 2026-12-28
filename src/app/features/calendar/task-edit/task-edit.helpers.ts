// SPDX-License-Identifier: GPL-3.0-or-later

/**
 * When a task is due, for the day chosen in the form. The form has no field for the time: a task
 * that was due at a certain time keeps that time, any other is due on the day.
 */
export function dueOn(day: string | null | undefined, before?: Date): Date | undefined {
  if (!day) {
    return undefined;
  }
  // The picker adds the current time to a day; a date alone would be read as midnight UTC
  const [year, month, date] = day.slice(0, 10).split('-').map(Number);
  const due = new Date(year, month - 1, date);
  if (before) {
    due.setHours(
      before.getHours(),
      before.getMinutes(),
      before.getSeconds(),
      before.getMilliseconds(),
    );
  }
  return due;
}
