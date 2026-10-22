package app.tunewell.online

import android.app.Application
import android.app.DownloadManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.tunewell.DownloadEntity
import app.tunewell.Settings
import app.tunewell.TunewellDb
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnlineUi(
    /** null = all sources. */
    val source: SourceId? = null,
    val query: String = "",
    val genre: Genre? = null,
    val results: List<OnlineTrack> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val page: Int = 0,
    val endReached: Boolean = false,
    val errors: List<String> = emptyList(),
    val searched: Boolean = false,
    /** Internet Archive albums opened inline: key -> tracks (null while loading). */
    val expanded: Map<String, List<OnlineTrack>?> = emptyMap(),
    /** Sources that have not answered yet for the current search. */
    val pendingSources: Int = 0,
)

class OnlineViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = TunewellDb.get(app).dao()
    private val settings = Settings.get(app)

    private val _ui = MutableStateFlow(OnlineUi())
    val ui: StateFlow<OnlineUi> = _ui.asStateFlow()

    val downloads: StateFlow<List<DownloadEntity>> = dao.downloads().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val downloadedKeys: StateFlow<Map<String, DownloadEntity>> = dao.downloads()
        .map { l -> l.filter { it.status != DownloadManager.STATUS_FAILED }.associateBy { it.trackKey } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _progress = MutableStateFlow<Map<Long, DownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<Long, DownloadProgress>> = _progress.asStateFlow()

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private var searchJob: Job? = null

    init {
        // Live progress while anything is still downloading.
        viewModelScope.launch {
            while (true) {
                val active = downloads.value.filter { it.status != DownloadManager.STATUS_SUCCESSFUL && it.status != DownloadManager.STATUS_FAILED }
                if (active.isNotEmpty()) {
                    val p = Downloader.progress(getApplication(), active.map { it.downloadId })
                    _progress.value = p
                    p.forEach { (id, pr) ->
                        if (pr.status == DownloadManager.STATUS_SUCCESSFUL || pr.status == DownloadManager.STATUS_FAILED) dao.updateDownloadStatus(id, pr.status)
                    }
                }
                delay(700)
            }
        }
        search()
    }

    fun setSource(id: SourceId?) {
        _ui.update { it.copy(source = id) }
        search()
    }

    fun setQuery(q: String) = _ui.update { it.copy(query = q) }

    fun setGenre(g: Genre?) {
        _ui.update { it.copy(genre = if (it.genre == g) null else g) }
        search()
    }

    // A chosen site wins; otherwise a category may limit itself to the sites that suit it.
    private fun sourceIds(s: OnlineUi) = s.source?.let { listOf(it) }
        ?: s.genre?.sources?.let { allowed -> SourceId.entries.filter { it in allowed } }
        ?: SourceId.entries.toList()

    /**
     * Each source is asked separately and its results appear as soon as it answers, so one
     * slow or failing site never holds up the others.
     */
    fun search() {
        searchJob?.cancel()
        val s = _ui.value
        val ids = sourceIds(s)
        _ui.update { it.copy(loading = true, results = emptyList(), page = 0, endReached = false, errors = emptyList(), expanded = emptyMap(), pendingSources = ids.size) }
        searchJob = viewModelScope.launch {
            val perSource = LinkedHashMap<SourceId, List<OnlineTrack>>()
            ids.map { id ->
                launch {
                    val r = runCatching { Sources.get(id).search(s.query.trim(), s.genre, 0) }
                    // A newer search replaced this one: leave the screen to it.
                    r.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
                    perSource[id] = relevant(r.getOrDefault(emptyList()), s.query)
                    val lists = ids.mapNotNull { perSource[it] }
                    val merged = buildList {
                        val max = lists.maxOfOrNull { it.size } ?: 0
                        for (i in 0 until max) lists.forEach { l -> l.getOrNull(i)?.let(::add) }
                    }
                    _ui.update { u ->
                        val left = u.pendingSources - 1
                        u.copy(
                            results = merged,
                            pendingSources = left,
                            loading = left > 0 && merged.isEmpty(),
                            searched = left == 0 || merged.isNotEmpty(),
                            endReached = left == 0 && merged.isEmpty(),
                            errors = r.exceptionOrNull()?.let { e -> u.errors + "${id.title}: ${friendly(e)}" } ?: u.errors,
                        )
                    }
                }
            }
        }
    }

    /**
     * A typed search shows only results that really contain every word searched for (in the
     * title, artist or album), ignoring case, accents and punctuation. Sources match loosely
     * on tags and descriptions, which is what produced unrelated results before.
     */
    private fun relevant(list: List<OnlineTrack>, query: String): List<OnlineTrack> {
        val words = normalize(query).split(' ').filter { it.length >= 2 }
        if (words.isEmpty()) return list
        return list.filter { t ->
            val hay = " " + normalize("${t.title} ${t.artist} ${t.album.orEmpty()}") + " "
            words.all { w -> hay.contains(w) }
        }
    }

    private fun normalize(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^\p{L}\p{Nd}]+"""), " ")
            .trim()

    private fun friendly(e: Throwable): String = when {
        e.message?.contains("429") == true -> "busy right now, try again in a minute"
        e is java.net.UnknownHostException -> "no internet connection"
        e is java.net.SocketTimeoutException -> "took too long to answer"
        else -> e.message ?: "unreachable"
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.endReached || s.pendingSources > 0) return
        _ui.update { it.copy(loadingMore = true) }
        searchJob = viewModelScope.launch {
            val next = s.page + 1
            val (more, errors) = Sources.searchAll(sourceIds(s), s.query.trim(), s.genre, next)
            val known = s.results.map { it.key }.toSet()
            val fresh = relevant(more, s.query).filter { it.key !in known }
            _ui.update { it.copy(loadingMore = false, results = it.results + fresh, page = next, endReached = fresh.isEmpty(), errors = errors) }
        }
    }

    fun toggleExpand(track: OnlineTrack) {
        if (_ui.value.expanded.containsKey(track.key)) {
            _ui.update { it.copy(expanded = it.expanded - track.key) }
            return
        }
        _ui.update { it.copy(expanded = it.expanded + (track.key to null)) }
        viewModelScope.launch {
            val tracks = runCatching { Sources.get(track.source).resolve(track) }.getOrElse {
                messages.tryEmit("Couldn't open “${track.title}”: ${it.message}")
                emptyList()
            }
            _ui.update { it.copy(expanded = it.expanded + (track.key to tracks)) }
        }
    }

    fun download(track: OnlineTrack) {
        if (track.fileUrl == null) return
        if (downloadedKeys.value.containsKey(track.key)) {
            messages.tryEmit("Already downloaded")
            return
        }
        runCatching { Downloader.enqueue(getApplication(), track, settings.value.downloadWifiOnly) }
            .onSuccess { messages.tryEmit(if (settings.value.downloadWifiOnly) "Downloading “${track.title}” (waits for Wi-Fi)" else "Downloading “${track.title}”…") }
            .onFailure { messages.tryEmit("Couldn't start the download: ${it.message}") }
    }

    fun retry(d: app.tunewell.DownloadEntity) = Downloader.retry(getApplication(), d, settings.value.downloadWifiOnly)

    fun downloadAll(tracks: List<OnlineTrack>) {
        val todo = tracks.filter { it.fileUrl != null && !downloadedKeys.value.containsKey(it.key) }
        todo.forEach { runCatching { Downloader.enqueue(getApplication(), it, settings.value.downloadWifiOnly) } }
        messages.tryEmit("Downloading ${todo.size} tracks…")
    }

    fun cancel(id: Long) = Downloader.cancel(getApplication(), id)
}
