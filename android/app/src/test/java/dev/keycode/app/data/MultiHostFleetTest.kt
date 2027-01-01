package dev.keycode.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiHostFleetTest {

    private fun makeHost(
        envId: String,
        hostname: String,
        label: String = "",
        baseUrl: String = "http://10.0.0.2:3888",
    ) = ConnectionCredentials(
        baseUrl = baseUrl,
        accessToken = "kc_token_$envId",
        environmentId = envId,
        hostname = hostname,
        label = label,
    )

    private fun makeThread(
        id: String,
        status: String = "idle",
        updatedAt: String = "2027-01-01T10:00:00.000Z",
        archivedAt: String? = null,
        pending: PendingUiRequest? = null,
    ) = ThreadSummary(
        id = id,
        projectId = "proj-1",
        projectName = "keycode",
        title = "Thread $id",
        cwd = "/work/keycode",
        status = status,
        pendingRequest = pending,
        archivedAt = archivedAt,
        updatedAt = updatedAt,
        createdAt = "2027-01-01T09:00:00.000Z",
    )

    @Test
    fun `prioritizePeerThreads ranks pending approval then running then waiting then recency and skips archived`() {
        val pendingReq = PendingUiRequest(
            id = "req-1",
            threadId = "t-approve",
            method = "confirm",
            title = "Run deploy?",
            createdAt = "2027-01-01T10:01:00.000Z",
        )
        val threads = listOf(
            makeThread("t-archived", status = "running", updatedAt = "2027-01-01T12:00:00.000Z", archivedAt = "2027-01-01T12:00:00.000Z"),
            makeThread("t-idle-new", status = "idle", updatedAt = "2027-01-01T11:30:00.000Z"),
            makeThread("t-idle-old", status = "idle", updatedAt = "2027-01-01T08:00:00.000Z"),
            makeThread("t-run", status = "running", updatedAt = "2027-01-01T10:20:00.000Z"),
            makeThread("t-approve", status = "waiting", updatedAt = "2027-01-01T09:10:00.000Z", pending = pendingReq),
        )

        val top = prioritizePeerThreads(threads, limit = 3)
        assertEquals(listOf("t-approve", "t-run", "t-idle-new"), top.map { it.id })
    }

    @Test
    fun `peer snapshot mutations update running, attention, ui requests, and archive filtering cleanly`() {
        val host = makeHost("env-gpu", "gpu-box", label = "GPU 工作站")
        var snap = RemoteHostSnapshot(host = host, connecting = true)
        assertEquals("GPU 工作站", snap.displayName)
        assertFalse(snap.online)

        val t1 = makeThread("t1", status = "running", updatedAt = "2027-01-01T10:00:00.000Z")
        val t2 = makeThread("t2", status = "idle", updatedAt = "2027-01-01T10:05:00.000Z")
        val tArchived = makeThread("t3", status = "idle", archivedAt = "2027-01-01T10:06:00.000Z")

        snap = applyPeerShellSnapshot(snap, listOf(t1, t2, tArchived), nowMs = 1000L)
        assertTrue(snap.online)
        assertFalse(snap.connecting)
        assertEquals(2, snap.threads.size)
        assertEquals(1, snap.runningCount)
        assertEquals(0, snap.attentionCount)

        val req = PendingUiRequest(
            id = "ui-1",
            threadId = "t2",
            method = "confirm",
            title = "Approve?",
            createdAt = "2027-01-01T10:07:00.000Z",
        )
        snap = applyPeerUiRequest(snap, "t2", req, nowMs = 2000L)
        assertEquals(1, snap.attentionCount)

        snap = applyPeerUiRequest(snap, "t2", null, nowMs = 2500L)
        assertEquals(0, snap.attentionCount)
        assertNull(snap.threads.first { it.id == "t2" }.pendingRequest)

        snap = applyPeerThreadUpdated(snap, t1.copy(archivedAt = "2027-01-01T10:08:00.000Z"), nowMs = 3000L)
        assertEquals(listOf("t2"), snap.threads.map { it.id })
        assertEquals(0, snap.runningCount)
    }

    @Test
    fun `computeFleetTotals aggregates active and peer host online and active counts`() {
        val peer1 = RemoteHostSnapshot(
            host = makeHost("env-2", "server-a"),
            online = true,
            threads = listOf(
                makeThread("a1", status = "running"),
                makeThread("a2", status = "waiting"),
            ),
        )
        val peer2 = RemoteHostSnapshot(
            host = makeHost("env-3", "server-b"),
            online = false,
            threads = listOf(makeThread("b1", status = "idle")),
        )

        val totals = computeFleetTotals(
            savedHostsCount = 3,
            activeOnline = true,
            peerSnapshots = mapOf("env-2" to peer1, "env-3" to peer2),
        )
        assertEquals(3, totals.totalHosts)
        assertEquals(2, totals.onlineHosts)
        assertEquals(1, totals.peerRunningCount)
        assertEquals(1, totals.peerAttentionCount)
    }
}
