package org.mudlet.android.ui.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionStateTest {
    @Test
    fun aConnectThatEndedBeforeItConnectedIsUnreachable_withTroubleAndNothingToDisconnect() {
        val state = ConnectionState.of(true, "disconnected", unreachable = true)
        assertEquals(ConnectionState.Unreachable, state)
        assertTrue(state.trouble)
        assertFalse(state.live)
        assertFalse(state.canDisconnect)
    }

    @Test
    fun whileMudletTriesAgainByItselfItIsOnlyDisconnected() {
        assertEquals(ConnectionState.Disconnected, ConnectionState.of(true, "disconnected", autoReconnect = true, unreachable = true))
    }

    @Test
    fun aDropOrANewAttemptOutweighsIt() {
        assertEquals(ConnectionState.Lost, ConnectionState.of(true, "disconnected", dropped = true, unreachable = true))
        assertEquals(ConnectionState.Connecting("mud.example.com:23"), ConnectionState.of(true, "connecting mud.example.com:23", unreachable = true))
        assertEquals(ConnectionState.Connected, ConnectionState.of(true, "connected", unreachable = true))
    }
}
