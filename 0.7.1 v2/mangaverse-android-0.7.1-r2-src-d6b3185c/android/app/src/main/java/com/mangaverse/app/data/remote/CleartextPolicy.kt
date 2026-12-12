package com.mangaverse.app.data.remote

/**
 * What the app will talk to over plain HTTP, and when.
 *
 * The owner runs the backend on his Windows PC on the same Wi-Fi, and that server speaks HTTP, not HTTPS.
 * Android cannot scope a cleartext exception to a host the user types in at runtime: a network security
 * config lists hosts at build time, and a LAN address is only known when he types it. So the release policy
 * permits cleartext at the platform level and this class is the actual limit:
 *
 *  - HTTPS is always allowed;
 *  - plain HTTP is allowed only to a private or loopback address (10/8, 172.16/12, 192.168/16, 127/8,
 *    localhost, *.local, and IPv6 loopback), because those cannot be a public service;
 *  - plain HTTP also requires the user to have turned on "Allow plain-HTTP local server" in Profile, so a
 *    mistyped or malicious address cannot silently downgrade the connection;
 *  - anything else, including http to a public host, is refused with a message that says why.
 *
 * The WebView is separate and stays strict: it never allows mixed content, whatever this says.
 */
object CleartextPolicy {

    sealed class Verdict {
        object Allowed : Verdict()
        data class Refused(val reason: String) : Verdict()
    }

    /** True for addresses that can only be a local network or the device itself. */
    fun isPrivateHost(host: String): Boolean {
        val name = host.trim().lowercase().removeSurrounding("[", "]")
        if (name.isEmpty()) return false
        if (name == "localhost" || name.endsWith(".local") || name == "::1") return true
        val parts = name.split(".")
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it < 0 || it > 255 }) return false
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 10 -> true
            a == 127 -> true
            a == 192 && b == 168 -> true
            a == 172 && b in 16..31 -> true
            a == 169 && b == 254 -> true // link-local, still not a public host
            else -> false
        }
    }

    /**
     * Decides whether this base URL may be used. [allowInsecure] is the user's switch; it never makes a
     * public plain-HTTP address acceptable.
     */
    fun check(url: String, allowInsecure: Boolean): Verdict {
        val text = url.trim()
        if (text.isEmpty()) return Verdict.Refused("Enter the server address")
        val scheme = text.substringBefore("://", "").lowercase()
        if (scheme == "https") return Verdict.Allowed
        if (scheme != "http") {
            return Verdict.Refused("The server address must start with http:// or https://")
        }
        val host = text.removePrefix("http://").substringBefore('/').substringBefore(':')
        if (!isPrivateHost(host)) {
            return Verdict.Refused(
                "Plain http is only allowed to a local network address. Use https:// for " + host + "."
            )
        }
        if (!allowInsecure) {
            return Verdict.Refused(
                "This address is plain http on your local network. Turn on \"Allow plain-HTTP local server\" " +
                    "in Profile first, or use https://."
            )
        }
        return Verdict.Allowed
    }
}
