// SPDX-License-Identifier: GPL-3.0-or-later
import { describe, expect, it } from 'vitest';

import { isSettingsMenuAvailable } from './settings-menu.helpers';

describe('isSettingsMenuAvailable', () => {
  it.each([
    '/tabs/calendar',
    '/tabs/calendar/event/edit?id=1',
    '/tabs/settings/accounts',
    '/tasks',
    '/tasks?create=1',
    '/tasks/task/new',
    '/contacts',
    '/notes/12',
  ])('offers the menu on %s', (url) => {
    expect(isSettingsMenuAvailable(url)).toBe(true);
  });

  it.each([
    '/',
    '/login',
    '/login?returnUrl=/tabs/calendar',
    '/app-lock',
    '/app-lock#/tasks',
    '/storage-unavailable',
    '/secure-state-recovery',
    '/cert-pin-mismatch',
    '/tasksomething',
  ])('has no menu on %s', (url) => {
    expect(isSettingsMenuAvailable(url)).toBe(false);
  });
});
