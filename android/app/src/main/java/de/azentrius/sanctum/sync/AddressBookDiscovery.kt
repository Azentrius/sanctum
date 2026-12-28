// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import at.bitfire.dav4jvm.ktor.DavResource
import at.bitfire.dav4jvm.ktor.responsesWithRelation
import at.bitfire.dav4jvm.ktor.withTrailingSlash
import at.bitfire.dav4jvm.property.carddav.AddressbookHomeSet
import at.bitfire.dav4jvm.property.carddav.CardDAV
import at.bitfire.dav4jvm.property.carddav.SupportedAddressData
import at.bitfire.dav4jvm.property.webdav.CurrentUserPrivilegeSet
import at.bitfire.dav4jvm.property.webdav.DisplayName
import at.bitfire.dav4jvm.property.webdav.ResourceType
import at.bitfire.dav4jvm.property.webdav.WebDAV
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.toList
import at.bitfire.dav4jvm.ktor.Response as DavResponse

/** An address book on the server. [url] ends with a slash. */
data class RemoteAddressBook(
    val url: String,
    val displayName: String?,
    val writable: Boolean,
    /** Whether the server hands out its contacts as vCard 4. */
    val vCard4: Boolean = false,
)

/**
 * Finds the address books of an account on its Nextcloud, its own and those shared with it: the
 * principal from the DAV root, its address book home, then every collection there that is an
 * address book.
 */
internal class AddressBookDiscovery(private val http: HttpClient) {

    suspend fun discover(account: SanctumAccount): List<RemoteAddressBook> =
        DavResource(http, HOME.find(http, account))
            .propfind(
                1,
                WebDAV.ResourceType,
                WebDAV.DisplayName,
                WebDAV.CurrentUserPrivilegeSet,
                CardDAV.SupportedAddressData,
            )
            .responsesWithRelation()
            .toList()
            .filter { it.relation != DavResponse.HrefRelation.SELF && it.response.isSuccess() }
            .mapNotNull { toAddressBook(it.response) }

    private fun toAddressBook(response: DavResponse): RemoteAddressBook? {
        val types = response[ResourceType::class.java]?.types ?: return null
        if (CardDAV.Addressbook !in types) return null
        return RemoteAddressBook(
            url = response.href.withTrailingSlash().toString(),
            displayName = response[DisplayName::class.java]?.displayName?.takeIf { it.isNotBlank() },
            writable = response[CurrentUserPrivilegeSet::class.java]?.mayWriteContent ?: false,
            vCard4 = response[SupportedAddressData::class.java]?.hasVCard4() ?: false,
        )
    }

    private companion object {
        val HOME = DavHome(CardDAV.AddressbookHomeSet, AddressbookHomeSet::class.java, "addressbooks/users")
    }
}
