package moe.antimony.hoshi.features.michi

import org.junit.Assert.assertEquals
import org.junit.Test

class MichiAddressTest {
    private fun good(typed: String): String = (MichiAddress.read(typed) as MichiAddress.Good).url

    private fun why(typed: String): String = (MichiAddress.read(typed) as MichiAddress.Bad).why

    @Test
    fun aHostWithoutASchemeIsReadOverHttps() {
        assertEquals("https://michi.example.com", good("michi.example.com"))
        assertEquals("https://michi.example.com", good("  michi.example.com  "))
    }

    @Test
    fun aTrailingSlashAndTheApiPathAreLeftOut() {
        assertEquals("https://michi.example.com", good("https://michi.example.com/"))
        assertEquals("https://michi.example.com", good("https://michi.example.com/api/v1"))
        assertEquals("https://michi.example.com", good("https://michi.example.com/api/v1/"))
    }

    @Test
    fun aPathBeforeTheApiIsKept() {
        assertEquals("https://example.com/michi", good("https://example.com/michi/api/v1/"))
    }

    @Test
    fun theDefaultHttpsPortIsLeftOutAndAnyOtherKept() {
        assertEquals("https://michi.example.com", good("https://michi.example.com:443"))
        assertEquals("https://michi.example.com:8443", good("https://michi.example.com:8443/"))
    }

    @Test
    fun theHostAndSchemeAreKeptLowerCase() {
        assertEquals("https://michi.example.com", good("HTTPS://Michi.Example.COM"))
    }

    @Test
    fun httpIsOnceForThisDeviceOnly() {
        assertEquals("http://127.0.0.1:8080", good("http://127.0.0.1:8080"))
        assertEquals("http://localhost:8080", good("http://localhost:8080/"))
        assertEquals("http://localhost:8080", good("http://LOCALHOST:8080"))
    }

    @Test
    fun httpToAnotherMachineIsRefused() {
        assertEquals(MichiAddress.NOT_HTTPS, why("http://michi.example.com"))
        assertEquals(MichiAddress.NOT_HTTPS, why("http://192.168.1.20:8080"))
    }

    @Test
    fun whatCannotBeAnAddressIsRefused() {
        listOf(
            "",
            "   ",
            "ftp://michi.example.com",
            "https://",
            "https://michi.example.com?x=1",
            "https://michi.example.com/?x=1",
            "https://michi.example.com#top",
            "https://user:secret@michi.example.com",
            "https://michi.example.com:70000",
            "https://michi example.com",
        ).forEach { typed ->
            assertEquals(typed, MichiAddress.LIKE, why(typed))
        }
    }
}
