// SPDX-License-Identifier: GPL-3.0-or-later
import { NgZone } from '@angular/core';

export type IonicElement = HTMLElement & { componentOnReady?: () => Promise<unknown> };

/**
 * Keeps names inside the shadow root of an Ionic component up to date: calls `write` once the
 * component is ready and after every change in there or in the text passed to it, so also when Ionic
 * renders its own text again. `write` must leave a name alone that is right already, or it would
 * call itself forever.
 *
 * Returns a function that stops it.
 */
export function keepShadowNames(
  el: IonicElement,
  zone: NgZone,
  write: (root: ShadowRoot) => void,
): () => void {
  let observer: MutationObserver | undefined;
  let stopped = false;

  void Promise.resolve(el.componentOnReady?.()).then(() => {
    const root = el.shadowRoot;
    if (!root || stopped) {
      return;
    }
    write(root);
    zone.runOutsideAngular(() => {
      observer = new MutationObserver(() => write(root));
      observer.observe(root, {
        subtree: true,
        childList: true,
        characterData: true,
        attributeFilter: ['aria-label', 'aria-selected'],
      });
      // Text passed in from outside
      observer.observe(el, { subtree: true, childList: true, characterData: true });
    });
  });

  return () => {
    stopped = true;
    observer?.disconnect();
  };
}

/** The name each element was given last. */
const givenNames = new WeakMap<Element, string>();

/**
 * Sets `aria-label` only if it changes. An `ion-button` passes its name on to the button inside it and
 * leaves an empty one behind. That is no change: writing the name again would empty it again, and with
 * an observer on both sides this never ends and freezes the app.
 */
export function setName(el: Element, name: string): void {
  const current = el.getAttribute('aria-label');
  if (current === name || (current === '' && givenNames.get(el) === name)) {
    return;
  }
  givenNames.set(el, name);
  el.setAttribute('aria-label', name);
}
