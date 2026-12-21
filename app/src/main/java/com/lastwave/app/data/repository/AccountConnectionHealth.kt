package com.lastwave.app.data.repository

/**
 * Unified connection-health view across LastWave's external services so Settings can
 * show connected, guest/anonymous, or pending-retry status without opening each sub-screen.
 */
object AccountConnectionHealth {

    enum class Status {
        CONNECTED,
        GUEST_OR_OPTIONAL,
        ATTENTION_NEEDED,
    }

    data class ServiceStatus(
        val service: String,
        val status: Status,
        val summary: String,
    )

    data class SnapshotInput(
        val youtubeSignedIn: Boolean,
        val youtubeAccountLabel: String?,
        val lastFmUsername: String?,
        val listenBrainzConnected: Boolean,
        val libreFmUsername: String?,
        val spotifyLinked: Boolean,
        val pendingScrobbleCount: Int,
        val offlineModeEnabled: Boolean,
    )

    fun evaluate(input: SnapshotInput): List<ServiceStatus> {
        val ytStatus = when {
            input.offlineModeEnabled -> ServiceStatus(
                service = "YouTube Music",
                status = Status.GUEST_OR_OPTIONAL,
                summary = "Offline Mode enabled (network paused)",
            )
            input.youtubeSignedIn -> ServiceStatus(
                service = "YouTube Music",
                status = Status.CONNECTED,
                summary = input.youtubeAccountLabel?.takeIf { it.isNotBlank() }
                    ?: "Signed in",
            )
            else -> ServiceStatus(
                service = "YouTube Music",
                status = Status.GUEST_OR_OPTIONAL,
                summary = "Guest browsing (sign in for cloud library & age-restricted tracks)",
            )
        }

        val lfmStatus = if (!input.lastFmUsername.isNullOrBlank()) {
            val status = if (input.pendingScrobbleCount > 0) {
                Status.ATTENTION_NEEDED
            } else {
                Status.CONNECTED
            }
            val suffix = if (input.pendingScrobbleCount > 0) {
                " (${input.pendingScrobbleCount} queued for retry)"
            } else {
                ""
            }
            ServiceStatus(
                service = "Last.fm",
                status = status,
                summary = "Connected as ${input.lastFmUsername}$suffix",
            )
        } else {
            ServiceStatus("Last.fm", Status.GUEST_OR_OPTIONAL, "Not connected")
        }

        val lbStatus = if (input.listenBrainzConnected) {
            ServiceStatus("ListenBrainz", Status.CONNECTED, "Token configured")
        } else {
            ServiceStatus("ListenBrainz", Status.GUEST_OR_OPTIONAL, "Not connected")
        }

        val libreStatus = if (!input.libreFmUsername.isNullOrBlank()) {
            ServiceStatus("Libre.fm", Status.CONNECTED, "Connected as ${input.libreFmUsername}")
        } else {
            ServiceStatus("Libre.fm", Status.GUEST_OR_OPTIONAL, "Not connected")
        }

        val spotifyStatus = if (input.spotifyLinked) {
            ServiceStatus("Spotify", Status.CONNECTED, "Linked for Canvas / playlist import")
        } else {
            ServiceStatus("Spotify", Status.GUEST_OR_OPTIONAL, "Not linked")
        }

        return listOf(ytStatus, lfmStatus, lbStatus, libreStatus, spotifyStatus)
    }
}
