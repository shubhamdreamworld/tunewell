package app.tunewell

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

data class EqPreset(val name: String, val levels: List<Int>)

data class EqInfo(
    val bandFreqsHz: List<Int>,
    val minLevel: Int,
    val maxLevel: Int,
    val presets: List<EqPreset>,
    val hasBass: Boolean,
    val hasVirtualizer: Boolean,
)

/**
 * In-process state the service publishes for the UI that a MediaController cannot carry
 * (lyrics, equalizer capabilities, playback errors). Service and activity share one process.
 */
object PlaybackBus {
    val lyrics = MutableStateFlow<Lyrics?>(null)
    val lyricsLoading = MutableStateFlow(false)
    val eqInfo = MutableStateFlow<EqInfo?>(null)
    val audioSessionId = MutableStateFlow(0)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Bumped when the library changes (tag edit, scan) so the service reloads its copy. */
    val libraryVersion = MutableStateFlow(0)
}
