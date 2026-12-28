// SPDX-License-Identifier: GPL-3.0-or-later

/** Everything behind sign-in and app lock: the start screen with its pages, and the modules next to it. */
const AREAS_WITH_MENU = ['/tabs', '/tasks', '/contacts', '/notes'];

/** Whether the settings menu can be opened at this url: not on the sign-in, lock and error screens. */
export function isSettingsMenuAvailable(url: string): boolean {
  const path = url.split(/[?#]/)[0];
  return AREAS_WITH_MENU.some((area) => path === area || path.startsWith(`${area}/`));
}
