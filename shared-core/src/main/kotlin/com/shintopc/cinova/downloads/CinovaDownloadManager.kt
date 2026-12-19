package com.shintopc.cinova.downloads

import com.shintopc.cinova.subtitles.SubtitleValidator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Centralized Download Queue & Offline Media Library manager with bounded concurrency, pause,
 * resume, cancellation, retry, persistence recovery, safe deletion, and subtitle association.
 */
class CinovaDownloadManager(
    private val repository: DownloadRepository,
    val storage: DownloadStorageManager,
    private val engine: HttpDownloadEngine = HttpDownloadEngine(),
    maxConcurrent: Int = 2,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()

    @Volatile
    var maxConcurrent: Int = maxConcurrent.coerceIn(1, 4)
        private set

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeIds = ConcurrentHashMap.newKeySet<String>()

    init {
        restore()
    }

    fun updateMaxConcurrent(value: Int) {
        maxConcurrent = value.coerceIn(1, 4)
        pumpQueue()
    }

    private fun restore() {
        val loaded = repository.load().map { t ->
            when (t.status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.INITIALIZING, DownloadStatus.VERIFYING -> {
                    val part = storage.partFileOf(File(t.destinationPath))
                    val realBytes = if (part.exists()) part.length() else 0L
                    t.copy(status = DownloadStatus.PAUSED, downloadedBytes = realBytes, speedBytesPerSec = 0L)
                }
                DownloadStatus.COMPLETED -> t.copy(fileMissing = !File(t.destinationPath).isFile, speedBytesPerSec = 0L)
                else -> t.copy(speedBytesPerSec = 0L)
            }
        }
        _tasks.value = loaded
        repository.save(loaded)
    }

    fun enqueue(request: DownloadRequest): Result<DownloadTask> {
        synchronized(lock) {
            storage.validateWritable()?.let { err ->
                _lastError.value = err
                return Result.failure(IllegalStateException(err))
            }
            val duplicate = _tasks.value.firstOrNull {
                it.sourceUrl == request.sourceUrl &&
                    it.status in setOf(DownloadStatus.QUEUED, DownloadStatus.INITIALIZING, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED)
            }
            if (duplicate != null) {
                return Result.failure(IllegalStateException("This source is already in the download queue."))
            }
            val dest = storage.resolveUniqueDestination(request)
            val task = DownloadTask(
                id = request.id,
                title = request.title,
                mediaType = request.mediaType,
                tmdbId = request.tmdbId,
                seasonNumber = request.seasonNumber,
                episodeNumber = request.episodeNumber,
                episodeTitle = request.episodeTitle,
                posterUrl = request.posterUrl,
                sourceUrl = request.sourceUrl,
                destinationPath = dest.absolutePath,
                fileName = dest.name,
                status = DownloadStatus.QUEUED,
                subtitlePaths = request.subtitlePaths.distinct(),
            )
            updateTasks(_tasks.value + task)
            pumpQueue()
            return Result.success(task)
        }
    }

    fun pause(taskId: String) {
        pauseFlags[taskId]?.set(true)
        synchronized(lock) {
            mutate(taskId) { t ->
                if (t.status == DownloadStatus.QUEUED) t.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L)
                else t
            }
        }
    }

    fun resume(taskId: String) {
        synchronized(lock) {
            mutate(taskId) { t ->
                if (t.status == DownloadStatus.PAUSED || t.status == DownloadStatus.FAILED || t.status == DownloadStatus.CANCELLED) {
                    t.copy(status = DownloadStatus.QUEUED, error = null, updatedAtMs = System.currentTimeMillis())
                } else t
            }
            pumpQueue()
        }
    }

    fun retry(taskId: String) = resume(taskId)

    fun cancel(taskId: String) {
        cancelFlags[taskId]?.set(true)
        synchronized(lock) {
            val existing = _tasks.value.firstOrNull { it.id == taskId } ?: return
            if (existing.status == DownloadStatus.QUEUED || existing.status == DownloadStatus.PAUSED) {
                storage.safeDelete(existing.destinationPath)
                mutate(taskId) { it.copy(status = DownloadStatus.CANCELLED, speedBytesPerSec = 0L, updatedAtMs = System.currentTimeMillis()) }
            }
        }
    }

    fun removeTask(taskId: String, deleteFile: Boolean) {
        cancel(taskId)
        synchronized(lock) {
            val existing = _tasks.value.firstOrNull { it.id == taskId } ?: return
            if (deleteFile) {
                storage.safeDelete(existing.destinationPath)
            }
            updateTasks(_tasks.value.filterNot { it.id == taskId })
        }
    }

    fun clearCompleted() {
        synchronized(lock) {
            updateTasks(_tasks.value.filterNot { it.status == DownloadStatus.COMPLETED && it.fileMissing })
        }
    }

    fun clearFinishedFromQueue() {
        synchronized(lock) {
            updateTasks(_tasks.value.filterNot { it.status == DownloadStatus.CANCELLED })
        }
    }

    fun associateSubtitle(taskId: String, subtitlePath: String): String? {
        val file = File(subtitlePath)
        val err = SubtitleValidator.validateLocalFile(file)
        if (err != null) return err
        synchronized(lock) {
            mutate(taskId) { t ->
                t.copy(subtitlePaths = (t.subtitlePaths + file.absolutePath).distinct(), updatedAtMs = System.currentTimeMillis())
            }
        }
        return null
    }

    fun rescanOfflineLibrary() {
        synchronized(lock) {
            val updated = _tasks.value.map { t ->
                if (t.status == DownloadStatus.COMPLETED) {
                    t.copy(fileMissing = !File(t.destinationPath).isFile)
                } else t
            }
            updateTasks(updated)
        }
    }

    fun offlineMovies(): List<DownloadTask> = _tasks.value.filter {
        it.status == DownloadStatus.COMPLETED && it.mediaType == DownloadMediaType.MOVIE
    }

    fun offlineEpisodes(): List<DownloadTask> = _tasks.value.filter {
        it.status == DownloadStatus.COMPLETED && (it.mediaType == DownloadMediaType.SERIES || it.mediaType == DownloadMediaType.EPISODE)
    }

    fun diagnostics(): DownloadDiagnostics {
        val list = _tasks.value
        return DownloadDiagnostics(
            activeCount = list.count { it.status in setOf(DownloadStatus.INITIALIZING, DownloadStatus.DOWNLOADING, DownloadStatus.VERIFYING) },
            queuedCount = list.count { it.status == DownloadStatus.QUEUED },
            pausedCount = list.count { it.status == DownloadStatus.PAUSED },
            completedCount = list.count { it.status == DownloadStatus.COMPLETED },
            failedCount = list.count { it.status == DownloadStatus.FAILED },
            maxConcurrent = maxConcurrent,
            storagePath = storage.rootDir.absolutePath,
            freeBytes = storage.freeSpaceBytes(),
            totalBytes = storage.totalSpaceBytes(),
            lastError = _lastError.value,
        )
    }

    private fun pumpQueue() {
        synchronized(lock) {
            while (activeIds.size < maxConcurrent) {
                val next = _tasks.value.firstOrNull { it.status == DownloadStatus.QUEUED && it.id !in activeIds } ?: break
                activeIds += next.id
                val pauseFlag = AtomicBoolean(false).also { pauseFlags[next.id] = it }
                val cancelFlag = AtomicBoolean(false).also { cancelFlags[next.id] = it }
                mutate(next.id) { it.copy(status = DownloadStatus.INITIALIZING, error = null, updatedAtMs = System.currentTimeMillis()) }
                scope.launch { runTask(next, pauseFlag, cancelFlag) }
            }
        }
    }

    private fun runTask(task: DownloadTask, pauseFlag: AtomicBoolean, cancelFlag: AtomicBoolean) {
        val dest = File(task.destinationPath)
        val part = storage.partFileOf(dest)
        synchronized(lock) {
            mutate(task.id) { it.copy(status = DownloadStatus.DOWNLOADING, updatedAtMs = System.currentTimeMillis()) }
        }
        val outcome = engine.download(
            sourceUrl = task.sourceUrl,
            destinationFile = dest,
            partFile = part,
            isPauseRequested = { pauseFlag.get() },
            isCancelRequested = { cancelFlag.get() },
            onProgress = { downloaded, total, speed, range ->
                synchronized(lock) {
                    mutate(task.id, persist = false) {
                        it.copy(
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            speedBytesPerSec = speed,
                            supportsRange = range,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                }
            },
        )
        synchronized(lock) {
            when (outcome) {
                is DownloadOutcome.Completed -> mutate(task.id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        downloadedBytes = outcome.totalBytes,
                        totalBytes = outcome.totalBytes,
                        speedBytesPerSec = 0L,
                        supportsRange = outcome.supportsRange,
                        fileMissing = false,
                        error = null,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
                is DownloadOutcome.Paused -> mutate(task.id) {
                    it.copy(
                        status = DownloadStatus.PAUSED,
                        downloadedBytes = outcome.downloadedBytes,
                        totalBytes = outcome.totalBytes,
                        speedBytesPerSec = 0L,
                        supportsRange = outcome.supportsRange,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
                is DownloadOutcome.Cancelled -> {
                    storage.safeDelete(task.destinationPath)
                    mutate(task.id) {
                        it.copy(status = DownloadStatus.CANCELLED, speedBytesPerSec = 0L, updatedAtMs = System.currentTimeMillis())
                    }
                }
                is DownloadOutcome.Failed -> {
                    _lastError.value = outcome.reason
                    mutate(task.id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            downloadedBytes = outcome.downloadedBytes,
                            totalBytes = outcome.totalBytes,
                            speedBytesPerSec = 0L,
                            error = outcome.reason,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                }
            }
            activeIds.remove(task.id)
            pauseFlags.remove(task.id)
            cancelFlags.remove(task.id)
            pumpQueue()
        }
    }

    private fun mutate(taskId: String, persist: Boolean = true, transform: (DownloadTask) -> DownloadTask) {
        val next = _tasks.value.map { if (it.id == taskId) transform(it) else it }
        updateTasks(next, persist)
    }

    private fun updateTasks(next: List<DownloadTask>, persist: Boolean = true) {
        _tasks.value = next
        if (persist) repository.save(next)
    }
}
