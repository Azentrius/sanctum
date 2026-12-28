// SPDX-License-Identifier: GPL-3.0-or-later
import { Directive, ElementRef, Input, NgZone, OnChanges, OnDestroy, OnInit, inject } from '@angular/core';

import { IonicElement, keepShadowNames, setName } from './shadow-names.util';

/**
 * Says what the date and time of an `ion-datetime-button` are for: "Start, 28 Dec 2026" instead of
 * the date alone. Ionic names the two buttons in the shadow root by their value only and has no
 * property for more.
 */
@Directive({
  selector: '[appDatetimeButtonLabel]',
  standalone: true,
})
export class DatetimeButtonLabelDirective implements OnInit, OnChanges, OnDestroy {
  /** The visible label of the field. */
  @Input({ required: true }) appDatetimeButtonLabel = '';

  private readonly el = inject<ElementRef<IonicElement>>(ElementRef).nativeElement;
  private readonly zone = inject(NgZone);
  private stop?: () => void;

  ngOnInit(): void {
    this.stop = keepShadowNames(this.el, this.zone, (root) => this.write(root));
  }

  ngOnChanges(): void {
    if (this.el.shadowRoot) {
      this.write(this.el.shadowRoot);
    }
  }

  ngOnDestroy(): void {
    this.stop?.();
  }

  private write(root: ShadowRoot): void {
    for (const button of Array.from(root.querySelectorAll('button'))) {
      // A field can pass its own text instead of the date, such as "Not set"
      const slot = button.querySelector('slot');
      const shown: Node[] = slot?.assignedNodes({ flatten: true }) ?? [button];
      const value = shown.map((node) => node.textContent ?? '').join('').trim();
      setName(button, `${this.appDatetimeButtonLabel}, ${value}`);
    }
  }
}
