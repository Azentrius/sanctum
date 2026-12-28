// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.Manifest
import android.app.AppOpsManager
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Whether Sanctum may read and write the Android contacts. Up to Android 17 QPR1 the user grants the
 * contacts permission in a dialog. From QPR2 (37.2) on there is the special access "Manage contacts",
 * a switch in the Android settings that no dialog can grant; the old permission counts as long as
 * the user granted it before.
 */
internal object ContactsAccess {

    private const val MANAGE_CONTACTS = "android.permission.MANAGE_CONTACTS"

    /** Settings.ACTION_MANAGE_CONTACTS, which compileSdk 37.0 does not have yet. */
    private const val ACTION_MANAGE_CONTACTS = "android.settings.MANAGE_CONTACTS"

    /** Android 17 QPR2 as [Build.VERSION.SDK_INT_FULL] counts: major version times 100000 plus minor. */
    private const val ANDROID_37_2 = 3_700_002

    fun isGranted(context: Context): Boolean = hasOldPermission(context) || hasSpecialAccess(context)

    /** Whether the user gives the access in the Android settings instead of a dialog. */
    fun isInSettings(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= ANDROID_37_2

    /** The switch for Sanctum in the Android settings, then Sanctum's page there for a device without it. */
    fun settingsIntents(context: Context): List<Intent> {
        val app = Uri.fromParts("package", context.packageName, null)
        return listOf(Intent(ACTION_MANAGE_CONTACTS, app), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
    }

    fun client(context: Context): ContentProviderClient? =
        context.contentResolver.acquireContentProviderClient(ContactsContract.AUTHORITY)

    private fun hasOldPermission(context: Context): Boolean =
        listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS).all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun hasSpecialAccess(context: Context): Boolean {
        // Null on every Android that does not know the permission
        val operation = AppOpsManager.permissionToOp(MANAGE_CONTACTS) ?: return false
        val manager = context.getSystemService(AppOpsManager::class.java)
        return manager.unsafeCheckOpNoThrow(operation, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }
}
