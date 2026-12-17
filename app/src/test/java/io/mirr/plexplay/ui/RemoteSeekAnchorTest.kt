package io.mirr.plexplay.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteSeekAnchorTest {
    @Test fun staleDecoderClockUsesLastIssuedTarget() {
        val anchor = RemoteSeekAnchor()
        anchor.issued(110_000L, 100L)
        assertEquals(110_000L, anchor.base(100_000L, 350L))
        anchor.issued(120_000L, 400L)
        assertEquals(120_000L, anchor.base(110_000L, 600L))
    }

    @Test fun caughtUpClockBecomesAuthoritative() {
        val anchor = RemoteSeekAnchor()
        anchor.issued(110_000L, 100L)
        assertEquals(110_500L, anchor.base(110_500L, 500L))
        assertEquals(113_000L, anchor.base(113_000L, 1_000L))
    }

    @Test fun oldOrClearedAnchorCannotMaskNewPlaybackPosition() {
        val anchor = RemoteSeekAnchor()
        anchor.issued(110_000L, 100L)
        assertEquals(110_000L, anchor.base(100_000L, 5_100L))
        assertEquals(110_000L, anchor.base(100_000L, 50_100L, buffering = true))
        assertEquals(100_000L, anchor.base(100_000L, 50_101L))
        anchor.issued(110_000L, 6_000L)
        anchor.clear()
        assertEquals(40_000L, anchor.base(40_000L, 6_100L))
    }

    @Test fun missingDecoderClockDoesNotAcknowledgePreview() {
        val anchor = RemoteSeekAnchor()
        anchor.issued(90_000L, 0L)
        assertEquals(90_000L, anchor.baseOrFallback(null, 90_000L, 100L))
        assertEquals(90_000L, anchor.baseOrFallback(100_000L, 90_000L, 200L))
        assertEquals(90_000L, anchor.baseOrFallback(100_000L, 90_000L, 300L))
    }
}
