package org.mudlet.android.data

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mudlet.android.protocol.MapFileState
import org.mudlet.android.ui.MapFileClient
import org.mudlet.android.ui.game.DroppedFiles
import org.mudlet.android.ui.game.ReplayFiles
import org.mudlet.android.ui.profiles.ImportState
import org.mudlet.android.ui.profiles.checkProfile
import org.mudlet.android.ui.profiles.exportProfile

/** A file another app's provider fails to hand over is a failure the player is told of, never a crash. */
@RunWith(AndroidJUnit4::class)
class OtherAppsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    // Else each test below would pass on a provider never reached, whose file Android says it cannot find
    @Test
    fun theProviderIsReachedAndFails() {
        assertThrows(IllegalStateException::class.java) { context.contentResolver.openInputStream(FAILING) }
    }

    @Test
    fun anExportToAProviderThatFailsSaysWhy() {
        assertNotNull(exportProfile(context, "Failing", FAILING))
    }

    @Test
    fun anImportFromAProviderThatFailsSaysWhy() {
        assertTrue(checkProfile(context, FAILING) is ImportState.Failed)
    }

    @Test
    fun aReplayFromAProviderThatFailsIsNotCopied() {
        assertNull(ReplayFiles.copyPicked(context, FAILING))
    }

    @Test
    fun aDropFromAProviderThatFailsIsNotCopied() {
        assertNull(DroppedFiles.copy(context, listOf(FAILING)))
    }

    @Test
    fun aMapFileFromAProviderThatFailsEndsAsFailed() {
        var files: MapFileClient? = null
        instrumentation.runOnMainSync {
            files = MapFileClient(context) { true }.apply { load(FAILING) }
        }
        val deadline = System.currentTimeMillis() + WAIT_MS
        var state: MapFileClient.State? = null
        while (System.currentTimeMillis() < deadline) {
            instrumentation.runOnMainSync { state = files!!.state }
            if (state is MapFileClient.State.Ended) break
            Thread.sleep(20)
        }
        assertEquals(MapFileState.FAILED, (state as? MapFileClient.State.Ended)?.outcome)
    }

    companion object {
        const val WAIT_MS = 10_000L

        // FailingProvider's, in the test APK's manifest
        val FAILING: Uri = Uri.parse("content://org.mudlet.android.test.failing/picked")
    }
}
