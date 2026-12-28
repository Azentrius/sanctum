// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum;

import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Native HTTP for WebDAV/CalDAV via OkHttp.
 *
 * Capacitor's built-in CapacitorHttp (and Android's HttpURLConnection it wraps)
 * cannot reliably send WebDAV verbs: setRequestMethod rejects PROPFIND/REPORT,
 * the reflection workaround is silently coerced to POST on modern Android, and
 * the request body does not reach Nextcloud's DAV endpoint. OkHttp speaks
 * arbitrary methods natively, sets Content-Length correctly and replays the
 * body across redirects: i.e. it behaves like curl, which works.
 *
 * Only the WebDAV traffic is routed here; the login flow stays on CapacitorHttp.
 */
@CapacitorPlugin(name = "DavHttp")
public class DavHttpPlugin extends Plugin {

    /** Answered from another thread, see {@link PluginHttp}. */
    @PluginMethod
    public void request(PluginCall call) {
        PluginHttp.request(getContext(), call);
    }
}
