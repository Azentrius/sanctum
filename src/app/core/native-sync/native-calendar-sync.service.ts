// SPDX-License-Identifier: GPL-3.0-or-later
import { Injectable, inject } from '@angular/core';

import { NativeSyncAccountsService } from './native-sync-accounts.service';
import { NativeSyncOverview, SanctumSync } from './sanctum-sync.plugin';

/** The intervals the native side accepts, in minutes; 0 syncs only on request. */
export const SYNC_INTERVALS = [15, 60, 240, 0] as const;

/** Whether switching off failed because changes on the device are not uploaded yet. */
export function isPendingChangesError(error: unknown): boolean {
  return (error as { code?: unknown } | null)?.code === 'PENDING_CHANGES';
}

/**
 * The sync settings on Android: which calendars and address books sync into the Android calendar and
 * contacts, how often, and the access to both. Thin over the native plugin; errors reach the caller.
 */
@Injectable({ providedIn: 'root' })
export class NativeCalendarSyncService {
  private readonly nativeAccounts = inject(NativeSyncAccountsService);

  isAvailable(): boolean {
    return this.nativeAccounts.isAvailable();
  }

  /**
   * The current state. Registers missing accounts first, so an account added before this version
   * shows up without a restart of the app.
   */
  async overview(): Promise<NativeSyncOverview> {
    await this.nativeAccounts.reconcile();
    return SanctumSync.getSyncOverview();
  }

  /**
   * Asks for calendar access if needed; true when it is granted. Access granted just now starts
   * the sync of every account, which had to wait for it.
   */
  async ensurePermission(): Promise<boolean> {
    const current = await SanctumSync.checkPermissions();
    if (current.calendar === 'granted') {
      return true;
    }
    const requested = await SanctumSync.requestPermissions({ permissions: ['calendar'] });
    if (requested.calendar !== 'granted') {
      return false;
    }
    await SanctumSync.syncAll({ allowed: true });
    return true;
  }

  /**
   * Switches one calendar. Switching off fails while changes are not uploaded yet (see
   * {@link isPendingChangesError}), unless `discardChanges` is true.
   */
  setCalendarSync(
    accountId: string,
    calendarId: number,
    enabled: boolean,
    discardChanges = false,
  ): Promise<void> {
    return SanctumSync.setCalendarSync({
      accountId,
      calendarId,
      enabled,
      ...(discardChanges ? { discardChanges } : {}),
    });
  }

  /**
   * Asks for access to the contacts, in a dialog or in the Android settings; true when it is
   * granted. The native side then starts the sync of every account.
   */
  async requestContactsAccess(): Promise<boolean> {
    const { granted } = await SanctumSync.requestContactsAccess();
    return granted;
  }

  /**
   * Switches one address book; switching off removes its contacts from the device. That fails while
   * contacts of another app are only there (see {@link isPendingChangesError}), unless
   * `discardChanges` is true.
   */
  setAddressBookSync(
    accountId: string,
    url: string,
    enabled: boolean,
    discardChanges = false,
  ): Promise<void> {
    return SanctumSync.setAddressBookSync({
      accountId,
      url,
      enabled,
      ...(discardChanges ? { discardChanges } : {}),
    });
  }

  setInterval(minutes: number): Promise<void> {
    return SanctumSync.setSyncInterval({ minutes });
  }

  syncNow(accountId: string): Promise<void> {
    return SanctumSync.syncNow({ accountId });
  }
}
