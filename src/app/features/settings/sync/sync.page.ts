// SPDX-License-Identifier: GPL-3.0-or-later
import { CommonModule } from '@angular/common';
import { Component, OnDestroy, inject, signal } from '@angular/core';
import { AlertController, IonicModule, ToastController } from '@ionic/angular/lazy';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';

import { TranslationService } from '../../../core/i18n/translation.service';
import { LocalNetworkService } from '../../../core/local-network/local-network.service';
import {
  NativeCalendarSyncService,
  SYNC_INTERVALS,
  isPendingChangesError,
} from '../../../core/native-sync/native-calendar-sync.service';
import {
  NativeSyncAccountState,
  NativeSyncAddressBook,
  NativeSyncCalendar,
  NativeSyncOverview,
} from '../../../core/native-sync/sanctum-sync.plugin';
import { AriaLabelDirective } from '../../../shared/directives/aria-label.directive';
import { TouchableSelectDirective } from '../../../shared/directives/touchable-select.directive';
import { conflictCount, intervalLabelKey, syncStatusKey } from './sync.helpers';

/** How long the page keeps refreshing after the user started something, and how often. */
const FOLLOW_UP_MS = 30_000;
const REFRESH_MS = 2_000;

/**
 * The sync on Android: which calendars and address books Sanctum puts into the Android calendar and
 * contacts, how often, and how the last sync went. Shown in the settings of the Android app only.
 * This is the only place that asks for access to the contacts.
 */
@Component({
  selector: 'app-sync-settings',
  templateUrl: './sync.page.html',
  styleUrls: ['./sync.page.scss'],
  standalone: true,
  imports: [CommonModule, IonicModule, TranslatePipe, AriaLabelDirective, TouchableSelectDirective],
})
export class SyncPage implements OnDestroy {
  private readonly sync = inject(NativeCalendarSyncService);
  private readonly localNetwork = inject(LocalNetworkService);
  private readonly alertCtrl = inject(AlertController);
  private readonly toastCtrl = inject(ToastController);
  private readonly translate = inject(TranslateService);
  private readonly translation = inject(TranslationService);

  readonly intervals = SYNC_INTERVALS;
  readonly intervalLabelKey = intervalLabelKey;
  readonly conflictCount = conflictCount;
  readonly overview = signal<NativeSyncOverview | null>(null);
  readonly loadFailed = signal(false);
  readonly busy = signal(false);

  private visible = false;
  private followUntil = 0;
  private timer: ReturnType<typeof setTimeout> | undefined;

  ionViewWillEnter(): void {
    this.visible = true;
    void this.load();
  }

  ionViewWillLeave(): void {
    this.visible = false;
    this.stopRefreshing();
  }

  ngOnDestroy(): void {
    this.visible = false;
    this.stopRefreshing();
  }

  /** Address books show up once Sanctum had access to the contacts, also when it lost that again. */
  hasAddressBooks(state: NativeSyncOverview): boolean {
    return state.accounts.some((account) => account.addressBooks.length > 0);
  }

  statusKey(account: NativeSyncAccountState): string {
    return syncStatusKey(account);
  }

  lastSyncTime(account: NativeSyncAccountState): string {
    const finishedAt = account.lastSync?.finishedAt;
    return finishedAt
      ? new Date(finishedAt).toLocaleString(this.translation.datetimeLocale, {
          dateStyle: 'short',
          timeStyle: 'short',
        })
      : '';
  }

  async grantPermission(): Promise<void> {
    await this.run(async () => {
      if (!(await this.sync.ensurePermission())) {
        await this.showToast('NATIVE_SYNC.PERMISSION_DENIED');
      }
    });
  }

  async grantContacts(): Promise<void> {
    await this.run(async () => {
      if (!(await this.sync.requestContactsAccess())) {
        await this.showToast('NATIVE_SYNC.CONTACTS.DENIED');
      }
    });
  }

  async grantLocalNetwork(): Promise<void> {
    await this.run(async () => {
      if (!(await this.localNetwork.request())) {
        await this.showToast('LOCAL_NETWORK.DENIED');
      }
    });
  }

  async onIntervalChange(event: CustomEvent): Promise<void> {
    const minutes = Number(event.detail.value);
    if (!SYNC_INTERVALS.some((value) => value === minutes)) {
      return;
    }
    await this.run(() => this.sync.setInterval(minutes));
  }

