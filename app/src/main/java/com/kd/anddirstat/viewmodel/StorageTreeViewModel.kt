package com.kd.anddirstat.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kd.anddirstat.model.CompactNode
import com.kd.anddirstat.model.ExtensionStat
import com.kd.anddirstat.model.TopFileEntry
import com.kd.anddirstat.scanner.StorageFilterHelper
import com.kd.anddirstat.util.FileUtils
import com.kd.anddirstat.util.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SCAN_PUBLISH_INTERVAL_MS = 250L
private const val LAZY_REFRESH_MIN_INTERVAL_MS = 500L
private const val SCAN_PHASE_START = "Scanning Storage..."
private const val SCAN_DETAIL_START = "Reading volumes & indexing directories"
private const val SCAN_PHASE_FINALIZING = "Finalizing Storage Tree..."
private const val SCAN_DETAIL_FINALIZING = "Building category breakdowns & extension stats"

data class StorageTreeUiState(
    val rawScannedNode: CompactNode? = null,
    val deviceTotalBytes: Long = 0L,
    val rootNode: CompactNode? = null,
    val extensionStats: List<ExtensionStat> = emptyList(),
    val topFiles: List<TopFileEntry> = emptyList(),
    val isLoading: Boolean = false,
    val isBackgroundScanning: Boolean = false,
    val scanPhase: String = SCAN_PHASE_START,
    val scanDetail: String = SCAN_DETAIL_START,
    val scanProgress: Int = 0
)

