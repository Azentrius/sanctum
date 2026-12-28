// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Android 17 lets an app reach servers in the local network only with the runtime permission
 * [PERMISSION]. Without it Android drops the packets, so a connection just times out. This finds
 * out whether that is why a server does not answer.
 */
object LocalNetwork {

    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** The code of a rejected plugin call when the missing permission is the reason. */
    const val BLOCKED_CODE = "LOCAL_NETWORK_BLOCKED"

    private const val ANDROID_17 = 37

    /** Long enough for a server in the local network, should the check be wrong. */
    private const val BLOCKED_CONNECT_TIMEOUT_MS = 3_000

    /** Whether Android keeps the app out of the local network. */
    fun isRestricted(context: Context): Boolean =
        Build.VERSION.SDK_INT >= ANDROID_17 &&
            context.applicationInfo.targetSdkVersion >= ANDROID_17 &&
            ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED

    /**
     * Whether the missing permission keeps the app from this server in the network the phone is in
     * now. Looks the name up, so not on the main thread.
     */
    @JvmStatic
    fun blocks(context: Context, url: String): Boolean {
        if (!isRestricted(context)) return false
        val host = url.toHttpUrlOrNull()?.host ?: return false
        if (isLocalName(host)) return true
        val addresses = try {
            InetAddress.getAllByName(host)
        } catch (_: UnknownHostException) {
            return false
        }
        val links = links(context)
        return addresses.any { isLocal(it, links) }
    }

    /** Whether a request failed because of the missing permission. TLS errors come from a server that answered. */
    @JvmStatic
    fun causes(context: Context, url: String, error: Throwable): Boolean =
        error is IOException && error !is SSLException && blocks(context, url)

    /**
     * How long the app's own requests wait for a connection: shorter when the permission is missing.
     * With an account from before the update, the app asks for it once a request failed, and the user
     * should not wait [normalMs] for that question. Looks the name up like [blocks].
     */
    @JvmStatic
    fun connectTimeoutMs(context: Context, url: String, normalMs: Int): Int =
        if (blocks(context, url)) minOf(normalMs, BLOCKED_CONNECT_TIMEOUT_MS) else normalMs

    private fun links(context: Context): List<IpBlock> {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val properties = connectivity.getLinkProperties(connectivity.activeNetwork) ?: return emptyList()
        return properties.linkAddresses.map { IpBlock(it.address, it.prefixLength) }
    }

    /** Names of multicast DNS exist in the local network only, and Android does not look them up without the permission. */
    internal fun isLocalName(host: String): Boolean = host.trimEnd('.').endsWith(".local", ignoreCase = true)

    /**
     * Android's own rule (`ConnectivityService.getLocalNetworkPrefixesForAddress`): with an IPv4
     * address from a private block, the whole block is the local network; with an IPv6 address, its
     * prefix is. [links] are the phone's addresses in the network with their prefix lengths.
     */
    internal fun isLocal(target: InetAddress, links: List<IpBlock>): Boolean = links.any { link ->
        if (link.address is Inet4Address) {
            PRIVATE_BLOCKS.any { it.contains(link.address) && it.contains(target) }
        } else {
            link.length > 0 && link.contains(target)
        }
    }

    private val PRIVATE_BLOCKS = listOf(
        ipv4Block(169, 254, 16),
        ipv4Block(100, 64, 10),
        ipv4Block(10, 0, 8),
        ipv4Block(172, 16, 12),
        ipv4Block(192, 168, 16),
    )

    private fun ipv4Block(first: Int, second: Int, length: Int) =
        IpBlock(InetAddress.getByAddress(byteArrayOf(first.toByte(), second.toByte(), 0, 0)), length)
}

/** An address and how many of its first bits name the network. */
internal class IpBlock(val address: InetAddress, val length: Int) {

    fun contains(other: InetAddress): Boolean {
        val own = address.address
        val others = other.address
        if (own.size != others.size) return false
        return (0 until length).all { bit ->
            val difference = own[bit / 8].toInt() xor others[bit / 8].toInt()
            (difference and (0x80 shr (bit % 8))) == 0
        }
    }
}
