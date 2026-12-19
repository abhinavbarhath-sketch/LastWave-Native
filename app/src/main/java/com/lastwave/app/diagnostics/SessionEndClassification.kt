package com.lastwave.app.diagnostics

/**
 * Whether an unclean-session marker describes a routine idle background end
 * rather than a session worth filing as a crash.
 *
 * Android reclaims idle background processes constantly; filing each one as
 * a crash drowned real crashes in routine exits. A session counts as routine
 * only when its marker proves it was neither playing nor on screen when the
 * process went away (`playing=false` and `uiVisible=false`, with or without
 * a loaded track). Markers without activity flags — written by older
 * versions — are never routine, so they keep their crash record.
 */
internal fun isRoutineIdleBackgroundEnd(marker: String): Boolean =
    marker.contains("playing=false") && marker.contains("uiVisible=false")
