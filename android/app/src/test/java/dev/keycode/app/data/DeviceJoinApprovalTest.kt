package dev.keycode.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceJoinApprovalTest {

    private val hostA = ConnectionCredentials(
        baseUrl = "http://100.64.0.10:3888",
        accessToken = "kc_a",
        environmentId = "env-a",
        hostname = "workstation-a",
        label = "主力台式机",
    )

    private val hostB = ConnectionCredentials(
        baseUrl = "http://100.64.0.20:3888",
        accessToken = "kc_b",
        environmentId = "env-b",
        hostname = "macbook-b",
    )

    @Test
    fun mergePendingJoinRequestsIsolatesHostsDeduplicatesAndFiltersNonPending() {
        val reqA1 = DeviceJoinRequestDto(
            id = "djr_1",
            deviceLabel = "iPad Safari",
            verificationCode = "123-456",
            status = "pending",
            createdAt = "2027-01-01T10:00:00Z",
        )
        val reqA2Denied = DeviceJoinRequestDto(
            id = "djr_2",
            deviceLabel = "Unknown",
            verificationCode = "999-000",
            status = "denied",
            createdAt = "2027-01-01T10:01:00Z",
        )
        val reqB1 = DeviceJoinRequestDto(
            id = "djr_3",
            deviceLabel = "Pixel 9",
            verificationCode = "482-917",
            status = "pending",
            createdAt = "2027-01-01T10:05:00Z",
        )

        val step1 = mergePendingJoinRequests(
            current = emptyList(),
            host = hostA,
            hostDisplayName = "主力台式机",
            incoming = listOf(reqA1, reqA1, reqA2Denied),
        )
        assertEquals(1, step1.size)
        assertEquals("djr_1", step1.first().request.id)
        assertEquals("主力台式机", step1.first().hostDisplayName)

        val step2 = mergePendingJoinRequests(
            current = step1,
            host = hostB,
            hostDisplayName = "",
            incoming = listOf(reqB1),
        )
        assertEquals(2, step2.size)
        // Newest first (hostB at 10:05 before hostA at 10:00)
        assertEquals("djr_3", step2[0].request.id)
        assertEquals("macbook-b", step2[0].hostDisplayName)
        assertEquals("djr_1", step2[1].request.id)

        // Clearing hostA keeps hostB intact
        val step3 = mergePendingJoinRequests(
            current = step2,
            host = hostA,
            hostDisplayName = "主力台式机",
            incoming = emptyList(),
        )
        assertEquals(1, step3.size)
        assertEquals("djr_3", step3.first().request.id)

        val step4 = mergePendingJoinRequests(
            current = step3,
            host = hostB,
            hostDisplayName = "macbook-b",
            incoming = emptyList(),
        )
        assertTrue(step4.isEmpty())
    }
}
