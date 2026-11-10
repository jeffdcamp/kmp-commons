package org.dbtools.kmp.commons.network

import assertk.assertThat
import assertk.assertions.each
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * Verifies the Apple [NetworkUtil] against the real NWPathMonitor.
 *
 * The host may or may not be online, so the checks compare [NetworkUtil.isConnected] with a monitor's own first path
 * rather than expecting a particular answer. Tests run on the main thread and block it (runBlocking does not drain the
 * main dispatch queue), so they also show that no path waits for the main queue.
 */
class NetworkUtilAppleTest {

    @Test
    fun connectionInfoFlowEmitsWhileTheMainThreadIsBlocked() {
        val info = runBlocking { withTimeout(5.seconds) { NetworkUtil().connectionInfoFlow().first() } }

        // Reaching here is the check: the first path was delivered off the main queue
        println("NetworkUtil first path: $info")
    }

    @Test
    fun isConnectedRightAfterCreationMatchesTheFirstPath() {
        val expected = runBlocking { withTimeout(5.seconds) { NetworkUtil().connectionInfoFlow().first() } }

        val networkUtil = NetworkUtil()
        try {
            // Before the fix this answered false until the first path arrived on the main queue
            assertThat(networkUtil.isConnected()).isEqualTo(expected.isConnected)
            assertThat(networkUtil.isActiveNetworkMetered()).isEqualTo(expected.isMetered)
        } finally {
            networkUtil.close()
        }
    }

    @Test
    fun aCheckWithNoPathWaitsAtMostTheTimeout() {
        val networkUtil = NetworkUtil(firstPathTimeout = 100.milliseconds, startMonitor = false)

        val elapsed = measureTime { assertThat(networkUtil.isConnected()).isFalse() }

        assertThat(elapsed).isGreaterThanOrEqualTo(100.milliseconds)
        assertThat(elapsed).isLessThan(2.seconds)
        networkUtil.close()
    }

    @Test
    fun checksAfterATimedOutWaitAnswerAtOnce() {
        // A long timeout: a second wait for it would show in the time
        val networkUtil = NetworkUtil(firstPathTimeout = 1.seconds, startMonitor = false)
        assertThat(networkUtil.isConnected()).isFalse()

        val elapsed = measureTime {
            assertThat(networkUtil.isConnected()).isFalse()
            assertThat(networkUtil.isActiveNetworkMetered()).isFalse()
        }

        assertThat(elapsed).isLessThan(500.milliseconds)
        networkUtil.close()
    }

    @Test
    fun everyCallerWaitingForTheFirstPathWakes() {
        // A long timeout: a caller left waiting for it (rather than woken by the first path) would show in the time
        val networkUtil = NetworkUtil(firstPathTimeout = 10.seconds, startMonitor = true)
        try {
            val elapsed = runBlocking {
                (1..CONCURRENT_CALLERS).map {
                    async(Dispatchers.Default) { measureTime { networkUtil.isConnected() } }
                }.awaitAll()
            }

            assertThat(elapsed).each { it.isLessThan(5.seconds) }
        } finally {
            networkUtil.close()
        }
    }

    private companion object {
        const val CONCURRENT_CALLERS = 8
    }
}
