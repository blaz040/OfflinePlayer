package com.offlineplayer.core.player

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks

data class TrackOption(
    val id: String,
    val label: String,
    val selected: Boolean,
    val group: Tracks.Group?,
    val trackIndex: Int,
)

object PlayerTrackHelper {
    fun extractTracks(player: Player, trackType: Int): List<TrackOption> {
        val result = mutableListOf<TrackOption>()
        if (trackType == C.TRACK_TYPE_TEXT) {
            val anySelected = player.currentTracks.groups.any { it.type == trackType && it.isSelected }
            result.add(TrackOption(id = "off", label = "Off", selected = !anySelected, group = null, trackIndex = -1))
        }
        player.currentTracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type != trackType) return@forEachIndexed
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val label = listOfNotNull(
                    format.label,
                    format.language?.uppercase(),
                    format.sampleMimeType?.substringAfter('/'),
                ).distinct().joinToString(" · ").ifBlank { "Track ${groupIdx + 1}.${i + 1}" }
                result.add(
                    TrackOption(
                        id = "$groupIdx:$i",
                        label = label,
                        selected = group.isTrackSelected(i),
                        group = group,
                        trackIndex = i,
                    )
                )
            }
        }
        return result
    }

    fun selectTrack(player: Player, trackType: Int, option: TrackOption) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (option.group == null) {
            builder.setTrackTypeDisabled(trackType, true)
            builder.clearOverridesOfType(trackType)
        } else {
            builder.setTrackTypeDisabled(trackType, false)
            builder.setOverrideForType(
                TrackSelectionOverride(option.group.mediaTrackGroup, listOf(option.trackIndex))
            )
        }
        player.trackSelectionParameters = builder.build()
    }
}
