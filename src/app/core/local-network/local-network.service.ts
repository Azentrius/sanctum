// SPDX-License-Identifier: GPL-3.0-or-later
import { Injectable, inject } from '@angular/core';
import { Capacitor } from '@capacitor/core';
import { AlertController } from '@ionic/angular/lazy';
import { TranslateService } from '@ngx-translate/core';

import { SanctumSync } from '../native-sync/sanctum-sync.plugin';
import { registerLocalNetworkHook } from './local-network.hook';
import { LocalNetwork } from './local-network.plugin';

/**
 * Access to servers in the local network, which needs a permission since Android 17. Android's
 * question speaks of nearby devices, so Sanctum says first what it is for.
 *
 * It asks in three places: before the sign-in to a local server, in the calendar sync settings,
 * and once by itself when an account that worked before the update no longer reaches its server.
 */
@Injectable({ providedIn: 'root' })
export class LocalNetworkService {
  private readonly alertCtrl = inject(AlertController);
  private readonly translate = inject(TranslateService);

  private askedByItself = false;

  constructor() {
    registerLocalNetworkHook(() => void this.onBlocked());
  }

  /** Before a sign-in: asks if this server needs the permission. False when the user refuses. */
  async ensureAccess(serverUrl: string): Promise<boolean> {
    if (Capacitor.getPlatform() !== 'android') {
      return true;
    }
    const { blocked } = await LocalNetwork.check({ url: serverUrl });
    return !blocked || this.request();
  }

  /**
   * Explains the permission and asks for it; true when it is granted. The accounts then sync, as
   * they had to wait for it. After a second refusal Android no longer asks, so neither does this.
   */
  async request(): Promise<boolean> {
    const current = await LocalNetwork.checkPermissions();
    if (current.localNetwork === 'denied' || !(await this.explain())) {
      return false;
    }
    const requested = await LocalNetwork.requestPermissions();
    if (requested.localNetwork !== 'granted') {
      return false;
    }
    await SanctumSync.syncAll();
    return true;
  }

  /** A request failed. Asks once per start of the app, and never again after a refusal. */
  private async onBlocked(): Promise<void> {
    if (this.askedByItself) {
      return;
    }
    this.askedByItself = true;
    try {
      const current = await LocalNetwork.checkPermissions();
      if (current.localNetwork === 'prompt') {
        await this.request();
      }
    } catch {
      // The sync settings offer the permission as well
    }
  }

  private async explain(): Promise<boolean> {
    const alert = await this.alertCtrl.create({
      header: this.translate.instant('LOCAL_NETWORK.TITLE'),
      message: this.translate.instant('LOCAL_NETWORK.BODY'),
      buttons: [
        { text: this.translate.instant('APP.CANCEL'), role: 'cancel' },
        { text: this.translate.instant('LOCAL_NETWORK.CONTINUE'), role: 'confirm' },
      ],
    });
    await alert.present();
    const { role } = await alert.onDidDismiss();
    return role === 'confirm';
  }
}
