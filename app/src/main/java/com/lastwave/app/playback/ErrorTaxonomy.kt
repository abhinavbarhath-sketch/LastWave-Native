package com.lastwave.app.playback

/**
 * Translates raw network, ExoPlayer, and local-decoder errors into a plain-English
 * cause and a single concrete recovery action so users never have to decode HTTP status codes.
 */
object ErrorTaxonomy {

    enum class ActionKind {
        NONE,
        RE_AUTH_YOUTUBE,
        TURN_OFF_OFFLINE_MODE,
        REPAIR_DOWNLOAD,
        RETRY_PLAYBACK,
    }

    data class ErrorExplanation(
        val category: String,
        val title: String,
        val plainCause: String,
        val actionLabel: String?,
        val actionKind: ActionKind,
    )

    fun explain(rawError: String?, isOfflineMode: Boolean = false): ErrorExplanation {
        val text = rawError.orEmpty().trim()
        val lower = text.lowercase()

        if (isOfflineMode || lower.contains("offline mode")) {
            return ErrorExplanation(
                category = "OFFLINE_MODE",
                title = "Offline Mode active",
                plainCause = "This track isn't saved on your device yet, and Offline Mode blocks streaming.",
                actionLabel = "Turn off Offline Mode",
                actionKind = ActionKind.TURN_OFF_OFFLINE_MODE,
            )
        }

        return when {
            lower.contains("age") && (lower.contains("restrict") || lower.contains("sign")) ->
                ErrorExplanation(
                    category = "AGE_RESTRICTED",
                    title = "Age-restricted track",
                    plainCause = "YouTube requires an active YouTube Music sign-in to play age-restricted audio.",
                    actionLabel = "Check YouTube login",
                    actionKind = ActionKind.RE_AUTH_YOUTUBE,
                )

            lower.contains("401") || lower.contains("unauth") || lower.contains("cookie") || lower.contains("login_required") ->
                ErrorExplanation(
                    category = "AUTH_EXPIRED",
                    title = "Session expired",
                    plainCause = "Your account credentials expired or were rejected by the service.",
                    actionLabel = "Sign in again",
                    actionKind = ActionKind.RE_AUTH_YOUTUBE,
                )

            lower.contains("403") || lower.contains("forbidden") || lower.contains("expired url") ->
                ErrorExplanation(
                    category = "STREAM_FORBIDDEN",
                    title = "Stream link expired",
                    plainCause = "YouTube rejected or expired this temporary audio stream URL (HTTP 403).",
                    actionLabel = "Retry fresh stream",
                    actionKind = ActionKind.RETRY_PLAYBACK,
                )

            lower.contains("corrupt") || lower.contains("fake lossless") || lower.contains("header") || lower.contains("unrecognizedinputformat") ->
                ErrorExplanation(
                    category = "CORRUPT_FILE",
                    title = "Damaged audio file",
                    plainCause = "The saved local file is incomplete, silent, or damaged.",
                    actionLabel = "Repair or re-download",
                    actionKind = ActionKind.REPAIR_DOWNLOAD,
                )

            lower.contains("timeout") || lower.contains("timed out") || lower.contains("unknownhost") || lower.contains("connect") || lower.contains("network") ->
                ErrorExplanation(
                    category = "NETWORK",
                    title = "Connection interrupted",
                    plainCause = "Couldn't reach the server cleanly. Check Wi-Fi or mobile data and retry.",
                    actionLabel = "Retry playback",
                    actionKind = ActionKind.RETRY_PLAYBACK,
                )

            text.isBlank() ->
                ErrorExplanation(
                    category = "UNKNOWN",
                    title = "Playback stopped",
                    plainCause = "Playback encountered an unexpected error.",
                    actionLabel = "Retry playback",
                    actionKind = ActionKind.RETRY_PLAYBACK,
                )

            else ->
                ErrorExplanation(
                    category = "PLAYBACK",
                    title = "Couldn't play track",
                    plainCause = text.take(180),
                    actionLabel = "Retry playback",
                    actionKind = ActionKind.RETRY_PLAYBACK,
                )
        }
    }
}
