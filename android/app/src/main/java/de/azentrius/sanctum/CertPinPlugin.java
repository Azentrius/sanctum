// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.IOException;
import java.security.cert.Certificate;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * TOFU certificate pinning for native HTTP (login/OCS) and pin management.
 * WebDAV traffic uses the same {@link CertPinStore} via {@link DavHttpPlugin}.
 */
@CapacitorPlugin(name = "CertPin")
public class CertPinPlugin extends Plugin {

    @PluginMethod
    public void syncPins(PluginCall call) {
        JSArray pins = call.getArray("pins", new JSArray());
        CertPinStore.getInstance().syncPins(pins);
        call.resolve();
    }

    @PluginMethod
    public void capturePin(PluginCall call) {
        final String url = call.getString("url");
        if (url == null || url.isEmpty()) {
            call.reject("Missing 'url'");
            return;
        }

        OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

        Request request = new Request.Builder().url(url).head().build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call httpCall, IOException e) {
                call.reject(e.getMessage() != null ? e.getMessage() : e.toString(), e);
            }

            @Override
            public void onResponse(Call httpCall, Response response) {
                try (Response ignored = response) {
                    Certificate[] chain = response.handshake() != null
                        ? response.handshake().peerCertificates().toArray(new Certificate[0])
                        : null;
                    Set<String> hashes = CertPinStore.spkiPinsFromChain(chain);
                    if (hashes.isEmpty()) {
                        call.reject("No certificate chain received");
                        return;
                    }
                    JSArray hashArray = new JSArray();
                    for (String hash : hashes) {
                        hashArray.put(hash);
                    }
                    JSObject ret = new JSObject();
                    ret.put("hashes", hashArray);
                    call.resolve(ret);
                } catch (Exception e) {
                    call.reject(e.getMessage() != null ? e.getMessage() : e.toString(), e);
                }
            }
        });
    }

    /** Answered from another thread, see {@link PluginHttp}. */
    @PluginMethod
    public void request(PluginCall call) {
        PluginHttp.request(getContext(), call);
    }
}
