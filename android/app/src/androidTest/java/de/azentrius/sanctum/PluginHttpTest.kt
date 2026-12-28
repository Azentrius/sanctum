// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.PluginCall
import de.azentrius.sanctum.sync.TestServer
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Shorter than the 30 seconds a request waits, so a call held up by one fails the test. */
private const val WAIT_MS = 20_000

/**
 * The requests of the plugins DavHttp and CertPin (CI job `sync`): in the running app a server that
 * does not answer holds up no other native call, and every call gets exactly one answer, also after
 * an error and with the code of a wrong certificate pin.
 */
@RunWith(AndroidJUnit4::class)
class PluginHttpTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun aSilentServerHoldsUpNoOtherNativeCall() {
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            waitUntil("the page of the app is loaded") {
                app.js("document.readyState === 'complete' && !!window.Capacitor") == "true"
            }
            for (plugin in listOf("DavHttp", "CertPin")) {
                val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
                server.soTimeout = WAIT_MS
                app.startCall(plugin, "request", "{ method: 'GET', url: 'https://127.0.0.1:${server.localPort}/' }")
                // Connected: from now on the request waits for the server
                val connection = server.accept()

                app.startCall("DistributionFlavor", "getFlavor", "{}")
                waitUntil("another call is answered during a request of $plugin") {
                    app.stateOf("DistributionFlavor") == "resolved"
                }
                assertEquals("pending", app.stateOf(plugin))

                server.close()
                connection.close()
                waitUntil("the request of $plugin fails") { app.stateOf(plugin) == "rejected" }
            }
        }
    }

    @Test
    fun answersARequestOnce() {
        val server = TestServer.fromArguments()
        val call = RecordedCall("${server.url.trimEnd('/')}/status.php")
        PluginHttp.request(context, call) { server.trust(this) }

        val data = call.onlyAnswer().data
        assertNotNull("the request failed", data)
        assertEquals(200, data!!.getInt("status"))
        assertTrue(data.getString("data").orEmpty().contains("\"installed\":true"))
    }

    @Test
    fun aWrongPinKeepsItsCode() {
        val server = TestServer.fromArguments()
        val wrongPin = "sha256/" + Base64.getEncoder().encodeToString(ByteArray(32))
        val entry = JSObject()
            .put("host", URI(server.url).host)
            .put("hashes", JSArray().apply { put(wrongPin) })
        val pins = CertPinStore.getInstance()
        pins.syncPins(JSArray().apply { put(entry) })
        try {
            val call = RecordedCall("${server.url.trimEnd('/')}/status.php")
            PluginHttp.request(context, call) { server.trust(this) }
            assertEquals(CertPinStore.PIN_MISMATCH_CODE, call.onlyAnswer().code)
        } finally {
            pins.syncPins(JSArray())
        }
    }

    @Test
    fun answersEveryFailureOnce() {
        val notAnAddress = RecordedCall("not an address")
        PluginHttp.request(context, notAnAddress)
        assertNotNull(notAnAddress.onlyAnswer().error)

        val closedPort = ServerSocket(0).use { it.localPort }
        val refused = RecordedCall("https://127.0.0.1:$closedPort/")
        PluginHttp.request(context, refused)
        assertNotNull(refused.onlyAnswer().error)

        // Not an IOException: OkHttp alone would let it end the app
        val broken = RecordedCall("https://127.0.0.1/")
        PluginHttp.request(context, broken) { addInterceptor { throw IllegalStateException("broken") } }
        assertEquals("broken", broken.onlyAnswer().error)

        // Fails while the answer is read: OkHttp alone would only log it
        val cutOff = RecordedCall("https://127.0.0.1/")
        PluginHttp.request(context, cutOff) {
            addInterceptor { chain ->
                val source = object : ForwardingSource(Buffer()) {
                    override fun read(sink: Buffer, byteCount: Long): Long = throw IOException("cut off")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(source.buffer().asResponseBody())
                    .build()
            }
        }
        assertEquals("cut off", cutOff.onlyAnswer().error)
    }

    /** Calls a plugin the way the app does and keeps in the page whether the call is answered. */
    private fun ActivityScenario<MainActivity>.startCall(plugin: String, method: String, options: String) {
        js(
            """
            (function () {
              var calls = window.testCalls = window.testCalls || {};
              calls.$plugin = 'pending';
              Capacitor.nativePromise('$plugin', '$method', $options).then(
                function () { calls.$plugin = 'resolved'; },
                function () { calls.$plugin = 'rejected'; });
            })()
            """.trimIndent(),
        )
    }

    private fun ActivityScenario<MainActivity>.stateOf(plugin: String): String =
        js("window.testCalls.$plugin").trim('"')

    private fun ActivityScenario<MainActivity>.js(script: String): String {
        val result = LinkedBlockingQueue<String>()
        onActivity { activity ->
            activity.getBridge().webView.evaluateJavascript(script) { value -> result.add(value ?: "null") }
        }
        return result.poll(WAIT_MS.toLong(), TimeUnit.MILLISECONDS) ?: throw AssertionError("The page does not answer")
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MS.toLong())
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Not within $WAIT_MS ms: $what")
            Thread.sleep(100)
        }
    }

    private class Answer(val data: JSObject?, val error: String?, val code: String?)

    /** A plugin call that keeps its answers instead of sending them to the page. */
    private class RecordedCall(url: String) :
        PluginCall(null, "DavHttp", "1", "request", JSObject().put("url", url)) {

        private val answers = LinkedBlockingQueue<Answer>()

        override fun resolve(data: JSObject?) {
            answers.add(Answer(data, null, null))
        }

        override fun reject(msg: String?, code: String?, ex: Exception?, data: JSObject?) {
            answers.add(Answer(null, msg, code))
        }

        fun onlyAnswer(): Answer {
            val answer = answers.poll(WAIT_MS.toLong(), TimeUnit.MILLISECONDS) ?: throw AssertionError("No answer")
            assertNull("answered twice", answers.poll(500, TimeUnit.MILLISECONDS))
            return answer
        }
    }
}
