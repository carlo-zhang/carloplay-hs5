package com.shilapi.xcertplay.hud

/** Next-turn instruction for the dashboard overlay. Icons use the AMap NEW_ICON vocabulary. */
data class ClusterTurnGuidance(
    val icon: Int,
    val roundaboutExit: Int,
    /** Null while a maneuver is known but the iPhone has not provided a distance. */
    val distanceMeters: Int?,
    val road: String,
    /** Route-level arrival/duration/distance for the info strip below the card. */
    val arrivalEpochSeconds: Long? = null,
    val remainingSeconds: Long? = null,
    val remainingMeters: Long? = null,
) {
    companion object {
        internal fun from(apple: BydAppleManeuver): ClusterTurnGuidance {
            val frame = BydClusterFrame.from(apple)
            return ClusterTurnGuidance(
                frame.icon, frame.roundaboutExit, apple.distanceMeters, apple.road,
                apple.arrivalEpochSeconds, apple.remainingSeconds, apple.remainingMeters,
            )
        }

        internal fun from(frame: BydClusterFrame): ClusterTurnGuidance {
            return ClusterTurnGuidance(frame.icon, frame.roundaboutExit, frame.distanceMeters, frame.road)
        }
    }
}
