// SPDX-License-Identifier: GPL-3.0-or-later

/** Puts the focus on a page title, where screen readers go on reading. */
export function focusTitle(title: HTMLElement | null | undefined): void {
  title?.setAttribute('tabindex', '-1');
  title?.focus({ preventScroll: true });
}

/** Focuses a control. An `ion-button` cannot take the focus itself, only the button inside it. */
export function focusControl(control: HTMLElement): void {
  const inner = control.shadowRoot?.querySelector<HTMLElement>('button, a');
  (inner ?? control).focus({ preventScroll: true });
}
