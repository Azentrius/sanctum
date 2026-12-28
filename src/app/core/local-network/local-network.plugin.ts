// SPDX-License-Identifier: GPL-3.0-or-later
import { PermissionState, registerPlugin } from '@capacitor/core';

export interface LocalNetworkPermissionStatus {
  localNetwork: PermissionState;
}

/**
 * Android 17 lets an app reach servers in the local network only with a permission
 * (`LocalNetworkPlugin.kt`). `check` tells whether the missing permission keeps Sanctum from a
 * server; ask for the permission only then, because Android before 17 does not know it.
 */
export interface LocalNetworkPlugin {
  check(options: { url: string }): Promise<{ blocked: boolean }>;
  checkPermissions(): Promise<LocalNetworkPermissionStatus>;
  requestPermissions(): Promise<LocalNetworkPermissionStatus>;
}

export const LocalNetwork = registerPlugin<LocalNetworkPlugin>('LocalNetwork');
