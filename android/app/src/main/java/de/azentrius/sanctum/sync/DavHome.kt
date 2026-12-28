// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import at.bitfire.dav4jvm.Property
import at.bitfire.dav4jvm.ktor.DavResource
import at.bitfire.dav4jvm.ktor.resolve
import at.bitfire.dav4jvm.ktor.responses
import at.bitfire.dav4jvm.ktor.withTrailingSlash
import at.bitfire.dav4jvm.property.common.HrefListProperty
import at.bitfire.dav4jvm.property.webdav.CurrentUserPrincipal
import at.bitfire.dav4jvm.property.webdav.WebDAV
import io.ktor.client.HttpClient
import io.ktor.http.Url
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.flow.toList

/** Where an account keeps its calendars or its address books: the home set its principal names. */
internal class DavHome<T : HrefListProperty>(
    private val name: Property.Name,
    private val type: Class<T>,
    /** Nextcloud's own path below the DAV root, for a server that does not name the principal. */
    private val fallback: String,
) {

    suspend fun find(http: HttpClient, account: SanctumAccount): Url {
        val root = DavResource(http, Url(account.serverUrl.trimEnd('/') + "/remote.php/dav/"))
        val principalHref = root.propfind(0, WebDAV.CurrentUserPrincipal)
            .responses()
            .toList()
            .firstNotNullOfOrNull { it[CurrentUserPrincipal::class.java]?.href }
        if (principalHref == null) {
            return root.location.resolve("$fallback/${account.username.encodeURLPathPart()}/") ?: throw missing()
        }
        val principal = root.location.resolve(principalHref)
            ?: throw SyncFailure(SyncOutcome.Code.SERVER, "no principal")

        val principalResource = DavResource(http, principal)
        val homeHref = principalResource.propfind(0, name)
            .responses()
            .toList()
            .firstNotNullOfOrNull { it[type]?.hrefs?.firstOrNull() }
            ?: throw missing()
        return principalResource.location.resolve(homeHref)?.withTrailingSlash() ?: throw missing()
    }

    private fun missing() = SyncFailure(SyncOutcome.Code.SERVER, "no ${name.name}")
}
