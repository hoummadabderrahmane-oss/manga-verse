package com.mangaverse.app

import com.mangaverse.app.data.remote.CleartextPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the app will talk to over plain HTTP.
 *
 * The owner's backend is plain HTTP on his LAN, and a release build cannot use a build-time domain exception
 * for an address he types in. So the platform policy permits cleartext and this class is the real limit:
 * private addresses only, and only after he turns the switch on.
 */
class CleartextPolicyTest {

    private fun refused(url: String, allow: Boolean) =
        CleartextPolicy.check(url, allow) as CleartextPolicy.Verdict.Refused

    @Test
    fun httpsIsAlwaysAllowed() {
        for (url in listOf("https://mangaverse.example/", "https://192.168.1.24:8443/", "https://10.0.0.5/")) {
            assertTrue(url, CleartextPolicy.check(url, allowInsecure = false) is CleartextPolicy.Verdict.Allowed)
        }
    }

    @Test
    fun privateAddressesAreRecognised() {
        for (host in listOf("192.168.1.24", "10.1.2.3", "172.16.0.9", "172.31.255.1", "127.0.0.1",
            "localhost", "mypc.local", "169.254.10.10", "::1")) {
            assertTrue(host, CleartextPolicy.isPrivateHost(host))
        }
        for (host in listOf("8.8.8.8", "mangadex.org", "172.32.0.1", "192.169.1.1", "11.0.0.1", "", "1.2.3")) {
            assertFalse(host, CleartextPolicy.isPrivateHost(host))
        }
    }

    @Test
    fun plainHttpToTheLanNeedsTheSwitch() {
        val url = "http://192.168.1.24:8000/"
        val off = refused(url, allow = false)
        assertTrue(off.reason, off.reason.contains("Allow plain-HTTP local server"))
        assertTrue(
            "with the switch on it is allowed",
            CleartextPolicy.check(url, allowInsecure = true) is CleartextPolicy.Verdict.Allowed
        )
    }

    @Test
    fun theSwitchNeverAllowsAPublicPlainHttpAddress() {
        val on = refused("http://mangadex.org/", allow = true)
        assertTrue(on.reason, on.reason.contains("local network address"))
        val alsoOn = refused("http://8.8.8.8:8000/", allow = true)
        assertTrue(alsoOn.reason, alsoOn.reason.contains("https://"))
    }

    @Test
    fun rubbishIsRefusedWithAReason() {
        assertTrue(refused("", allow = true).reason.isNotEmpty())
        assertTrue(refused("ftp://192.168.1.2/", allow = true).reason.contains("http"))
    }

    @Test
    fun thePolicyIsWiredIntoTheServerAddressField() {
        // The stored address goes through the policy, so a public http host can never be saved, and a LAN
        // http address cannot be saved until the switch is on.
        val source = java.io.File("src/main/java/com/mangaverse/app/data/remote/CloudSync.kt").readText()
        assertTrue(source.contains("CleartextPolicy.check(normalised, insecureServerAllowed())"))
        assertTrue(source.contains("KEY_ALLOW_INSECURE"))
        // And the WebView keeps its own strictness regardless.
        val browser = java.io.File("src/main/java/com/mangaverse/app/ui/screens/BrowserScreen.kt").readText()
        assertTrue(browser.contains("MIXED_CONTENT_NEVER_ALLOW"))
    }
}
