// SPDX-License-Identifier: GPL-3.0-or-later
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { focusControl, focusTitle } from './focus.util';

describe('moving the focus', () => {
  let host: HTMLElement;

  beforeEach(() => {
    host = document.createElement('div');
    document.body.appendChild(host);
  });

  afterEach(() => host.remove());

  it('reaches a title, which takes no focus by itself', () => {
    focusTitle(host);

    expect(document.activeElement).toBe(host);
    expect(host.getAttribute('tabindex')).toBe('-1');
  });

  it('does nothing without a title', () => {
    expect(() => focusTitle(null)).not.toThrow();
  });

  it('goes to the button inside an Ionic button', () => {
    const inner = document.createElement('button');
    host.attachShadow({ mode: 'open' }).appendChild(inner);

    focusControl(host);

    expect(host.shadowRoot?.activeElement).toBe(inner);
  });

  it('stays on a control that takes the focus itself', () => {
    host.tabIndex = 0;

    focusControl(host);

    expect(document.activeElement).toBe(host);
  });
});
