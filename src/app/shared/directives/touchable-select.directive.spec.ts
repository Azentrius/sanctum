// SPDX-License-Identifier: GPL-3.0-or-later
import { CUSTOM_ELEMENTS_SCHEMA, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { TouchableSelectDirective } from './touchable-select.directive';

/** Stand-in for the shadow root of `ion-select`, with the button cut down like Ionic's. */
class FakeSelect extends HTMLElement {
  constructor() {
    super();
    this.attachShadow({ mode: 'open' }).innerHTML =
      '<label>Priority<button style="clip: rect(0 0 0 0)"></button></label>';
  }
}

@Component({
  standalone: true,
  imports: [TouchableSelectDirective],
  schemas: [CUSTOM_ELEMENTS_SCHEMA],
  template: '<fake-select appTouchableSelect></fake-select>',
})
class HostComponent {}

describe('TouchableSelectDirective', () => {
  it('gives the button of the select its full size back', async () => {
    if (!customElements.get('fake-select')) {
      customElements.define('fake-select', FakeSelect);
    }
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    await fixture.whenStable();

    const select: HTMLElement = fixture.nativeElement.querySelector('fake-select');
    expect(select.shadowRoot?.querySelector('button')?.style.clip).toBe('auto');
  });
});
