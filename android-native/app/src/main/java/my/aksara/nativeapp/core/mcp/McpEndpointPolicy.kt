package my.aksara.nativeapp.core.mcp

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import okhttp3.Dns

/**
 * MCP endpoints are an SSRF boundary. Production connections must be HTTPS and resolve only
 * to globally routable addresses. Loopback HTTP is allowed solely in debug builds for fixtures.
 */
internal object McpEndpointPolicy {
    private val localNames = setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")

    fun validate(endpoint: String, allowLocalDevelopment: Boolean): URI {
        require(endpoint.length in 1..2048) { "MCP endpoint is missing or too long." }
        val uri = URI(endpoint)
        val host = uri.host?.trim('[', ']')?.lowercase()
            ?: throw IllegalArgumentException("MCP endpoint must include a valid host.")
        require(uri.userInfo == null && uri.fragment == null) {
            "MCP endpoint cannot contain credentials or a fragment."
        }
        require(uri.port == -1 || uri.port in 1..65535) { "MCP endpoint port is invalid." }
        val local = host in localNames || isIpLiteral(host) && !isPublicAddress(InetAddress.getByName(host))
        if (local) {
            require(allowLocalDevelopment && uri.scheme.equals("http", true)) {
                "Local MCP endpoints are permitted only over HTTP in debug builds."
            }
        } else {
            require(uri.scheme.equals("https", true)) {
                "MCP endpoint must use HTTPS."
            }
        }
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true))
        require(uri.rawQuery == null) { "MCP endpoint query parameters are not allowed; use the encrypted bearer-token field." }
        return uri
    }

    fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress) return false
        val bytes = address.address
        if (address is Inet4Address) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            val c = bytes[2].toInt() and 0xff
            return when {
                a == 0 || a == 10 || a == 127 || a >= 224 -> false
                a == 100 && b in 64..127 -> false
                a == 169 && b == 254 -> false
                a == 172 && b in 16..31 -> false
                a == 192 && (b == 0 || b == 168) -> false
                a == 192 && b == 0 && c == 2 -> false
                a == 198 && (b == 18 || b == 19 || b == 51 && c == 100) -> false
                a == 203 && b == 0 && c == 113 -> false
                else -> true
            }
        }
        if (address is Inet6Address) {
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            if ((first and 0xfe) == 0xfc) return false // Unique-local fc00::/7.
            if (first == 0xfe && (second and 0xc0) == 0x80) return false // Link-local.
            if (first == 0xff) return false
            if (bytes.take(4).all { it == 0.toByte() } &&
                (bytes.drop(4).all { it == 0.toByte() } ||
                    bytes.drop(4).dropLast(1).all { it == 0.toByte() } && bytes.last() == 1.toByte())) return false
            if (first == 0x20 && second == 0x01 &&
                bytes[2] == 0x0d.toByte() && bytes[3] == 0xb8.toByte()) return false // Documentation.
            // Reject IPv4-mapped IPv6 so the embedded address cannot bypass IPv4 checks.
            if (bytes.take(10).all { it == 0.toByte() } &&
                bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()) {
                return isPublicAddress(InetAddress.getByAddress(bytes.copyOfRange(12, 16)))
            }
        }
        return true
    }

    private fun isIpLiteral(host: String): Boolean =
        host.contains(':') || host.matches(Regex("[0-9.]+"))

    fun dns(allowLocalDevelopment: Boolean): Dns = Dns { host ->
        val normalized = host.trim('[', ']').lowercase()
        if (allowLocalDevelopment && normalized in localNames) {
            return@Dns Dns.SYSTEM.lookup(host)
        }
        val addresses = InetAddress.getAllByName(host).toList()
        require(addresses.isNotEmpty() && addresses.all(::isPublicAddress)) {
            "MCP endpoint resolves to a non-public or reserved network address."
        }
        addresses
    }
}
