package com.localmusic.player.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StableVersionTest {
    @Test
    fun comparesVersionComponentsNumerically() {
        assertTrue(StableVersion.parse("0.10.0")!! > StableVersion.parse("0.9.99")!!)
        assertTrue(StableVersion.parse("1.0.0")!! > StableVersion.parse("0.999.999")!!)
        assertTrue(StableVersion.parse("1.2.10")!! > StableVersion.parse("1.2.9")!!)
        assertTrue(StableVersion.parse("2147483648.0.0")!! > StableVersion.parse("2147483647.0.0")!!)
    }

    @Test
    fun tagPrefixDoesNotChangeVersionIdentity() {
        assertEquals(StableVersion.parse("v1.2.3"), StableVersion.parse("1.2.3"))
        assertEquals("1.2.3", StableVersion.parse("v1.2.3").toString())
        assertEquals("0.0.0", StableVersion.parse("0.0.0").toString())
    }

    @Test
    fun rejectsNonStableMalformedAndOverflowingVersions() {
        listOf(
            "", "1", "1.2", "1.2.3.4", "1.2.3-rc.1", "1.2.3+build", "V1.2.3",
            " 1.2.3", "1.2.3\n", "01.2.3", "1.-2.3", "1.2.x", "9223372036854775808.0.0"
        ).forEach { assertNull(it, StableVersion.parse(it)) }
    }
}
