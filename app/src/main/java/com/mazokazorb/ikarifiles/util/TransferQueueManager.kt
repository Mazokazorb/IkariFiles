package com.mazokazorb.ikarifiles.util

import com.mazokazorb.ikarifiles.IkariFilesApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class TransferStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED,
    CANCELLED
}

data class TransferTask(
    val id: Int,
    val label: String,
    val totalBytes: Long = 0L,
    val doneBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val status: TransferStatus = TransferStatus.QUEUED,
    val error: String? = null,
    val cancelFlag: AtomicBoolean = AtomicBoolean(false),
    val retryBlock: (suspend (onProgress: (Long) -> Unit, cancelFlag: AtomicBoolean) -> Unit)? = null
)

/**
 * Lightweight app-wide background transfer queue shared across local Explorer
 * and FTP Client. Execution is serialized via [executionMutex] so single-socket
 * FTP connections never race on concurrent uploads/downloads.
 */
object TransferQueueManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val executionMutex = Mutex()
    private val nextId = AtomicInteger(1)

    private val _tasks = MutableStateFlow<List<TransferTask>>(emptyList())
    val tasks: StateFlow<List<TransferTask>> = _tasks.asStateFlow()

    fun enqueue(
        label: String,
        totalBytes: Long = 0L,
        work: suspend (onProgress: (Long) -> Unit, cancelFlag: AtomicBoolean) -> Unit
    ): Int {
        val id = nextId.getAndIncrement()
        val task = TransferTask(
            id = id,
            label = label,
            totalBytes = totalBytes,
            status = TransferStatus.QUEUED,
            retryBlock = work
        )
        _tasks.update { it + task }
        runTask(id)
        return id
    }

    private fun runTask(id: Int) {
        val snapshot = _tasks.value.firstOrNull { it.id == id } ?: return
        val block = snapshot.retryBlock ?: return
        snapshot.cancelFlag.set(false)
        _tasks.update { list ->
            list.map { if (it.id == id) it.copy(status = TransferStatus.QUEUED, doneBytes = 0L, error = null) else it }
        }
        scope.launch {
            executionMutex.withLock {
                val current = _tasks.value.firstOrNull { it.id == id } ?: return@withLock
                if (current.cancelFlag.get()) {
                    _tasks.update { list ->
                        list.map { if (it.id == id) it.copy(status = TransferStatus.CANCELLED) else it }
                    }
                    return@withLock
                }
                _tasks.update { list ->
                    list.map {
                        if (it.id == id) it.copy(
                            status = TransferStatus.RUNNING,
                            doneBytes = 0L,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            error = null
                        ) else it
                    }
                }
                notifyActive(force = true)
                var lastSampleMs = System.currentTimeMillis()
                var lastSampleBytes = 0L
                var lastEmitMs = 0L
                var emaSpeed = 0.0
                val result = runCatching {
                    block({ done ->
                        val now = System.currentTimeMillis()
                        val dtMs = now - lastSampleMs
                        val deltaBytes = done - lastSampleBytes
                        var curSpeed = emaSpeed.toLong()
                        if (dtMs >= 350L && deltaBytes >= 0L) {
                            val inst = (deltaBytes * 1000.0) / dtMs.toDouble()
                            emaSpeed = if (emaSpeed <= 0.0) inst else (0.35 * inst + 0.65 * emaSpeed)
                            curSpeed = emaSpeed.toLong().coerceAtLeast(0L)
                            lastSampleMs = now
                            lastSampleBytes = done
                        }
                        if (now - lastEmitMs >= 120L || (snapshot.totalBytes > 0L && done >= snapshot.totalBytes)) {
                            lastEmitMs = now
                            _tasks.update { list ->
                                list.map {
                                    if (it.id != id) it
                                    else {
                                        val speed = if (curSpeed > 0L) curSpeed else it.speedBytesPerSec
                                        val eta = if (it.totalBytes > done && speed > 0L) {
                                            ((it.totalBytes - done) / speed).coerceAtLeast(0L)
                                        } else -1L
                                        it.copy(doneBytes = done, speedBytesPerSec = speed, etaSeconds = eta)
                                    }
                                }
                            }
                            notifyActive(force = false)
                        }
                    }, current.cancelFlag)
                }
                val wasCancelled = current.cancelFlag.get()
                val errMsg = result.exceptionOrNull()?.localizedMessage ?: "Error"
                _tasks.update { list ->
                    list.map {
                        if (it.id != id) it
                        else when {
                            wasCancelled -> it.copy(status = TransferStatus.CANCELLED, speedBytesPerSec = 0L, etaSeconds = -1L)
                            result.isSuccess -> it.copy(
                                status = TransferStatus.DONE,
                                doneBytes = if (it.totalBytes > 0L) it.totalBytes else it.doneBytes,
                                speedBytesPerSec = 0L,
                                etaSeconds = -1L
                            )
                            else -> it.copy(
                                status = TransferStatus.FAILED,
                                speedBytesPerSec = 0L,
                                etaSeconds = -1L,
                                error = errMsg
                            )
                        }
                    }
                }
                notifyAfterTaskFinish(current.label, wasCancelled, result.isSuccess, errMsg)
            }
        }
    }

    fun cancel(id: Int) {
        _tasks.value.firstOrNull { it.id == id }?.cancelFlag?.set(true)
        _tasks.update { list ->
            list.map {
                if (it.id == id && it.status == TransferStatus.QUEUED) it.copy(status = TransferStatus.CANCELLED)
                else it
            }
        }
        notifyActive(force = true)
    }

    fun retry(id: Int) {
        runTask(id)
    }

    fun clearFinished() {
        _tasks.update { list ->
            list.filter { it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING }
        }
        notifyActive(force = true)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return ""
        return "${FormatUtils.formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return ""
        val h = seconds / 3600L
        val m = (seconds % 3600L) / 60L
        val s = seconds % 60L
        return when {
            h > 0L -> "${h}h ${m}m"
            m > 0L -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }

    private fun appContextOrNull() = runCatching { IkariFilesApp.instance.applicationContext }.getOrNull()

    private fun notifyActive(force: Boolean) {
        val ctx = appContextOrNull() ?: return
        val active = _tasks.value.filter { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }
        if (active.isEmpty()) {
            TransferNotificationHelper.cancelProgress(ctx)
        } else {
            TransferNotificationHelper.updateProgress(ctx, active.first(), active.size, force = force)
        }
    }

    private fun notifyAfterTaskFinish(label: String, cancelled: Boolean, success: Boolean, error: String?) {
        val ctx = appContextOrNull() ?: return
        val remaining = _tasks.value.filter { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }
        if (remaining.isNotEmpty()) {
            TransferNotificationHelper.updateProgress(ctx, remaining.first(), remaining.size, force = true)
            if (!cancelled && !success) {
                TransferNotificationHelper.showResult(ctx, label, success = false, error = error)
            }
        } else {
            TransferNotificationHelper.cancelProgress(ctx)
            if (!cancelled) {
                TransferNotificationHelper.showResult(ctx, label, success = success, error = if (success) null else error)
            }
        }
    }
}
