package com.kshitijai.echoflow.screen

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenMediaValidatorTest {

    private val fakeRoomDb = mapOf(
        "cap_a1b2c3d4e5f6" to 42019L,
        "cap_zero_id_row1" to 0L,
        "cap_negative_row" to -5L
    )

    @Test
    fun resolvesKnownUuidForExactEchoFlowDeepLink() = runTest {
        val resolved = OpenMediaValidator.resolveAllowedMediaStoreId(
            scheme = "echoflow",
            host = "open-media",
            cid = "cap_a1b2c3d4e5f6",
            lookupMediaStoreId = { fakeRoomDb[it] }
        )
        assertEquals(42019L, resolved)
    }

    @Test
    fun rejectsNonPositiveMediaStoreIdsFromDatabase() = runTest {
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "open-media",
                cid = "cap_zero_id_row1",
                lookupMediaStoreId = { fakeRoomDb[it] }
            )
        )
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "open-media",
                cid = "cap_negative_row",
                lookupMediaStoreId = { fakeRoomDb[it] }
            )
        )
    }

    @Test
    fun silentlyDropsUnknownOrMalformedCids() = runTest {
        // Unknown UUID (not in EchoFlow's private Room table)
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "open-media",
                cid = "cap_unknown999999",
                lookupMediaStoreId = { fakeRoomDb[it] }
            )
        )

        // Null or blank cid
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "open-media",
                cid = null,
                lookupMediaStoreId = { 999L }
            )
        )
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "open-media",
                cid = "   ",
                lookupMediaStoreId = { 999L }
            )
        )

        // Path traversal / SQL-ish / malformed UUID
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "open-media",
                cid = "../12345",
                lookupMediaStoreId = { 999L }
            )
        )

        // Too short
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "open-media",
                cid = "short",
                lookupMediaStoreId = { 999L }
            )
        )

        // Wrong scheme or host
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "https",
                host = "open-media",
                cid = "cap_a1b2c3d4e5f6",
                lookupMediaStoreId = { fakeRoomDb[it] }
            )
        )
        assertNull(
            OpenMediaValidator.resolveAllowedMediaStoreId(
                scheme = "echoflow",
                host = "other-host",
                cid = "cap_a1b2c3d4e5f6",
                lookupMediaStoreId = { fakeRoomDb[it] }
            )
        )
    }
}