class StorageTreeViewModel(
    private val treeStore: TreeStore,
    private val progressSink: ScanProgressSink,
    private val permissions: StoragePermissionGate,
    private val scanner: TreeScannerPort,
    private val snapshots: SnapshotSink,
    private val icons: IconWarmer
) : ViewModel() {

    private val _uiState = MutableStateFlow(StorageTreeUiState())
    val uiState: StateFlow<StorageTreeUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null
    private var lastScanCompletedAtMs = 0L
    private var pendingSilentArgs: Triple<List<StorageVolumeInfo>, Boolean, StorageFilterSettings>? = null

    // android.jar stubs throw in local unit tests; wall clock is an adequate fallback there.
    private fun nowElapsedMs(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: RuntimeException) {
        System.currentTimeMillis()
    }

    fun restoreOrScan(
        volumes: List<StorageVolumeInfo>,
        scanApps: Boolean,
        settings: StorageFilterSettings
    ) {
        if (_uiState.value.rootNode != null) return
        viewModelScope.launch(Dispatchers.Default) {
            // Do not flip isLoading before the cache check: that flashes the full-screen scanner.
            val cached = withContext(Dispatchers.IO) { treeStore.load() }
            if (cached != null) {
                val filtered = StorageFilterHelper.filterStorageTree(
                    cached,
                    settings.showFreeSpace,
                    settings.showSystemApps,
                    settings.showHiddenFiles,
                    settings.showSystemOS,
                    cached.size
                )
                _uiState.update {
                    it.copy(
                        rawScannedNode = cached,
                        deviceTotalBytes = cached.size,
                        rootNode = filtered,
                        isLoading = false,
                        isBackgroundScanning = false
                    )
                }
                refreshLazilyIfNeeded(volumes, scanApps, settings)
                launch(Dispatchers.IO) { warmAppIcons(cached) }
                if (filtered != null) {
                    val statsDeferred = async(Dispatchers.Default) { StorageFilterHelper.aggregateExtensionStats(filtered) }
                    val topDeferred = async(Dispatchers.Default) { StorageFilterHelper.aggregateTopFiles(filtered) }
                    val stats = statsDeferred.await()
                    val top = topDeferred.await()
                    _uiState.update { state ->
                        if (state.rootNode === filtered) {
                            state.copy(extensionStats = stats, topFiles = top)
                        } else state
                    }
                }
            } else if (volumes.isNotEmpty()) {
                _uiState.update { it.copy(isLoading = true) }
                performScan(volumes, scanApps, settings)
            } else {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    /** Silent, cooldown-gated refresh for on-resume checks; never shows scanner UI. */
    fun refreshLazilyIfNeeded(
        volumes: List<StorageVolumeInfo>,
        scanApps: Boolean,
        settings: StorageFilterSettings,
        minIntervalMs: Long = LAZY_REFRESH_MIN_INTERVAL_MS
    ) {
        if (volumes.isEmpty() || !permissions.storageAllowed()) return
        if (scanJob?.isActive == true) {
            pendingSilentArgs = Triple(volumes, scanApps, settings)
            return
        }
        val now = nowElapsedMs()
        if (lastScanCompletedAtMs > 0L && now - lastScanCompletedAtMs < minIntervalMs) return
        performScan(volumes, scanApps, settings, silent = true)
    }

    fun performScan(
        volumesToScan: List<StorageVolumeInfo>,
        scanApps: Boolean,
        settings: StorageFilterSettings,
        silent: Boolean = false
    ) {
        val effectiveScanApps = scanApps && permissions.usageAllowed()
        if (!permissions.storageAllowed() || (volumesToScan.isEmpty() && !effectiveScanApps)) return
        if (silent && scanJob?.isActive == true) {
            pendingSilentArgs = Triple(volumesToScan, scanApps, settings)
            return
        }

        if (!silent) {
            pendingSilentArgs = null
            val hasTree = _uiState.value.rootNode != null
            _uiState.update {
                it.copy(
                    isLoading = !hasTree,
                    isBackgroundScanning = hasTree,
                    scanPhase = SCAN_PHASE_START,
                    scanDetail = SCAN_DETAIL_START,
                    scanProgress = 0
                )
            }
            progressSink.update(SCAN_PHASE_START, SCAN_DETAIL_START, 0, 100, true)
        }

        scanJob?.cancel()
        scanJob = viewModelScope.launch(Dispatchers.Default) {
            var lastPublishMs = 0L
            val scanned = scanner.scan(volumesToScan, includeFreeSpace = true, scanApps = effectiveScanApps) { phase, detail, progress, max ->
                if (!silent) {
                    val now = nowElapsedMs()
                    if (now - lastPublishMs >= SCAN_PUBLISH_INTERVAL_MS) {
                        lastPublishMs = now
                        _uiState.update { it.copy(scanPhase = phase, scanDetail = detail, scanProgress = progress) }
                        progressSink.update(phase, detail, progress, max, false)
                    }
                }
            }

            if (silent) {
                val filtered = StorageFilterHelper.filterStorageTree(
                    scanned,
                    settings.showFreeSpace,
                    settings.showSystemApps,
                    settings.showHiddenFiles,
                    settings.showSystemOS,
                    scanned.size
                )
                _uiState.update {
                    it.copy(
                        rawScannedNode = scanned,
                        deviceTotalBytes = scanned.size,
                        rootNode = filtered
                    )
                }
                launch(Dispatchers.IO) { warmAppIcons(scanned) }
                if (filtered != null) {
                    viewModelScope.launch(Dispatchers.Default) {
                        val statsDeferred = async { StorageFilterHelper.aggregateExtensionStats(filtered) }
                        val topDeferred = async { StorageFilterHelper.aggregateTopFiles(filtered) }
                        val stats = statsDeferred.await()
                        val top = topDeferred.await()
                        _uiState.update { state ->
                            if (state.rootNode === filtered) {
                                state.copy(extensionStats = stats, topFiles = top)
                            } else state
                        }
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        rawScannedNode = scanned,
                        deviceTotalBytes = scanned.size,
                        scanPhase = SCAN_PHASE_FINALIZING,
                        scanDetail = SCAN_DETAIL_FINALIZING,
                        scanProgress = 100
                    )
                }
                progressSink.update(SCAN_PHASE_FINALIZING, SCAN_DETAIL_FINALIZING, 100, 100, false)

                withContext(Dispatchers.IO) { warmAppIcons(scanned) }
                val (filtered, computedStats, computedTopFiles) = filterTree(scanned, settings)
                _uiState.update {
                    it.copy(
                        rootNode = filtered,
                        extensionStats = computedStats,
                        topFiles = computedTopFiles,
                        isLoading = false,
                        isBackgroundScanning = false
                    )
                }
                progressSink.finish()
            }

            lastScanCompletedAtMs = nowElapsedMs()
            launch(Dispatchers.IO) {
                snapshots.record(scanned.size, scanned.size)
            }
            val queued = pendingSilentArgs
            pendingSilentArgs = null
            if (queued != null) {
                performScan(queued.first, queued.second, queued.third, silent = true)
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        _uiState.update { it.copy(isLoading = false, isBackgroundScanning = false) }
    }

    fun updateFilter(settings: StorageFilterSettings) {
        val raw = _uiState.value.rawScannedNode ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val (filtered, stats, top) = filterTree(raw, settings)
            _uiState.update {
                it.copy(rootNode = filtered, extensionStats = stats, topFiles = top)
            }
        }
    }

    fun removeDeletedNodes(deletedNodes: Set<CompactNode>, settings: StorageFilterSettings) {
        if (deletedNodes.isEmpty()) return
        val currentRaw = _uiState.value.rawScannedNode ?: return

        viewModelScope.launch(Dispatchers.Default) {
            val updatedRaw = StorageFilterHelper.pruneNodes(currentRaw, deletedNodes)
            val (filtered, stats, top) = filterTree(updatedRaw, settings)
            _uiState.update {
                it.copy(
                    rawScannedNode = updatedRaw,
                    deviceTotalBytes = updatedRaw.size,
                    rootNode = filtered,
                    extensionStats = stats,
                    topFiles = top
                )
            }
            withContext(Dispatchers.IO) { treeStore.save(updatedRaw) }
        }
    }

    private fun warmAppIcons(root: CompactNode) {
        val packages = HashSet<String>()
        fun walk(node: CompactNode) {
            FileUtils.extractPackageName(node)?.let { packages.add(it) }
            node.children?.forEach { walk(it) }
        }
        walk(root)
        icons.warm(packages.toList())
    }

    private suspend fun filterTree(
        root: CompactNode,
        settings: StorageFilterSettings
    ): Triple<CompactNode?, List<ExtensionStat>, List<TopFileEntry>> = withContext(Dispatchers.Default) {
        val filtered = StorageFilterHelper.filterStorageTree(
            root,
            settings.showFreeSpace,
            settings.showSystemApps,
            settings.showHiddenFiles,
            settings.showSystemOS,
            root.size
        )
        if (filtered == null) {
            Triple(null, emptyList(), emptyList())
        } else {
            val stats = async { StorageFilterHelper.aggregateExtensionStats(filtered) }
            val top = async { StorageFilterHelper.aggregateTopFiles(filtered) }
            Triple(filtered, stats.await(), top.await())
        }
    }
}
