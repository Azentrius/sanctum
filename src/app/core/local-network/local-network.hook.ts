// SPDX-License-Identifier: GPL-3.0-or-later

/** Code of a native request that failed because Sanctum may not use the local network. */
export const LOCAL_NETWORK_BLOCKED_CODE = 'LOCAL_NETWORK_BLOCKED';

let blockedHook: (() => void) | null = null;

export function registerLocalNetworkHook(hook: () => void): void {
  blockedHook = hook;
}

/** Called by the native transports with every error; passes on only the ones of the local network. */
export function notifyIfLocalNetworkBlocked(error: unknown): void {
  if ((error as { code?: unknown } | null)?.code === LOCAL_NETWORK_BLOCKED_CODE) {
    blockedHook?.();
  }
}
