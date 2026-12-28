// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum

import com.getcapacitor.JSObject
import com.getcapacitor.PluginCall
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Ends a plugin call with a code the app acts on. */
internal class PluginRejection(message: String, val code: String) : Exception(message)

/**
 * Plugin calls that may have to wait, for a running sync or for a name lookup. Capacitor runs the
 * methods of all plugins one after the other on one thread, so nothing may wait there. The work runs
 * on other threads instead and goes on when the activity ends.
 */
internal object PluginWork {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Runs [block] and answers the call exactly once: with what it returns, with its
     * [PluginRejection], or with [failure] and [failureCode] after any other exception.
     */
    fun answer(
        call: PluginCall,
        failure: String,
        failureCode: String,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: suspend () -> JSObject?,
    ) {
        scope.launch(dispatcher) {
            val data = try {
                block()
            } catch (e: PluginRejection) {
                call.reject(e.message, e.code)
                return@launch
            } catch (e: Exception) {
                call.reject(failure, failureCode, e)
                return@launch
            }
            if (data == null) call.resolve() else call.resolve(data)
        }
    }
}
