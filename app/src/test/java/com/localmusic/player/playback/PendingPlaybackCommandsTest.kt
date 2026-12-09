package com.localmusic.player.playback

import org.junit.Assert.*
import org.junit.Test

class PendingPlaybackCommandsTest {
    @Test fun modeChangesKeepPlayQueuedWhileTheSessionConnects() {
        val commands = PendingPlaybackCommands<() -> Unit>()
        val owner = Any()
        val applied = mutableListOf<String>()
        val play = commands.submit(owner, true) { applied += "play" }
        val shuffle = commands.submit(owner, false) { applied += "shuffle" }
        val repeat = commands.submit(owner, false) { applied += "repeat" }

        listOf(play, shuffle, repeat).forEach { id -> commands.take(id)?.invoke() }

        assertEquals(listOf("play", "shuffle", "repeat"), applied)
    }

    @Test fun laterStopCancelsPendingPlayAndItsQueuedModeChanges() {
        val commands = PendingPlaybackCommands<String>()
        val owner = Any()
        val play = commands.submit(owner, true, "play")
        val shuffle = commands.submit(owner, false, "shuffle")
        val repeat = commands.submit(owner, false, "repeat")
        val stop = commands.submit(owner, true, "stop")

        assertNull(commands.take(play))
        assertNull(commands.take(shuffle))
        assertNull(commands.take(repeat))
        assertEquals("stop", commands.take(stop))
    }

    @Test fun delayedMainPlayCannotOvertakeANewerPreview() {
        val commands = PendingPlaybackCommands<String>()
        val main = commands.submit(Any(), true, "main play")
        val preview = commands.submit(Any(), true, "preview")

        assertNull(commands.take(main))
        assertEquals("preview", commands.take(preview))
        assertNull(commands.take(preview))
    }

    @Test fun previewSwitchThenStopCancelsBothDelayedStarts() {
        val commands = PendingPlaybackCommands<String>()
        val owner = Any()
        val first = commands.submit(owner, true, "preview A")
        val second = commands.submit(owner, true, "preview B")
        val stop = commands.submit(owner, true, "stop")

        assertEquals("stop", commands.take(stop))
        assertNull(commands.take(second))
        assertNull(commands.take(first))
    }

    @Test fun externalTransportInvalidationCancelsAllPendingOwners() {
        val commands = PendingPlaybackCommands<String>()
        val main = commands.submit(Any(), false, "main")
        val preview = commands.submit(Any(), false, "preview")
        commands.invalidate()

        assertFalse(commands.contains(main))
        assertFalse(commands.contains(preview))
        assertNull(commands.take(main))
        assertNull(commands.take(preview))
    }

    @Test fun disposingOldOwnerPreservesNewOwnersPendingWork() {
        val commands = PendingPlaybackCommands<String>()
        val oldOwner = Any()
        val newOwner = Any()
        val newerPreview = commands.submit(newOwner, true, "new preview")
        val oldCleanup = commands.submit(oldOwner, false, "old owner stop")
        commands.cancelOwner(oldOwner)

        assertNull(commands.take(oldCleanup))
        assertEquals("new preview", commands.take(newerPreview))
    }
}
