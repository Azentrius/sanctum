// SPDX-License-Identifier: GPL-3.0-or-later
import { ENABLED_MODULES, startRoute } from './core/modules/app-modules';

/** Navigation roots where a hardware back press should exit the app. */
const HARDWARE_BACK_EXIT_ROUTES = new Set([
  startRoute(ENABLED_MODULES),
  '/tabs/home',
  '/app-lock',
  '/login',
  '/storage-unavailable',
  '/secure-state-recovery',
  '/cert-pin-mismatch',
]);

/** Whether a hardware back press at this url should exit the app (root reached). */
export function isHardwareBackExitRoute(url: string): boolean {
  const path = url.split('?')[0].split('#')[0];
  return HARDWARE_BACK_EXIT_ROUTES.has(path);
}

/** Whether the app should redirect to the lock screen after resume. */
export function shouldNavigateToAppLock(
  url: string,
  locked: boolean,
  lockEnabled: boolean,
): boolean {
  if (!lockEnabled || !locked) {
    return false;
  }
  if (url.startsWith('/app-lock') || url.startsWith('/login')) {
    return false;
  }
  return true;
}

/** Set by Ionic on the control that had the focus when its page was left, never taken off again. */
const LAST_FOCUS = 'ion-last-focus';

/**
 * Takes Ionic's mark off the other controls of a page once one gets the focus. On the way back to
 * the page Ionic goes to the first mark it finds, which would be any control used there before.
 */
export function forgetEarlierFocus(focused: EventTarget | null): void {
  if (!(focused instanceof Element)) {
    return;
  }
  // The settings menu and dialogs are directly in the app, the marks of the pages are not theirs
  const page = focused.closest('.ion-page:not(ion-app)');
  for (const marked of Array.from(page?.querySelectorAll(`[${LAST_FOCUS}]`) ?? [])) {
    if (marked !== focused) {
      marked.removeAttribute(LAST_FOCUS);
    }
  }
}
