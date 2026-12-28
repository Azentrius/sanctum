// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum

import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission

/**
 * Tells the app whether a server is out of reach because Sanctum may not use the local network
 * ([LocalNetwork]). The permission itself ("localNetwork") goes through Capacitor's
 * `checkPermissions` and `requestPermissions`; ask for it only when `check` says "blocked", because
 * Android before 17 does not know it.
 */
@CapacitorPlugin(
    name = "LocalNetwork",
    permissions = [Permission(alias = "localNetwork", strings = [LocalNetwork.PERMISSION])],
)
class LocalNetworkPlugin : Plugin() {

    @PluginMethod
    fun check(call: PluginCall) {
        val url = call.getString("url")
        if (url.isNullOrEmpty()) {
            call.reject("Missing 'url'")
            return
        }
        call.resolve(JSObject().put("blocked", LocalNetwork.blocks(context, url)))
    }
}
