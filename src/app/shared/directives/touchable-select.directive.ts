// SPDX-License-Identifier: GPL-3.0-or-later
import { Directive, ElementRef, OnInit, inject } from '@angular/core';

import { IonicElement } from './shadow-names.util';

/**
 * Lets screen readers find an `ion-select` by touch. The button Ionic lays over the field is cut down
 * to nothing with `clip`, so exploring the screen with a finger finds no control there and says
 * nothing; only swiping from field to field reached it. The button stays invisible either way.
 */
@Directive({
  selector: '[appTouchableSelect]',
  standalone: true,
})
export class TouchableSelectDirective implements OnInit {
  private readonly el = inject<ElementRef<IonicElement>>(ElementRef).nativeElement;

  ngOnInit(): void {
    void Promise.resolve(this.el.componentOnReady?.()).then(() => {
      const button = this.el.shadowRoot?.querySelector('button');
      if (button) {
        button.style.clip = 'auto';
      }
    });
  }
}
