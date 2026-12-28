// SPDX-License-Identifier: GPL-3.0-or-later
const plugin = vi.hoisted(() => ({
  check: vi.fn(),
  checkPermissions: vi.fn(),
  requestPermissions: vi.fn(),
  syncAll: vi.fn(),
}));
const getPlatform = vi.hoisted(() => vi.fn(() => 'android'));
const createAlert = vi.hoisted(() => vi.fn());

vi.mock('@capacitor/core', () => ({
  Capacitor: { getPlatform },
  registerPlugin: vi.fn(() => plugin),
}));

vi.mock('@ionic/angular/lazy', () => ({
  AlertController: class {
    create = createAlert;
  },
}));

import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { AlertController } from '@ionic/angular/lazy';
import { TranslateService } from '@ngx-translate/core';

import en from '../../../assets/i18n/en.json';
import de from '../../../assets/i18n/de.json';
import { LOCAL_NETWORK_BLOCKED_CODE, notifyIfLocalNetworkBlocked } from './local-network.hook';
import { LocalNetworkService } from './local-network.service';

const SERVER = 'https://nextcloud.local';

let service: LocalNetworkService;

const answerExplanation = (role: 'confirm' | 'cancel'): void => {
  createAlert.mockResolvedValue({
    present: vi.fn().mockResolvedValue(undefined),
    onDidDismiss: vi.fn().mockResolvedValue({ role }),
  });
};

/** Lets the promises of a hook that nobody awaits finish. */
const settle = (): Promise<void> => new Promise((resolve) => setTimeout(resolve));

const requestFails = async (code = LOCAL_NETWORK_BLOCKED_CODE): Promise<void> => {
  notifyIfLocalNetworkBlocked({ code });
  await settle();
};

beforeEach(() => {
  for (const fn of [...Object.values(plugin), createAlert]) {
    fn.mockReset();
  }
  getPlatform.mockReturnValue('android');
  plugin.check.mockResolvedValue({ blocked: true });
  plugin.checkPermissions.mockResolvedValue({ localNetwork: 'prompt' });
  plugin.requestPermissions.mockResolvedValue({ localNetwork: 'granted' });
  plugin.syncAll.mockResolvedValue(undefined);
  answerExplanation('confirm');

  TestBed.configureTestingModule({
    providers: [
      LocalNetworkService,
      AlertController,
      { provide: TranslateService, useValue: { instant: (key: string) => key } },
    ],
  });
  service = TestBed.inject(LocalNetworkService);
});

describe('LocalNetworkService before a sign-in', () => {
  it('does not ask for a server it can reach', async () => {
    plugin.check.mockResolvedValue({ blocked: false });

    expect(await service.ensureAccess(SERVER)).toBe(true);
    expect(createAlert).not.toHaveBeenCalled();
    expect(plugin.requestPermissions).not.toHaveBeenCalled();
  });

  it('does not check anything outside Android', async () => {
    getPlatform.mockReturnValue('web');

    expect(await service.ensureAccess(SERVER)).toBe(true);
    expect(plugin.check).not.toHaveBeenCalled();
  });

  it('explains, asks and starts the sync when the permission is granted', async () => {
    expect(await service.ensureAccess(SERVER)).toBe(true);

    expect(plugin.check).toHaveBeenCalledWith({ url: SERVER });
    expect(createAlert).toHaveBeenCalledTimes(1);
    expect(plugin.requestPermissions).toHaveBeenCalledTimes(1);
    expect(plugin.syncAll).toHaveBeenCalledTimes(1);
  });

  it('does not let Android ask when the explanation is cancelled', async () => {
    answerExplanation('cancel');

    expect(await service.ensureAccess(SERVER)).toBe(false);
    expect(plugin.requestPermissions).not.toHaveBeenCalled();
  });

  it('reports a refusal and starts no sync', async () => {
    plugin.requestPermissions.mockResolvedValue({ localNetwork: 'prompt-with-rationale' });

    expect(await service.ensureAccess(SERVER)).toBe(false);
    expect(plugin.syncAll).not.toHaveBeenCalled();
  });

  it('explains nothing when Android no longer asks', async () => {
    plugin.checkPermissions.mockResolvedValue({ localNetwork: 'denied' });

    expect(await service.ensureAccess(SERVER)).toBe(false);
    expect(createAlert).not.toHaveBeenCalled();
  });
});

describe('LocalNetworkService for accounts from before the update', () => {
  it('asks when a request fails at the closed local network', async () => {
    await requestFails();

    expect(plugin.requestPermissions).toHaveBeenCalledTimes(1);
    expect(plugin.syncAll).toHaveBeenCalledTimes(1);
  });

  it('asks only once, also for several failed requests', async () => {
    answerExplanation('cancel');
    notifyIfLocalNetworkBlocked({ code: LOCAL_NETWORK_BLOCKED_CODE });
    notifyIfLocalNetworkBlocked({ code: LOCAL_NETWORK_BLOCKED_CODE });
    await settle();
    await requestFails();

    expect(createAlert).toHaveBeenCalledTimes(1);
  });

  it('does not ask by itself after a refusal', async () => {
    plugin.checkPermissions.mockResolvedValue({ localNetwork: 'prompt-with-rationale' });
    await requestFails();

    expect(createAlert).not.toHaveBeenCalled();
  });

  it('ignores every other error', async () => {
    await requestFails('CERT_PIN_MISMATCH');
    notifyIfLocalNetworkBlocked(new Error('timeout'));
    notifyIfLocalNetworkBlocked(null);
    await settle();

    expect(plugin.checkPermissions).not.toHaveBeenCalled();
  });
});

describe('texts of the local network', () => {
  it('exist in English and German', () => {
    for (const texts of [en, de]) {
      for (const text of Object.values(texts.LOCAL_NETWORK)) {
        expect(text.length).toBeGreaterThan(0);
      }
      expect(Object.keys(texts.LOCAL_NETWORK)).toEqual(['TITLE', 'BODY', 'CONTINUE', 'DENIED']);
    }
  });
});
