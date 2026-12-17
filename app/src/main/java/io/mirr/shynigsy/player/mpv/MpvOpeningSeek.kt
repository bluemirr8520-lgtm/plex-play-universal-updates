package io.mirr.shynigsy.player.mpv

/** A direct stream may receive a new target after loadfile's start option was set. */
internal fun deferredOpeningSeek(serverConverted: Boolean, openingMs: Long, requestedMs: Long): Long? =
    requestedMs.takeIf { !serverConverted && it != openingMs }
