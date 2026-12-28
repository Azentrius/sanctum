// SPDX-License-Identifier: GPL-3.0-or-later
import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'de.azentrius.sanctum',
  appName: 'Sanctum',
  webDir: 'www',
  server: {
    androidScheme: 'https',
  },
  plugins: {
    SplashScreen: {
      launchShowDuration: 0,
    },
    CapacitorHttp: {
      enabled: false,
    },
    CapacitorSQLite: {
      iosDatabaseLocation: 'Library/CapacitorDatabase',
      iosIsEncryption: true,
      iosExcludeFromBackup: true,
      iosKeychainPrefix: 'sanctum',
      iosBiometric: {
        biometricAuth: false,
        biometricTitle: 'Biometric login for Sanctum cache',
      },
      androidIsEncryption: true,
      androidBiometric: {
        biometricAuth: false,
        biometricTitle: 'Biometric login for Sanctum cache',
        biometricSubTitle: 'Log in using your biometric',
      },
    },
    PushNotifications: {
      presentationOptions: ['badge', 'sound', 'banner', 'list'],
    },
    LocalNotifications: {
      // The white silhouette of the app icon; no colour, the system tints it.
      smallIcon: 'ic_stat_sanctum',
    },
  },
};

export default config;
