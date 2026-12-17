package io.mirr.shynigsy.player.mpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MpvOpeningSeekTest {
    @Test fun unchangedOpeningPositionNeedsNoExtraSeek() {
        assertNull(deferredOpeningSeek(false, 15_000, 15_000))
    }

    @Test fun changedPositionIsAppliedAfterOpening() {
        assertEquals(35_000L, deferredOpeningSeek(false, 15_000, 35_000))
    }

    @Test fun backwardSeekToStartIsPreserved() {
        assertEquals(0L, deferredOpeningSeek(false, 15_000, 0))
    }

    @Test fun serverConversionUsesItsOwnReloadPath() {
        assertNull(deferredOpeningSeek(true, 15_000, 35_000))
    }
}
