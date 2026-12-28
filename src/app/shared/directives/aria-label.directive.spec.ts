// SPDX-License-Identifier: GPL-3.0-or-later
import { CUSTOM_ELEMENTS_SCHEMA, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AriaLabelDirective } from './aria-label.directive';

@Component({
  standalone: true,
  imports: [AriaLabelDirective],
  template: `<button [appAriaLabel]="label" [appAiHint]="hint">Go</button>`,
})
class HostComponent {
  label = 'Save';
  hint: string | null = 'Primary action';
}

/**
 * Stand-in for a lazy loaded Ionic component. While it loads, it moves the `aria-label` of the host
 * to its inner control, once and never again, like `inheritAriaAttributes()` in `componentWillLoad`.
 */
abstract class FakeIonicElement extends HTMLElement {
  finishLoading!: () => void;
  private readonly loaded = new Promise<void>((resolve) => (this.finishLoading = resolve)).then(() => {
    const control = this.render();
    const label = this.getAttribute('aria-label');
    if (control && label !== null) {
      control.setAttribute('aria-label', label);
      this.removeAttribute('aria-label');
    }
  });

  componentOnReady(): Promise<this> {
    return this.loaded.then(() => this);
  }

  /** Renders the inner control; `null` if the host takes the focus itself. */
  protected abstract render(): HTMLElement | null;
}

class FakeIonInput extends FakeIonicElement {
  getInputElement(): Promise<HTMLInputElement> {
    return Promise.resolve(this.querySelector('input')!);
  }

  protected render(): HTMLElement {
    return this.appendChild(document.createElement('input'));
  }
}

class FakeIonFabButton extends FakeIonicElement {
  protected render(): HTMLElement {
    const button = document.createElement('button');
    button.setAttribute('part', 'native');
    return this.attachShadow({ mode: 'open' }).appendChild(button);
  }
}

/** Names itself in English, whatever comes later. */
class FakeIonBackButton extends FakeIonFabButton {
  protected override render(): HTMLElement {
    const button = super.render();
    button.setAttribute('aria-label', 'back');
    return button;
  }
}

class FakeIonModal extends FakeIonicElement {
  protected render(): HTMLElement {
    const dialog = document.createElement('div');
    dialog.setAttribute('role', 'dialog');
    dialog.setAttribute('part', 'content');
    return this.attachShadow({ mode: 'open' }).appendChild(dialog);
  }
}

class FakeIonToggle extends FakeIonicElement {
  protected render(): null {
    this.setAttribute('role', 'switch');
    this.tabIndex = 0;
    return null;
  }
}

@Component({
  standalone: true,
  imports: [AriaLabelDirective],
  schemas: [CUSTOM_ELEMENTS_SCHEMA],
  template: `
    <ion-input [appAriaLabel]="label()"></ion-input>
    <ion-fab-button [appAriaLabel]="label()"></ion-fab-button>
    <ion-back-button [appAriaLabel]="label()"></ion-back-button>
    <ion-modal [appAriaLabel]="label()"></ion-modal>
    <ion-toggle [appAriaLabel]="label()"></ion-toggle>
  `,
})
class IonicHostComponent {
  readonly label = signal<string | null>('Nextcloud-Adresse');
}

describe('AriaLabelDirective', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HostComponent, IonicHostComponent],
    }).compileComponents();
  });

  it('sets aria-label with optional ai hint in non-production builds', () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.getAttribute('aria-label')).toContain('Save');
    expect(button.getAttribute('aria-label')).toContain('[[aihint:Primary action]]');
  });

  it('omits ai hints when appAiHint is null', () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.hint = null;
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.getAttribute('aria-label')).toBe('Save');
  });

  describe('on Ionic components', () => {
    const controls: Record<string, (host: HTMLElement) => HTMLElement | null | undefined> = {
      'ion-input': (host) => host.querySelector('input'),
      'ion-fab-button': (host) => host.shadowRoot?.querySelector('button'),
      'ion-back-button': (host) => host.shadowRoot?.querySelector('button'),
      'ion-modal': (host) => host.shadowRoot?.querySelector('[role="dialog"]'),
      'ion-toggle': (host) => host,
    };
    const names = Object.keys(controls);

    let fixture: ComponentFixture<IonicHostComponent>;

    const hostOf = (name: string) =>
      fixture.nativeElement.querySelector(name) as FakeIonicElement;
    const labelOf = (name: string) => controls[name](hostOf(name))?.getAttribute('aria-label');

    async function finishLoading(): Promise<void> {
      for (const name of names) {
        hostOf(name).finishLoading();
      }
      // A macrotask, so that every promise in between has settled.
      await new Promise((resolve) => setTimeout(resolve));
    }

    beforeAll(() => {
      customElements.define('ion-input', FakeIonInput);
      customElements.define('ion-fab-button', FakeIonFabButton);
      customElements.define('ion-back-button', FakeIonBackButton);
      customElements.define('ion-modal', FakeIonModal);
      customElements.define('ion-toggle', FakeIonToggle);
    });

    beforeEach(() => {
      fixture = TestBed.createComponent(IonicHostComponent);
      fixture.detectChanges();
    });

    it.each(names)('names the control of %s that takes the focus', async (name) => {
      await finishLoading();

      expect(labelOf(name)).toBe('Nextcloud-Adresse');
    });

    it.each(names)('follows the app language on %s', async (name) => {
      await finishLoading();
      fixture.componentInstance.label.set('Nextcloud address');
      fixture.detectChanges();

      expect(labelOf(name)).toBe('Nextcloud address');
    });

    it.each(names)('removes the label from %s again', async (name) => {
      await finishLoading();
      fixture.componentInstance.label.set(null);
      fixture.detectChanges();

      expect(labelOf(name)).toBeNull();
    });

    it.each(names)('does not touch %s before it is ready', async (name) => {
      fixture.componentInstance.label.set('Nextcloud address');
      fixture.detectChanges();
      expect(hostOf(name).hasAttribute('aria-label')).toBe(false);

      await finishLoading();
      expect(labelOf(name)).toBe('Nextcloud address');
    });
  });
});
