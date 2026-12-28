// SPDX-License-Identifier: GPL-3.0-or-later

/**
 * Stands in for the native side of the Android app, so the web build runs in a plain browser as it
 * does on a phone: events from the Android calendar, the editor with repetition and reminders, the
 * encrypted cache and the sync settings. Without it the app would take its paths for a browser, which
 * no user sees.
 *
 * Runs in the page before the app, so it must not use anything from outside. It keeps everything in
 * memory and notes every call in `window.nativeCalls`. A native method that is missing here fails like
 * a plugin that is not installed; plugins with a web version, such as Preferences, use that.
 */
export function phone({ preferences, secrets, cache, calendars, events, overview, broken }) {
  for (const [key, value] of Object.entries(preferences)) {
    localStorage.setItem(`CapacitorStorage.${key}`, value);
  }

  const secretStore = new Map(
    Object.entries(secrets).map(([key, value]) => [`capacitor-storage_${key}`, JSON.stringify(value)]),
  );
  const rows = new Map(Object.entries(cache).map(([key, value]) => [key, JSON.stringify(value)]));
  const yes = () => ({ result: true });
  const nothing = () => ({});
  let lastId = 100;

  const plugins = {
    SanctumSync: {
      listAccounts: () => ({
        accounts: overview.accounts.map(({ accountId, name }) => ({ accountId, name, hasCredentials: true })),
      }),
      checkPermissions: () => ({ calendar: 'granted' }),
      getSyncOverview: () => overview,
      listCalendars: () => ({ calendars }),
      listEvents: ({ from, to }) => ({
        events: events.filter(({ begin, end }) => begin < to && end > from),
      }),
      getEvent: ({ eventId, begin }) => ({
        event: events.find((event) => event.eventId === eventId && event.begin === begin),
      }),
      createEvent: ({ start, ...fields }) => {
        lastId += 1;
        events.push({ ...fields, eventId: lastId, begin: start });
        return { eventId: lastId };
      },
      updateEvent: ({ eventId, begin, scope, title }) => {
        for (const event of events) {
          if (event.eventId === eventId && (scope === 'all' || event.begin === begin)) {
            event.title = title;
          }
        }
      },
      addListener: () => 'listener',
      removeListener: nothing,
    },
    // The server of the task lists: takes what the app writes and knows nothing else
    DavHttp: {
      request: ({ method, url }) => {
        if (method !== 'PUT') {
          throw new Error('The browser test has no server');
        }
        return { status: 201, headers: { etag: '"1"' }, data: '', url };
      },
    },
    // The app password and the key of the cache
    SecureStorage: {
      internalGetItem: ({ prefixedKey }) => ({ data: secretStore.get(prefixedKey) ?? null }),
      internalSetItem: ({ prefixedKey, data }) => void secretStore.set(prefixedKey, data),
      internalRemoveItem: ({ prefixedKey }) => ({ success: secretStore.delete(prefixedKey) }),
    },
    // Just the statements of capacitor-sqlite.storage-driver.ts, on a table with a key and a value
    CapacitorSQLite: {
      isSecretStored: yes,
      checkEncryptionSecret: yes,
      isDatabase: yes,
      isDatabaseEncrypted: yes,
      createConnection: nothing,
      open: nothing,
      execute: () => ({ changes: { changes: 0 } }),
      run: ({ statement, values: [key, value] }) => {
        if (statement.startsWith('DELETE')) {
          rows.delete(key);
        } else {
          rows.set(key, value);
        }
        return { changes: { changes: 1 } };
      },
      query: ({ values: [only] }) => ({
        values: [...rows]
          .filter(([key]) => only === undefined || key === only)
          .map(([key, value]) => ({ key, value })),
      }),
    },
    BiometricAuthNative: {
      checkBiometry: () => ({ isAvailable: true, biometryType: 3, biometryTypes: [3], reason: '', code: '' }),
      internalAuthenticate: () => {
        throw new Error('No finger on the sensor');
      },
    },
    CertPin: { syncPins: nothing },
    PrivacyScreen: { setEnabled: nothing },
  };

  window.nativeCalls = [];
  window.CapacitorCustomPlatform = { name: 'android', plugins: {} };
  window.Capacitor = {
    PluginHeaders: Object.entries(plugins).map(([name, methods]) => ({
      name,
      methods: Object.keys(methods).map((method) => ({
        name: method,
        rtype: method === 'addListener' ? 'callback' : 'promise',
      })),
    })),
    nativePromise: async (plugin, method, options) => {
      const call = `${plugin}.${method}`;
      window.nativeCalls.push({ call, options });
      if (broken[call]) {
        throw new Error(broken[call]);
      }
      return structuredClone(plugins[plugin][method](options) ?? {});
    },
    nativeCallback: (plugin, method, options) => plugins[plugin][method](options),
  };
}
