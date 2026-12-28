// SPDX-License-Identifier: GPL-3.0-or-later
import { Directive, ElementRef, Input, OnInit, inject } from '@angular/core';

import { environment } from '../../../environments/environment';

type IonicElement = HTMLElement & {
  componentOnReady?: () => Promise<unknown>;
  /** `ion-input`, `ion-textarea` and `ion-searchbar` */
  getInputElement?: () => Promise<HTMLElement>;
};

/**
 * Sets `aria-label` on the control that takes the focus, safely for Ionic components.
 *
 * Binding `[attr.aria-label]` directly on an `ion-*` element can run while the
 * Stencil component is connected but not yet hydrated (`$lazyInstance$` is
 * undefined). Stencil then invokes the `onAriaChanged` watcher on the missing
 * instance and throws `Cannot read properties of undefined (reading
 * 'onAriaChanged')`. We defer the write until `componentOnReady()` resolves so
 * the watcher always has a live instance; non-Ionic elements are set directly.
 *
 * By then some components have already copied the aria attributes of the host to
 * their inner control, which they do only once. For those the label goes straight
 * to the inner control, see `focusedControl()`.
 *
 * Optional `appAiHint` appends `[[aihint:...]]` for Arbigent when
 * `environment.aiHints` is enabled (non-production builds only).
 */
@Directive({
  selector: '[appAriaLabel]',
  standalone: true,
})
export class AriaLabelDirective implements OnInit {
  private readonly el = inject<ElementRef<IonicElement>>(ElementRef);
  private value: string | null = null;
  private hint: string | null = null;
  /** Set as soon as the label can be written. */
  private control: HTMLElement | null = null;

  @Input() set appAriaLabel(value: string | null | undefined) {
    this.value = value ?? null;
    this.write();
  }

  @Input() set appAiHint(value: string | null | undefined) {
    this.hint = value ?? null;
    this.write();
  }

  ngOnInit(): void {
    const el = this.el.nativeElement;
    if (typeof el.componentOnReady === 'function') {
      void el
        .componentOnReady()
        .then(() => focusedControl(el))
        .then((control) => {
          this.control = control;
          this.write();
        });
    } else {
      this.control = el;
      this.write();
    }
  }

  private write(): void {
    if (!this.control) {
      return;
    }
    if (this.value == null) {
      this.control.removeAttribute('aria-label');
      return;
    }

    let label = this.value;
    if (environment.aiHints && this.hint) {
      label = `${label} [[aihint:${this.hint}]]`;
    }
    this.control.setAttribute('aria-label', label);
  }
}

/** Components that copy the label of their host only while they load: the CSS part to name instead. */
const NAMED_PARTS: Readonly<Record<string, string>> = {
  'ion-fab-button': 'native',
  'ion-back-button': 'native',
  'ion-modal': 'content',
};

/**
 * The element that needs the label once an Ionic component is ready.
 *
 * - `ion-input`, `ion-textarea`, `ion-searchbar`: the native field.
 * - `ion-fab-button`, `ion-back-button`: the native button in the shadow root.
 * - `ion-modal`: the element with the role `dialog` in the shadow root.
 * - Everything else: the host. `ion-button` passes later changes on, `ion-toggle`
 *   takes the focus itself, `ion-select` and `ion-item` name their inner button
 *   from their visible label and value.
 */
async function focusedControl(el: IonicElement): Promise<HTMLElement> {
  if (typeof el.getInputElement === 'function') {
    return el.getInputElement();
  }
  const part = NAMED_PARTS[el.localName];
  return (part && el.shadowRoot?.querySelector<HTMLElement>(`[part~="${part}"]`)) || el;
}
