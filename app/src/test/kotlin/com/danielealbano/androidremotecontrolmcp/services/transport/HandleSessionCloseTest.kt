package com.danielealbano.androidremotecontrolmcp.services.transport

import com.danielealbano.androidremotecontrolmcp.data.repository.AccountSettings
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.websocket.CloseReason
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Checks the close-code mapping in [handleSessionClose] directly: a 4004 close after `welcome`
 *  is a terminal [TransportStatus.Replaced] that clears the local account, while any close before
 *  `welcome` is a transient [TransportStatus.Rejected] that touches no account state. Covers the
 *  mapping the reconnect-loop tests can no longer observe directly (Rejected is transient there). */
class HandleSessionCloseTest {
    private val status = MutableStateFlow<TransportStatus>(TransportStatus.Connecting)

    private fun sessionWith(reason: CloseReason?): DefaultClientWebSocketSession {
        val deferred: CompletableDeferred<CloseReason?> = CompletableDeferred()
        deferred.complete(reason)
        return mockk {
            every { closeReason } returns deferred
        }
    }

    private fun run(
        welcomed: Boolean,
        closeReason: CloseReason?,
    ): Boolean =
        runBlocking {
            val expectAccountCalls = welcomed && closeReason?.code == 4004.toShort()
            val accountSettings = mockk<AccountSettings>(relaxed = true)
            val result = sessionWith(closeReason).handleSessionClose(welcomed, status, accountSettings)
            val expectedCalls = if (expectAccountCalls) 1 else 0
            coVerify(exactly = expectedCalls) { accountSettings.clearAccountId() }
            coVerify(exactly = expectedCalls) { accountSettings.setPendingSignOut(false) }
            result
        }

    @Test
    fun `4004 before welcome returns false, sets Rejected 4004, and touches no account state`() {
        val replaced =
            run(
                welcomed = false,
                closeReason = CloseReason(4004.toShort(), "replaced"),
            )

        assertFalse(replaced)
        assertEquals(
            TransportStatus.Rejected(4004.toShort(), "replaced"),
            status.value,
        )
    }

    @Test
    fun `4001 before welcome returns false, sets Rejected 4001, and touches no account state`() {
        val replaced =
            run(
                welcomed = false,
                closeReason = CloseReason(4001.toShort(), "unsupported protocol_version"),
            )

        assertFalse(replaced)
        assertEquals(
            TransportStatus.Rejected(4001.toShort(), "unsupported protocol_version"),
            status.value,
        )
    }

    @Test
    fun `null close reason before welcome returns false, sets Rejected null, and touches no account state`() {
        val replaced =
            run(
                welcomed = false,
                closeReason = null,
            )

        assertFalse(replaced)
        assertEquals(
            TransportStatus.Rejected(null, "closed before welcome"),
            status.value,
        )
    }

    @Test
    fun `4004 after welcome returns true, sets Replaced, and clears the account state`() {
        val replaced =
            run(
                welcomed = true,
                closeReason = CloseReason(4004.toShort(), "replaced"),
            )

        assertTrue(replaced)
        assertEquals(TransportStatus.Replaced, status.value)
    }

    @Test
    fun `1000 after welcome returns false and leaves the status unchanged`() {
        val replaced =
            run(
                welcomed = true,
                closeReason = CloseReason(1000.toShort(), "normal closure"),
            )

        assertFalse(replaced)
        assertEquals(TransportStatus.Connecting, status.value)
    }
}
