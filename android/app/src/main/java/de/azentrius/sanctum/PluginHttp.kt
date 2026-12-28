// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum

import android.content.Context
import android.util.Base64
import com.getcapacitor.JSObject
import com.getcapacitor.PluginCall
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * The HTTP requests of the plugins DavHttp and CertPin. Capacitor runs the methods of all plugins
 * one after the other on one thread, so nothing may wait for a server there. The requests run on
 * OkHttp's threads instead, up to five at a time per server, so a server that does not answer holds
 * up neither other native calls nor requests to other servers.
 */
object PluginHttp {

    private const val DEFAULT_TIMEOUT_MS = 30_000

    /**
     * Counts the requests per server, so all of them share it. The native sync must not: its HTTP
     * client shuts the dispatcher down when a sync ends.
     */
    private val dispatcher = Dispatcher()

    /**
     * Sends the request a plugin call describes and answers the call exactly once, from another
     * thread. The certificate pins are the ones of this moment, so a `syncPins` before it counts.
     */
    @JvmStatic
    @JvmOverloads
    fun request(context: Context, pluginCall: PluginCall, configure: OkHttpClient.Builder.() -> Unit = {}) {
        val url = pluginCall.getString("url")
        if (url.isNullOrEmpty()) {
            pluginCall.reject("Missing 'url'")
            return
        }
        // The request may outlive the activity
        val appContext = context.applicationContext
        val httpCall = try {
            client(appContext, url, pluginCall, configure).newCall(httpRequest(url, pluginCall))
        } catch (e: Exception) {
            reject(appContext, url, pluginCall, e)
            return
        }
        httpCall.enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                val answer = try {
                    response.use { answerOf(it) }
                } catch (e: Exception) {
                    reject(appContext, url, pluginCall, e)
                    return
                }
                pluginCall.resolve(answer)
            }

            override fun onFailure(call: Call, e: IOException) = reject(appContext, url, pluginCall, e)
        })
    }

    private fun client(
        context: Context,
        url: String,
        pluginCall: PluginCall,
        configure: OkHttpClient.Builder.() -> Unit,
    ): OkHttpClient {
        val connectTimeout = pluginCall.getInt("connectTimeout") ?: DEFAULT_TIMEOUT_MS
        val readTimeout = pluginCall.getInt("readTimeout") ?: DEFAULT_TIMEOUT_MS
        return CertPinStore.getInstance()
            .newClientBuilder(connectTimeout, readTimeout)
            .dispatcher(dispatcher)
            .addInterceptor(onRequestThread(context, url))
            .apply(configure)
            .build()
    }

    /**
     * Shortens the wait for a server Android keeps the app from, which may look its name up. OkHttp
     * also throws everything but an IOException again after reporting it, and that would end the app.
     */
    private fun onRequestThread(context: Context, url: String) = Interceptor { chain ->
        try {
            val connectTimeout = LocalNetwork.connectTimeoutMs(context, url, chain.connectTimeoutMillis())
            chain.withConnectTimeout(connectTimeout, TimeUnit.MILLISECONDS).proceed(chain.request())
        } catch (e: RuntimeException) {
            throw IOException(e.message ?: e.toString(), e)
        }
    }

    private fun httpRequest(url: String, pluginCall: PluginCall): Request {
        val builder = Request.Builder().url(url)
        var contentType: String? = null
        val headers = pluginCall.getObject("headers") ?: JSObject()
        for (name in headers.keys()) {
            val value = headers.getString(name) ?: continue
            builder.header(name, value)
            if (name.equals("Content-Type", ignoreCase = true)) contentType = value
        }
        val method = (pluginCall.getString("method") ?: "GET").uppercase()
        return builder.method(method, requestBody(method, contentType, pluginCall)).build()
    }

    private fun requestBody(method: String, contentType: String?, pluginCall: PluginCall): RequestBody? {
        if (method == "GET" || method == "HEAD") return null
        val mediaType = contentType?.toMediaTypeOrNull()
        // Binary upload, such as a WebDAV PUT of a picked file
        pluginCall.getString("dataBase64")?.let {
            return Base64.decode(it, Base64.DEFAULT).toRequestBody(mediaType)
        }
        // As bytes: a string would add a charset to the Content-Type
        pluginCall.getString("data")?.let { return it.toByteArray().toRequestBody(mediaType) }
        val needsBody = method == "POST" || method == "PUT" || method == "PATCH"
        return if (needsBody) ByteArray(0).toRequestBody() else null
    }

    private fun answerOf(response: Response): JSObject {
        val headers = JSObject()
        for ((name, value) in response.headers) headers.put(name, value)
        return JSObject()
            .put("status", response.code)
            .put("headers", headers)
            .put("data", response.body.string())
            .put("url", response.request.url.toString())
    }

    private fun reject(context: Context, url: String, pluginCall: PluginCall, error: Exception) {
        when {
            CertPinStore.isPinMismatch(error) ->
                pluginCall.reject("Certificate pin mismatch", CertPinStore.PIN_MISMATCH_CODE, error)
            LocalNetwork.causes(context, url, error) ->
                pluginCall.reject("No access to the local network", LocalNetwork.BLOCKED_CODE, error)
            else -> pluginCall.reject(error.message ?: error.toString(), error)
        }
    }
}
