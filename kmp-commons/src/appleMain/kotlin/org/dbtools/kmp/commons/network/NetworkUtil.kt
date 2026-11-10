@file:Suppress("unused")

package org.dbtools.kmp.commons.network

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import platform.Network.nw_path_get_status
import platform.Network.nw_path_is_constrained
import platform.Network.nw_path_is_expensive
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_t
import platform.Network.nw_path_uses_interface_type
import platform.Network.nw_interface_type_cellular
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Apple (iOS/macOS) implementation of NetworkUtil.
 * Uses the Network framework's NWPathMonitor for connectivity status.
 *
 * The monitors deliver their paths on a private serial queue, not the main queue, so a status never waits for a busy
 * (or blocked) main thread. NWPathMonitor reports the current path asynchronously after it starts, so a check made
 * before that first path arrives waits for it, up to [FIRST_PATH_TIMEOUT], rather than answering "not connected". Only
 * the first wait can time out: until a path arrives, later checks answer "not connected" at once.
 */
@OptIn(ExperimentalForeignApi::class)
actual class NetworkUtil internal constructor(
    private val firstPathTimeout: Duration,
    startMonitor: Boolean,
) {

    constructor() : this(FIRST_PATH_TIMEOUT, startMonitor = true)

    private val pathMonitor = nw_path_monitor_create()

    // Signaled once, by the first path; each waiter signals it again on its way out, so any other caller waiting at the
    // same time also wakes
    private val firstPathDelivered = dispatch_semaphore_create(0)

    @Volatile
    private var currentPath: nw_path_t = null

    // Set when a wait for the first path times out, so that a monitor that never reports doesn't stall every check
    @Volatile
    private var firstPathTimedOut = false

    init {
        nw_path_monitor_set_queue(pathMonitor, monitorQueue)
        nw_path_monitor_set_update_handler(pathMonitor) { path ->
            // The handler runs on the serial monitorQueue, so only one call can see the first path
            val isFirstPath = currentPath == null
            currentPath = path
            if (isFirstPath) {
                dispatch_semaphore_signal(firstPathDelivered)
            }
        }
        if (startMonitor) {
            nw_path_monitor_start(pathMonitor)
        }
    }

    /**
     * Checks if the device is connected to the internet.
     *
     * Right after this instance is created, waits up to [FIRST_PATH_TIMEOUT] for NWPathMonitor's first path; returns
     * false if none arrives in that time.
     *
     * @param allowMobileNetwork If false, returns false when only cellular data is available
     * @return true if connected to the internet
     */
    actual fun isConnected(allowMobileNetwork: Boolean): Boolean {
        val path = awaitPath() ?: return false
        val status = nw_path_get_status(path)

        if (status != nw_path_status_satisfied) {
            return false
        }

        if (!allowMobileNetwork && nw_path_uses_interface_type(path, nw_interface_type_cellular)) {
            return false
        }

        return true
    }

    /**
     * Checks if the active network is metered/expensive.
     * On Apple platforms, this corresponds to "expensive" paths (cellular, personal hotspot).
     *
     * Right after this instance is created, waits up to [FIRST_PATH_TIMEOUT] for NWPathMonitor's first path; returns
     * false if none arrives in that time.
     *
     * @return true if the network is expensive/constrained
     */
    actual fun isActiveNetworkMetered(): Boolean {
        val path = awaitPath() ?: return false
        return nw_path_is_expensive(path) || nw_path_is_constrained(path)
    }

    /**
     * Returns a Flow that emits ConnectionInfo whenever network connectivity changes.
     */
    actual fun connectionInfoFlow(): Flow<ConnectionInfo> = callbackFlow {
        val monitor = nw_path_monitor_create()

        nw_path_monitor_set_queue(monitor, monitorQueue)
        nw_path_monitor_set_update_handler(monitor) { path ->
            val status = nw_path_get_status(path)
            val isConnected = status == nw_path_status_satisfied
            val isMetered = nw_path_is_expensive(path) || nw_path_is_constrained(path)
            // Non-blocking send: the handler runs on the serial monitor queue, and the CONFLATED
            // buffer always accepts (dropping any stale value), so we never block the queue.
            trySend(ConnectionInfo(isConnected, isMetered))
        }
        nw_path_monitor_start(monitor)

        awaitClose {
            nw_path_monitor_cancel(monitor)
        }
    }.buffer(Channel.CONFLATED)

    /**
     * Cancels the long-lived path monitor started in [init]. Call this when the instance is no
     * longer needed to avoid leaking the monitor and its dispatch queue handler.
     */
    actual fun close() {
        nw_path_monitor_cancel(pathMonitor)
    }

    private fun awaitPath(): nw_path_t {
        currentPath?.let { return it }
        if (firstPathTimedOut) return null

        val deadline = dispatch_time(DISPATCH_TIME_NOW, firstPathTimeout.inWholeNanoseconds)
        if (dispatch_semaphore_wait(firstPathDelivered, deadline) == 0L) {
            dispatch_semaphore_signal(firstPathDelivered)
        } else {
            firstPathTimedOut = true
            Logger.w { "NetworkUtil: no network path after $firstPathTimeout, reporting not connected" }
        }
        return currentPath
    }

    internal companion object {
        /** How long a check waits for NWPathMonitor's first path, which normally arrives within a few milliseconds */
        val FIRST_PATH_TIMEOUT = 500.milliseconds

        // One serial queue shared by every monitor: the handlers only store a path or send to a channel
        private val monitorQueue = dispatch_queue_create("org.dbtools.kmp.commons.network.NetworkUtil", null)
    }
}
