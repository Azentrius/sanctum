// SPDX-License-Identifier: GPL-3.0-or-later
import { Component, Input, inject } from '@angular/core';
import { Router } from '@angular/router';
import { IonicModule, MenuController } from '@ionic/angular/lazy';
import { TranslatePipe } from '@ngx-translate/core';

import { APP_MODULES } from '../../../core/modules/app-modules';
import { QuickSwitcherFacade } from '../../../core/search/quick-switcher.facade';
import { focusControl } from '../../a11y/focus.util';
import { AriaLabelDirective } from '../../directives/aria-label.directive';

/**
 * Unified tab-page header: title on the left, settings gear on the right.
 * Page-specific extras project in:
 *  - `[headerActions]` → into the right-hand button group, before the gear
 *  - default slot       → extra toolbars below (segment, searchbar, …)
 */
@Component({
  selector: 'app-page-header',
  standalone: true,
  imports: [IonicModule, TranslatePipe, AriaLabelDirective],
  template: `
    <ion-header>
      <ion-toolbar>
        @if (backHref) {
        <ion-buttons slot="start">
          <ion-back-button [defaultHref]="backHref" [appAriaLabel]="'APP.BACK' | translate"></ion-back-button>
        </ion-buttons>
        }
        <ion-title role="heading" aria-level="1">{{ title }}</ion-title>
        <ion-buttons slot="end">
          <ng-content select="[headerActions]"></ng-content>
          @if (searchShown) {
          <ion-button
            fill="clear"
            (click)="openSearch()"
            [appAriaLabel]="'search.OPEN' | translate"
            appAiHint="Open global search and quick switcher"
          >
            <ion-icon slot="icon-only" name="search-outline"></ion-icon>
          </ion-button>
          }
          <ion-button
            fill="clear"
            (click)="openSettings($event)"
            [appAriaLabel]="'SETTINGS.TITLE' | translate"
            appAiHint="Open the settings side menu"
          >
            <ion-icon slot="icon-only" name="settings-outline"></ion-icon>
          </ion-button>
        </ion-buttons>
      </ion-toolbar>
      <ng-content></ng-content>
    </ion-header>
  `,
})
export class PageHeaderComponent {
  @Input() title = '';
  @Input() backHref?: string;

  private readonly menu = inject(MenuController);
  private readonly router = inject(Router);
  private readonly quickSwitcher = inject(QuickSwitcherFacade);

  /** The search button, only while the search module is shown. */
  readonly searchShown = inject(APP_MODULES).search;

  async openSettings(event: Event): Promise<void> {
    const gear = event.currentTarget as HTMLElement;
    const page = this.router.url;
    const menu = await this.menu.get('settings-menu');
    menu?.addEventListener(
      'ionDidClose',
      () => {
        // An entry of the menu leads to a page of its own, which takes the focus itself
        if (this.router.url === page && !this.router.currentNavigation()) {
          focusControl(gear);
        }
      },
      { once: true },
    );
    await this.menu.open('settings-menu');
  }

  openSearch(): void {
    this.quickSwitcher.open();
  }
}
