package dev.keycode.app.data

import androidx.compose.runtime.Immutable

@Immutable
data class RemoteHostSnapshot(
    val host: ConnectionCredentials,
    val online: Boolean = false,
    val connecting: Boolean = false,
    val latencyMs: Long? = null,
    val hostname: String = host.hostname,
    val projects: List<ProjectRecord> = emptyList(),
    val threads: List<ThreadSummary> = emptyList(),
    val lastError: String? = null,
    val updatedAtMs: Long = 0L,
) {
    val displayName: String
        get() = host.label.takeIf { it.isNotBlank() }
            ?: hostname.takeIf { it.isNotBlank() }
            ?: host.hostname.takeIf { it.isNotBlank() }
            ?: host.baseUrl.removePrefix("https://").removePrefix("http://").substringBefore("/")

    val activeThreads: List<ThreadSummary>
        get() = threads.filter { it.archivedAt.isNullOrBlank() }

    val runningCount: Int
        get() = threads.count { it.archivedAt.isNullOrBlank() && it.status == "running" }

    val attentionCount: Int
        get() = threads.count {
            it.archivedAt.isNullOrBlank() &&
                (it.pendingRequest != null || it.status == "waiting" || it.status == "error")
        }
}

@Immutable
data class MultiHostFleetTotals(
    val totalHosts: Int,
    val onlineHosts: Int,
    val peerRunningCount: Int,
    val peerAttentionCount: Int,
)

fun applyPeerShellSnapshot(
    current: RemoteHostSnapshot,
    incomingThreads: List<ThreadSummary>,
    nowMs: Long,
): RemoteHostSnapshot =
    current.copy(
        online = true,
        connecting = false,
        threads = incomingThreads.filter { it.archivedAt.isNullOrBlank() },
        lastError = null,
        updatedAtMs = nowMs,
    )

fun applyPeerThreadUpdated(
    current: RemoteHostSnapshot,
    updated: ThreadSummary,
    nowMs: Long,
): RemoteHostSnapshot {
    val nextThreads = if (!updated.archivedAt.isNullOrBlank()) {
        current.threads.filterNot { it.id == updated.id }
    } else if (current.threads.any { it.id == updated.id }) {
        current.threads.map { if (it.id == updated.id) updated else it }
    } else {
        listOf(updated) + current.threads
    }
    return current.copy(
        online = true,
        connecting = false,
        threads = nextThreads,
        lastError = null,
        updatedAtMs = nowMs,
    )
}

fun applyPeerUiRequest(
    current: RemoteHostSnapshot,
    threadId: String,
    request: PendingUiRequest?,
    nowMs: Long,
): RemoteHostSnapshot {
    val nextThreads = current.threads.map { t ->
        if (t.id == threadId) t.copy(pendingRequest = request) else t
    }
    return current.copy(
        threads = nextThreads,
        updatedAtMs = nowMs,
    )
}

fun prioritizePeerThreads(
    threads: List<ThreadSummary>,
    limit: Int = 3,
): List<ThreadSummary> {
    if (limit <= 0) return emptyList()
    return threads
        .asSequence()
        .filter { it.archivedAt.isNullOrBlank() }
        .sortedWith(
            compareByDescending<ThreadSummary> { it.pendingRequest != null }
                .thenByDescending { it.status == "running" }
                .thenByDescending { it.status == "waiting" || it.status == "error" }
                .thenByDescending { it.updatedAt },
        )
        .take(limit)
        .toList()
}

fun computeFleetTotals(
    savedHostsCount: Int,
    activeOnline: Boolean,
    peerSnapshots: Map<String, RemoteHostSnapshot>,
): MultiHostFleetTotals {
    val peerOnline = peerSnapshots.values.count { it.online }
    val total = maxOf(savedHostsCount, peerSnapshots.size + if (savedHostsCount > 0) 1 else 0)
    return MultiHostFleetTotals(
        totalHosts = total,
        onlineHosts = (if (activeOnline) 1 else 0) + peerOnline,
        peerRunningCount = peerSnapshots.values.sumOf { it.runningCount },
        peerAttentionCount = peerSnapshots.values.sumOf { it.attentionCount },
    )
}

fun mergePendingJoinRequests(
    current: List<PendingHostJoinRequest>,
    host: ConnectionCredentials,
    hostDisplayName: String,
    incoming: List<DeviceJoinRequestDto>,
): List<PendingHostJoinRequest> {
    val hostKey = host.environmentId.ifBlank { host.baseUrl }
    val others = current.filterNot {
        (it.host.environmentId.ifBlank { it.host.baseUrl }) == hostKey
    }
    val nextForHost = incoming
        .asSequence()
        .filter { it.status == "pending" && it.id.isNotBlank() }
        .distinctBy { it.id }
        .map { req ->
            PendingHostJoinRequest(
                host = host,
                hostDisplayName = hostDisplayName.ifBlank {
                    host.label.ifBlank { host.hostname.ifBlank { host.baseUrl } }
                },
                request = req,
            )
        }
        .toList()
    return (others + nextForHost).sortedByDescending { it.request.createdAt }
}
