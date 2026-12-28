// SPDX-License-Identifier: GPL-3.0-or-later
import { Directive, ElementRef, NgZone, OnDestroy, OnInit, inject } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { Subscription } from 'rxjs';

import { IonicElement, keepShadowNames, setName } from './shadow-names.util';

/** The names Ionic gives the controls of `ion-datetime`: English only, without a property to set them. */
const IONIC_NAMES: Readonly<Record<string, string>> = {
  'Show year picker': 'DATETIME.SHOW_YEARS',
  'Hide year picker': 'DATETIME.HIDE_YEARS',
  'Select a date': 'DATETIME.DATE',
  'Select a day': 'DATETIME.DAY',
  'Select a month': 'DATETIME.MONTH',
  'Select a year': 'DATETIME.YEAR',
  'Select an hour': 'DATETIME.HOUR',
  'Select a minute': 'DATETIME.MINUTE',
  'Select a day period': 'DATETIME.DAY_PERIOD',
};

/** The arrows take their name off the element while they load, so they are found by their part. */
const ARROWS: Readonly<Record<string, string>> = {
  'previous-button': 'DATETIME.PREVIOUS_MONTH',
  'next-button': 'DATETIME.NEXT_MONTH',
};

/**
 * Names the controls in the shadow root of an `ion-datetime` in the language of the app, and says
 * which day is today and which one is chosen. Ionic marks the chosen day with `aria-selected`, which
 * screen readers ignore on a button.
 */
@Directive({
  selector: '[appDatetimeNames]',
  standalone: true,
})
export class DatetimeNamesDirective implements OnInit, OnDestroy {
  private readonly el = inject<ElementRef<IonicElement & { locale?: string }>>(ElementRef).nativeElement;
  private readonly zone = inject(NgZone);
  private readonly translate = inject(TranslateService);

  /** What a control is, for later: its own name no longer tells. */
  private readonly keys = new WeakMap<Element, string>();
  private stop?: () => void;
  private langChange?: Subscription;

  ngOnInit(): void {
    this.stop = keepShadowNames(this.el, this.zone, (root) => this.write(root));
    this.langChange = this.translate.onLangChange.subscribe(() => {
      if (this.el.shadowRoot) {
        this.write(this.el.shadowRoot);
      }
    });
  }

  ngOnDestroy(): void {
    this.stop?.();
    this.langChange?.unsubscribe();
  }

  private write(root: ShadowRoot): void {
    for (const control of Array.from(root.querySelectorAll('[aria-label]:not(.calendar-day)'))) {
      const key = IONIC_NAMES[control.getAttribute('aria-label') ?? ''] ?? this.keys.get(control);
      if (key) {
        this.keys.set(control, key);
        setName(control, this.nameOf(control, key));
      }
    }
    for (const [part, key] of Object.entries(ARROWS)) {
      const arrow = root.querySelector(`[part~="${part}"]`);
      if (arrow) {
        setName(arrow, this.translate.instant(key));
      }
    }
    this.nameDays(root);
  }

  private nameOf(control: Element, key: string): string {
    const name: string = this.translate.instant(key);
    // The button shows the month, which its name would hide
    const month = control.matches('.calendar-month-year-toggle') ? control.textContent?.trim() : '';
    return month ? `${month}, ${name}` : name;
  }

  private nameDays(root: ShadowRoot): void {
    const format = new Intl.DateTimeFormat(this.el.locale, {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
    });
    for (const button of Array.from(root.querySelectorAll<HTMLElement>('.calendar-day[data-day]'))) {
      const { day, month, year } = button.dataset;
      const parts = [format.format(new Date(Number(year), Number(month) - 1, Number(day)))];
      if (button.classList.contains('calendar-day-today')) {
        parts.push(this.translate.instant('DATETIME.TODAY'));
      }
      if (button.getAttribute('aria-selected') === 'true') {
        parts.push(this.translate.instant('DATETIME.SELECTED'));
      }
      setName(button, parts.join(', '));
    }
  }
}