  async onCalendarToggle(
    account: NativeSyncAccountState,
    calendar: NativeSyncCalendar,
    event: CustomEvent,
  ): Promise<void> {
    const enabled = event.detail.checked as boolean;
    if (enabled === calendar.syncEnabled) {
      return;
    }
    await this.run(
      async () => {
        const switched = await this.allowingDiscard(
          (discardChanges) =>
            this.sync.setCalendarSync(account.accountId, calendar.id, enabled, discardChanges),
          'NATIVE_SYNC.PENDING_TITLE',
          'NATIVE_SYNC.PENDING_BODY',
        );
        if (!switched) {
          this.setToggle(event, !enabled);
        }
      },
      () => this.setToggle(event, !enabled),
    );
  }

  async onAddressBookToggle(
    account: NativeSyncAccountState,
    book: NativeSyncAddressBook,
    event: CustomEvent,
  ): Promise<void> {
    const enabled = event.detail.checked as boolean;
    if (enabled === book.syncEnabled) {
      return;
    }
    await this.run(
      async () => {
        const switched = await this.allowingDiscard(
          (discardChanges) =>
            this.sync.setAddressBookSync(account.accountId, book.url, enabled, discardChanges),
          'NATIVE_SYNC.CONTACTS.ONLY_HERE_TITLE',
          'NATIVE_SYNC.CONTACTS.ONLY_HERE_BODY',
        );
        if (!switched) {
          this.setToggle(event, !enabled);
        }
      },
      () => this.setToggle(event, !enabled),
    );
  }

  async syncNow(account: NativeSyncAccountState): Promise<void> {
    await this.run(() => this.sync.syncNow(account.accountId));
  }

  /**
   * Runs a switch. When the native side refuses to switch off because something is only on this
   * phone, asks whether to drop it and, if so, switches off anyway. False when the user keeps it.
   */
  private async allowingDiscard(
    change: (discardChanges: boolean) => Promise<unknown>,
    titleKey: string,
    bodyKey: string,
  ): Promise<boolean> {
    try {
      await change(false);
      return true;
    } catch (error) {
      if (!isPendingChangesError(error)) {
        throw error;
      }
    }
    if (!(await this.confirmDiscard(titleKey, bodyKey))) {
      return false;
    }
    await change(true);
    return true;
  }

  private async confirmDiscard(titleKey: string, bodyKey: string): Promise<boolean> {
    const alert = await this.alertCtrl.create({
      header: this.translate.instant(titleKey),
      message: this.translate.instant(bodyKey),
      buttons: [
        { text: this.translate.instant('APP.CANCEL'), role: 'cancel' },
        { text: this.translate.instant('NATIVE_SYNC.PENDING_DISCARD'), role: 'destructive' },
      ],
    });
    await alert.present();
    const { role } = await alert.onDidDismiss();
    return role === 'destructive';
  }

  /** Runs a change, then reloads and follows the sync for a while; reverts the control on failure. */
  private async run(change: () => Promise<unknown>, revert?: () => void): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    try {
      await change();
      this.followUntil = Date.now() + FOLLOW_UP_MS;
    } catch {
      revert?.();
      await this.showToast('NATIVE_SYNC.CHANGE_FAILED');
    } finally {
      this.busy.set(false);
    }
    await this.load();
  }

  private async load(): Promise<void> {
    this.stopRefreshing();
    try {
      const overview = await this.sync.overview();
      this.overview.set(overview);
      this.loadFailed.set(false);
      const following = Date.now() < this.followUntil;
      if (this.visible && (following || overview.accounts.some((account) => account.running))) {
        this.timer = setTimeout(() => void this.load(), REFRESH_MS);
      }
    } catch {
      this.loadFailed.set(true);
    }
  }

  private stopRefreshing(): void {
    if (this.timer !== undefined) {
      clearTimeout(this.timer);
      this.timer = undefined;
    }
  }

  private setToggle(event: CustomEvent, checked: boolean): void {
    const toggle = event.target as HTMLIonToggleElement | null;
    if (toggle) {
      toggle.checked = checked;
    }
  }

  private async showToast(messageKey: string): Promise<void> {
    const toast = await this.toastCtrl.create({
      message: this.translate.instant(messageKey),
      duration: 3000,
      color: 'medium',
    });
    await toast.present();
  }
}
