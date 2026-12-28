// SPDX-License-Identifier: GPL-3.0-or-later
import { beforeEach, describe, expect, it } from 'vitest';

import { forgetEarlierFocus, isHardwareBackExitRoute, shouldNavigateToAppLock } from './app.helpers';

describe('isHardwareBackExitRoute', () => {
  it('exits at navigation roots', () => {
    expect(isHardwareBackExitRoute('/tabs/calendar')).toBe(true);
    expect(isHardwareBackExitRoute('/tabs/home')).toBe(true);
    expect(isHardwareBackExitRoute('/app-lock')).toBe(true);
    expect(isHardwareBackExitRoute('/login')).toBe(true);
    expect(isHardwareBackExitRoute('/storage-unavailable')).toBe(true);
    expect(isHardwareBackExitRoute('/secure-state-recovery')).toBe(true);
    expect(isHardwareBackExitRoute('/cert-pin-mismatch')).toBe(true);
  });

  it('defers (pops) on spokes and detail pages', () => {
    expect(isHardwareBackExitRoute('/tabs/calendar/event/new')).toBe(false);
    expect(isHardwareBackExitRoute('/tabs/files')).toBe(false);
    expect(isHardwareBackExitRoute('/tabs/talk')).toBe(false);
    expect(isHardwareBackExitRoute('/tasks')).toBe(false);
    expect(isHardwareBackExitRoute('/contacts')).toBe(false);
    expect(isHardwareBackExitRoute('/tabs/talk/room/acc/token')).toBe(false);
  });

  it('ignores query and fragment when matching', () => {
    expect(isHardwareBackExitRoute('/tabs/home?foo=1')).toBe(true);
    expect(isHardwareBackExitRoute('/tabs/home#section')).toBe(true);
  });
});

describe('shouldNavigateToAppLock', () => {
  it('redirects only when lock is enabled and the user is locked', () => {
    expect(shouldNavigateToAppLock('/tabs/home', true, true)).toBe(true);
    expect(shouldNavigateToAppLock('/tabs/home', false, true)).toBe(false);
    expect(shouldNavigateToAppLock('/tabs/home', true, false)).toBe(false);
  });

  it('skips redirect on login and app-lock routes', () => {
    expect(shouldNavigateToAppLock('/login', true, true)).toBe(false);
    expect(shouldNavigateToAppLock('/app-lock', true, true)).toBe(false);
  });
});

describe('forgetEarlierFocus', () => {
  const root = document.createElement('div');
  const get = (id: string) => root.querySelector(`#${id}`)!;
  const marked = () => Array.from(root.querySelectorAll('[ion-last-focus]')).map((el) => el.id);

  beforeEach(() => {
    root.innerHTML = `
      <ion-app class="ion-page">
        <div class="ion-page"><button id="other-page" ion-last-focus="true"></button></div>
        <div class="ion-page">
          <button id="earlier" ion-last-focus="true"></button>
          <button id="now" ion-last-focus="true"></button>
        </div>
        <ion-menu><button id="menu"></button></ion-menu>
      </ion-app>`;
  });

  it('keeps the mark of the focused control and of other pages', () => {
    forgetEarlierFocus(get('now'));

    expect(marked()).toEqual(['other-page', 'now']);
  });

  it('leaves the pages alone when the focus goes to the settings menu', () => {
    forgetEarlierFocus(get('menu'));
    forgetEarlierFocus(null);

    expect(marked()).toEqual(['other-page', 'earlier', 'now']);
  });
});
