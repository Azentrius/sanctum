// SPDX-License-Identifier: GPL-3.0-or-later
import { defineCustomElement } from '@ionic/core/components/ion-button.js';

import { setName } from './shadow-names.util';

/**
 * With the real `ion-button`, as the month arrows of the date picker are: what it does with a name is
 * up to Ionic and has changed before. No observer here, so a mistake fails instead of never ending.
 */
describe('setName on an ion-button', () => {
  let button: HTMLElement;

  const nameInside = () => button.shadowRoot?.querySelector('button')?.getAttribute('aria-label');

  beforeAll(() => defineCustomElement());

  beforeEach(async () => {
    button = document.createElement('ion-button');
    button.setAttribute('aria-label', 'Previous month');
    document.body.append(button);
    await vi.waitFor(() => expect(nameInside()).toBe('Previous month'));
  });

  afterEach(() => button.remove());

  it('names the button inside', async () => {
    setName(button, 'Voriger Monat');

    await vi.waitFor(() => expect(nameInside()).toBe('Voriger Monat'));
  });

  it('does not write a name again that Ionic has passed on', async () => {
    setName(button, 'Voriger Monat');
    await vi.waitFor(() => expect(nameInside()).toBe('Voriger Monat'));
    const write = vi.spyOn(button, 'setAttribute');

    setName(button, 'Voriger Monat');

    expect(write).not.toHaveBeenCalled();
  });

  it('writes a new name, and the first one again after that', async () => {
    for (const name of ['Voriger Monat', 'Previous month', 'Voriger Monat']) {
      setName(button, name);
      await vi.waitFor(() => expect(nameInside()).toBe(name));
    }
  });
});
