// SPDX-License-Identifier: GPL-3.0-or-later
import { Component, ElementRef, inject, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterModule } from '@angular/router';
import { IonicModule } from '@ionic/angular/lazy';
import { TranslatePipe } from '@ngx-translate/core';
import { filter, map } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { BiometricService } from '../../../core/auth/biometric.service';
import { NativeSyncAccountsService } from '../../../core/native-sync/native-sync-accounts.service';
import { PrivacyScreenService } from '../../../core/privacy/privacy-screen.service';
import { focusTitle } from '../../a11y/focus.util';
import { AriaLabelDirective } from '../../directives/aria-label.directive';
import { isSettingsMenuAvailable } from './settings-menu.helpers';

/**
 * The settings menu behind the gear in the page headers. It sits next to the root outlet
 * (`main-content` in app.component.html), not inside a page: the menu of a page further down in the
 * stack would open unseen behind the page on top. Screens before sign-in and unlock have no menu,
 * so it is off there.
 */
@Component({
  selector: 'app-settings-menu',
  templateUrl: './settings-menu.component.html',
  styleUrls: ['./settings-menu.component.scss'],
  standalone: true,
  imports: [IonicModule, TranslatePipe, RouterModule, AriaLabelDirective],
})
export class SettingsMenuComponent {
  readonly appVersion = environment.appVersion;
  readonly buildDate = environment.buildDate;

  appLockEnabled = false;
  preventScreenshotsEnabled = true;
  securityStatusLoading = true;

  /** The sync with the Android calendar and contacts exists only in the Android app. */
  readonly nativeSyncAvailable = inject(NativeSyncAccountsService).isAvailable();

  readonly available = toSignal(
    inject(Router).events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map((event) => isSettingsMenuAvailable(event.urlAfterRedirects)),
    ),
    { initialValue: false },
  );

  private readonly menuTitle = viewChild.required<string, ElementRef<HTMLElement>>('menuTitle', {
    read: ElementRef,
  });
  private readonly biometric = inject(BiometricService);
  private readonly privacyScreen = inject(PrivacyScreenService);

  get securityStatusKey(): string {
    return this.appLockEnabled
      ? 'SETTINGS.SECURITY_STATUS_ON'
      : 'SETTINGS.SECURITY_STATUS_OFF';
  }

  get privacyStatusKey(): string {
    return this.preventScreenshotsEnabled
      ? 'settings.privacy.statusOn'
      : 'settings.privacy.statusOff';
  }

  /** The name of an entry with the value next to it, which a label of its own would hide. */
  withStatus(label: string, status: string): string {
    return this.securityStatusLoading ? label : `${label}, ${status}`;
  }

  /**
   * On Android, Ionic hides both the page and the menu from screen readers while the menu slides in.
   * With nothing left to stand on, TalkBack stops on an element without a name. So the page stays
   * until the menu is there.
   */
  onWillOpen(): void {
    pageBehind()?.removeAttribute('aria-hidden');
    void this.loadSecurityStatus();
  }

  /** Ionic would focus the menu as a whole, which has nothing to say to a screen reader. */
  onDidOpen(): void {
    focusTitle(this.menuTitle().nativeElement);
    pageBehind()?.setAttribute('aria-hidden', 'true');
  }

  private async loadSecurityStatus(): Promise<void> {
    this.securityStatusLoading = true;
    this.appLockEnabled = await this.biometric.isAppLockEnabled();
    this.preventScreenshotsEnabled = await this.privacyScreen.isPreventScreenshotsEnabled();
    this.securityStatusLoading = false;
  }
}

/** The `contentId` of the menu. Ionic shows it to screen readers again when the menu closes. */
function pageBehind(): HTMLElement | null {
  return document.getElementById('main-content');
}
