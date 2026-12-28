// SPDX-License-Identifier: GPL-3.0-or-later
import { CUSTOM_ELEMENTS_SCHEMA, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';

import { DatetimeButtonLabelDirective } from './datetime-button-label.directive';
import { DatetimeNamesDirective } from './datetime-names.directive';

@Component({
  standalone: true,
  imports: [DatetimeButtonLabelDirective, DatetimeNamesDirective],
  schemas: [CUSTOM_ELEMENTS_SCHEMA],
  template: `
    <fake-datetime-button [appDatetimeButtonLabel]="label()">
      @if (empty()) {
        <span slot="date-target">Nicht gesetzt</span>
      }
    </fake-datetime-button>
    <fake-datetime appDatetimeNames></fake-datetime>
  `,
})
class HostComponent {
  readonly label = signal('Beginn');
  readonly empty = signal(false);
}

/** Stand-ins with what Ionic renders into the shadow roots, as far as the names go. */
class FakeDatetimeButton extends HTMLElement {
  constructor() {
    super();
    this.attachShadow({ mode: 'open' }).innerHTML =
      `<button id="date-button"><slot name="date-target">28. Dez. 2026</slot></button>` +
      `<button id="time-button">14:00</button>`;
  }
}

class FakeDatetime extends HTMLElement {
  readonly locale = 'de-DE';

  constructor() {
    super();
    this.attachShadow({ mode: 'open' }).innerHTML = `
      <button class="calendar-month-year-toggle" aria-label="Show year picker">Dezember 2026</button>
      <button part="navigation-button previous-button"></button>
      <button part="navigation-button next-button"></button>
      <button class="calendar-day calendar-day-today" data-day="28" data-month="12" data-year="2026"
        aria-label="Today, Monday, December 28" aria-selected="true">28</button>
      <button class="calendar-day" data-day="29" data-month="12" data-year="2026"
        aria-label="Tuesday, December 29">29</button>
      <div class="hours" aria-label="Select an hour"></div>`;
  }
}

describe('names of the date fields', () => {
  let fixture: ComponentFixture<HostComponent>;

  const inner = (host: string, selector: string): HTMLElement =>
    fixture.nativeElement.querySelector(host).shadowRoot.querySelector(selector);
  const nameOf = (host: string, selector: string) => inner(host, selector).getAttribute('aria-label');
  /** A macrotask, so that promises and mutation observers have run. */
  const settle = () => new Promise((resolve) => setTimeout(resolve));

  beforeAll(() => {
    customElements.define('fake-datetime-button', FakeDatetimeButton);
    customElements.define('fake-datetime', FakeDatetime);
  });

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideTranslateService()],
    }).compileComponents();
    const translate = TestBed.inject(TranslateService);
    translate.setTranslation('de', {
      DATETIME: {
        SHOW_YEARS: 'Monat und Jahr wählen',
        HIDE_YEARS: 'Auswahl schließen',
        PREVIOUS_MONTH: 'Voriger Monat',
        NEXT_MONTH: 'Nächster Monat',
        HOUR: 'Stunde',
        TODAY: 'heute',
        SELECTED: 'ausgewählt',
      },
    });
    translate.setTranslation('en', { DATETIME: { HOUR: 'Hour' } });
    translate.use('de');

    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    await settle();
  });

  describe('on the buttons', () => {
    it('says what the date and the time are for', () => {
      expect(nameOf('fake-datetime-button', '#date-button')).toBe('Beginn, 28. Dez. 2026');
      expect(nameOf('fake-datetime-button', '#time-button')).toBe('Beginn, 14:00');
    });

    it('follows a new value', async () => {
      inner('fake-datetime-button', '#time-button').firstChild!.nodeValue = '15:30';
      await settle();

      expect(nameOf('fake-datetime-button', '#time-button')).toBe('Beginn, 15:30');
    });

    it('says the text a field shows instead of a date', async () => {
      fixture.componentInstance.empty.set(true);
      fixture.detectChanges();
      await settle();

      expect(nameOf('fake-datetime-button', '#date-button')).toBe('Beginn, Nicht gesetzt');

      fixture.componentInstance.empty.set(false);
      fixture.detectChanges();
      await settle();

      expect(nameOf('fake-datetime-button', '#date-button')).toBe('Beginn, 28. Dez. 2026');
    });

    it('follows the app language', () => {
      fixture.componentInstance.label.set('Start');
      fixture.detectChanges();

      expect(nameOf('fake-datetime-button', '#time-button')).toBe('Start, 14:00');
    });
  });

  describe('in the picker', () => {
    it('names the controls in the language of the app', () => {
      expect(nameOf('fake-datetime', '.calendar-month-year-toggle')).toBe(
        'Dezember 2026, Monat und Jahr wählen',
      );
      expect(nameOf('fake-datetime', '[part~="previous-button"]')).toBe('Voriger Monat');
      expect(nameOf('fake-datetime', '[part~="next-button"]')).toBe('Nächster Monat');
      expect(nameOf('fake-datetime', '.hours')).toBe('Stunde');
    });

    it('says which day is today and which is chosen', async () => {
      expect(nameOf('fake-datetime', '[data-day="28"]')).toBe(
        'Montag, 28. Dezember, heute, ausgewählt',
      );
      expect(nameOf('fake-datetime', '[data-day="29"]')).toBe('Dienstag, 29. Dezember');

      inner('fake-datetime', '[data-day="28"]').setAttribute('aria-selected', 'false');
      inner('fake-datetime', '[data-day="29"]').setAttribute('aria-selected', 'true');
      await settle();

      expect(nameOf('fake-datetime', '[data-day="28"]')).toBe('Montag, 28. Dezember, heute');
      expect(nameOf('fake-datetime', '[data-day="29"]')).toBe('Dienstag, 29. Dezember, ausgewählt');
    });

    it('names a control again after Ionic has set its own text', async () => {
      inner('fake-datetime', '.calendar-month-year-toggle').setAttribute(
        'aria-label',
        'Hide year picker',
      );
      await settle();

      expect(nameOf('fake-datetime', '.calendar-month-year-toggle')).toBe(
        'Dezember 2026, Auswahl schließen',
      );
    });

    it('follows the app language', () => {
      TestBed.inject(TranslateService).use('en');

      expect(nameOf('fake-datetime', '.hours')).toBe('Hour');
    });
  });
});
