// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum

import com.getcapacitor.JSObject
import com.getcapacitor.PluginCall
import org.junit.Assert.assertNull
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Shorter than the 30 seconds a request waits, so a call held up by one fails the test. */
internal const val WAIT_MS = 20_000

/** Either the data of a resolved call, empty when it has none, or the message and code of a rejected one. */
internal class Answer(val data: JSObject?, val error: String?, val code: String?)

/** A plugin call that keeps its answers instead of sending them to the page. */
internal class RecordedCall(plugin: String, method: String, data: JSObject = JSObject()) :
    PluginCall(null, plugin, "1", method, data) {

    private val name = "$plugin.$method"
    private val answers = LinkedBlockingQueue<Answer>()

    val isAnswered: Boolean get() = answers.isNotEmpty()

    override fun resolve() = resolve(JSObject())

    override fun resolve(data: JSObject?) {
        answers.add(Answer(data, null, null))
    }

    override fun reject(msg: String?, code: String?, ex: Exception?, data: JSObject?) {
        answers.add(Answer(null, msg, code))
    }

    fun onlyAnswer(): Answer {
        val answer = answers.poll(WAIT_MS.toLong(), TimeUnit.MILLISECONDS)
            ?: throw AssertionError("No answer to $name")
        assertNull("$name answered twice", answers.poll(500, TimeUnit.MILLISECONDS))
        return answer
    }
}

internal fun waitUntil(what: String, waitMs: Int = WAIT_MS, condition: () -> Boolean) {
    val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs.toLong())
    while (!condition()) {
        if (System.nanoTime() > end) throw AssertionError("Not within $waitMs ms: $what")
        Thread.sleep(100)
    }
}
