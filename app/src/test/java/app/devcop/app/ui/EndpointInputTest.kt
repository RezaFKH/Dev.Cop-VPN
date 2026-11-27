package app.devcop.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EndpointInputTest {
    @Test
    fun parsesIpv4AndIpv6WithoutResolvingHostnames() {
        assertEquals(
            listOf("162.159.198.1", "2001:db8::1"),
            EndpointInput.parse("162.159.198.1, [2001:db8::1]"),
        )
    }

    @Test
    fun removesDuplicatesAndWhitespace() {
        assertEquals(
            listOf("1.1.1.1", "8.8.8.8"),
            EndpointInput.parse(" 1.1.1.1, 8.8.8.8\n1.1.1.1 "),
        )
    }

    @Test
    fun rejectsEmptyInput() {
        assertThrows(IllegalArgumentException::class.java) { EndpointInput.parse(" , \n ") }
    }

    @Test
    fun rejectsHostnamesPortsAndMalformedAddresses() {
        listOf("warp.example.com", "162.159.198.1:443", "300.1.1.1", "2001::xyz").forEach { input ->
            assertThrows(input, IllegalArgumentException::class.java) { EndpointInput.parse(input) }
        }
    }

    @Test
    fun capsUniqueCandidateCountAt24() {
        val withinLimit = (1..EndpointInput.MAX_CANDIDATES).joinToString(",") { "10.0.0.$it" }
        assertEquals(24, EndpointInput.parse(withinLimit).size)

        val overLimit = (1..(EndpointInput.MAX_CANDIDATES + 1)).joinToString(",") { "10.0.0.$it" }
        assertThrows(IllegalArgumentException::class.java) { EndpointInput.parse(overLimit) }
    }
}
