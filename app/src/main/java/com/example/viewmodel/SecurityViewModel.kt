package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.QuarantineItemEntity
import com.example.data.ScanHistoryEntity
import com.example.data.SecurityDatabase
import com.example.data.SecurityRepository
import com.example.engine.AntivirusScannerEngine
import com.example.engine.FormattingUtils
import com.example.engine.SecurityAuditEngine
import com.example.engine.StorageCleanerEngine
import com.example.i18n.AppLanguage
import com.example.i18n.stringsFor
import com.example.model.AppRiskLevel
import com.example.model.AppSecurityItem
import com.example.model.AuthorizedFolder
import com.example.model.FileThreatItem
import com.example.model.JunkCategory
import com.example.model.JunkFileItem
import com.example.model.ScanPhase
import com.example.model.ScanProgressState
import com.example.model.SecurityReport
import com.example.model.StorageOverview
import com.example.model.SystemCheckItem
import com.example.model.ThreatSeverity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SecurityUiState(
    val language: AppLanguage = AppLanguage.KA,
    val scanProgress: ScanProgressState = ScanProgressState(),
    val authorizedFolders: List<AuthorizedFolder> = emptyList(),
    val threats: List<FileThreatItem> = emptyList(),
    val junkItems: List<JunkFileItem> = emptyList(),
    val appSecurityItems: List<AppSecurityItem> = emptyList(),
    val systemChecks: List<SystemCheckItem> = emptyList(),
    val storageOverview: StorageOverview = StorageOverview(),
    val latestReport: SecurityReport? = null,
    val singleFileScanMessage: String? = null,
    val statusBannerMessage: String? = null,
    val isCleaning: Boolean = false,
    val selectedJunkCategory: JunkCategory? = null
)

class SecurityViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("shield_guard_prefs", Context.MODE_PRIVATE)
    private val scannerEngine = AntivirusScannerEngine(application)
    private val cleanerEngine = StorageCleanerEngine(application)
    private val auditEngine = SecurityAuditEngine(application)
    private val repository: SecurityRepository

    private val _uiState = MutableStateFlow(
        SecurityUiState(
            language = AppLanguage.fromCode(prefs.getString("app_language", AppLanguage.KA.code))
        )
    )
    val uiState: StateFlow<SecurityUiState> = _uiState.asStateFlow()

    val scanHistory: StateFlow<List<ScanHistoryEntity>>
    val quarantinedItems: StateFlow<List<QuarantineItemEntity>>

    private var activeScanJob: Job? = null

    init {
        val db = SecurityDatabase.getInstance(application)
        repository = SecurityRepository(db.scanHistoryDao(), db.quarantineDao())

        scanHistory = repository.scanHistory.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
        quarantinedItems = repository.quarantinedItems.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        loadAuthorizedFolders()
        refreshInitialDevicePosture()
    }

    fun setLanguage(newLanguage: AppLanguage) {
        if (_uiState.value.language == newLanguage) return
        prefs.edit().putString("app_language", newLanguage.code).apply()
        _uiState.update {
            it.copy(
                language = newLanguage,
                statusBannerMessage = null,
                singleFileScanMessage = null
            )
        }
        viewModelScope.launch {
            val checks = auditEngine.runSystemSecurityChecks(newLanguage)
            val apps = if (_uiState.value.appSecurityItems.isNotEmpty()) {
                auditEngine.auditInstalledApps(newLanguage)
            } else {
                emptyList()
            }
            val treeUris = _uiState.value.authorizedFolders.map { Uri.parse(it.uriString) }
            val junk = if (_uiState.value.junkItems.isNotEmpty()) {
                cleanerEngine.analyzeJunkFiles(treeUris, newLanguage)
            } else {
                emptyList()
            }
            _uiState.update { state ->
                val updatedState = state.copy(
                    systemChecks = checks,
                    appSecurityItems = apps,
                    junkItems = junk
                )
                val rebuiltReport = state.latestReport?.let { prev ->
                    buildSecurityReport(
                        filesScannedCount = prev.filesScannedCount,
                        bytesScanned = prev.bytesScanned,
                        threats = state.threats,
                        junkItems = junk,
                        apps = apps,
                        systemChecks = checks,
                        lang = newLanguage
                    )
                }
                updatedState.copy(latestReport = rebuiltReport)
            }
        }
    }

    private fun loadAuthorizedFolders() {
        val lang = _uiState.value.language
        val persisted = getApplication<Application>().contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { perm ->
                AuthorizedFolder(
                    uriString = perm.uri.toString(),
                    displayName = extractFolderDisplayName(perm.uri, lang)
                )
            }
        _uiState.update { it.copy(authorizedFolders = persisted) }
    }

    private fun refreshInitialDevicePosture() {
        viewModelScope.launch {
            val lang = _uiState.value.language
            val storage = cleanerEngine.getDeviceStorageOverview()
            val checks = auditEngine.runSystemSecurityChecks(lang)
            _uiState.update {
                it.copy(
                    storageOverview = storage,
                    systemChecks = checks
                )
            }
        }
    }

    fun addAuthorizedFolder(uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.takePersistableUriPermission(uri, flags)
        } catch (_: Exception) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
        }
        loadAuthorizedFolders()
        val lang = _uiState.value.language
        val s = stringsFor(lang)
        _uiState.update {
            it.copy(statusBannerMessage = s.folderAddedBanner(extractFolderDisplayName(uri, lang)))
        }
        startFullSecurityScan()
    }

    fun removeAuthorizedFolder(uriString: String) {
        val uri = Uri.parse(uriString)
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            getApplication<Application>().contentResolver.releasePersistableUriPermission(uri, flags)
        } catch (_: Exception) {
        }
        loadAuthorizedFolders()
    }

    fun startFullSecurityScan() {
        if (activeScanJob?.isActive == true) return
        activeScanJob = viewModelScope.launch {
            val lang = _uiState.value.language
            val s = stringsFor(lang)
            try {
                val treeUris = _uiState.value.authorizedFolders.map { Uri.parse(it.uriString) }

                _uiState.update {
                    it.copy(
                        scanProgress = ScanProgressState(
                            phase = ScanPhase.SCANNING_FILES,
                            progress = 0.08f,
                            currentTarget = s.initScanTarget
                        ),
                        statusBannerMessage = null
                    )
                }

                // 1. Antivirus file & APK signature scan
                val fileOutput = scannerEngine.scanAllTargets(treeUris, lang) { currentName, count, bytes ->
                    val dynamicProgress = (0.10f + (count.coerceAtMost(200) / 200f) * 0.40f).coerceAtMost(0.50f)
                    _uiState.update { state ->
                        state.copy(
                            scanProgress = state.scanProgress.copy(
                                phase = ScanPhase.SCANNING_FILES,
                                progress = dynamicProgress,
                                currentTarget = currentName,
                                filesScanned = count,
                                bytesScanned = bytes
                            )
                        )
                    }
                }

                // 2. Installed apps security & permission audit
                _uiState.update {
                    it.copy(
                        scanProgress = it.scanProgress.copy(
                            phase = ScanPhase.SCANNING_APPS,
                            progress = 0.58f,
                            currentTarget = s.auditingAppsTarget
                        )
                    )
                }
                val apps = auditEngine.auditInstalledApps(lang)

                // 3. Junk & residual files analysis + System posture checks
                _uiState.update {
                    it.copy(
                        scanProgress = it.scanProgress.copy(
                            phase = ScanPhase.CHECKING_SYSTEM,
                            progress = 0.80f,
                            currentTarget = s.checkingJunkSystemTarget,
                            appsScanned = apps.size
                        )
                    )
                }
                val junk = cleanerEngine.analyzeJunkFiles(treeUris, lang)
                val cleanableBytes = junk.sumOf { it.sizeBytes }
                val storage = cleanerEngine.getDeviceStorageOverview(cleanableBytes)
                val checks = auditEngine.runSystemSecurityChecks(lang)

                val report = buildSecurityReport(
                    filesScannedCount = fileOutput.filesScanned,
                    bytesScanned = fileOutput.bytesScanned,
                    threats = fileOutput.threats,
                    junkItems = junk,
                    apps = apps,
                    systemChecks = checks,
                    lang = lang
                )

                repository.recordScan(
                    securityScore = report.securityScore,
                    filesScanned = report.filesScannedCount,
                    appsScanned = report.appsAuditedCount,
                    threatsDetected = report.threatsFound.size,
                    junkCleanedBytes = 0L,
                    verdictTitle = report.verdictTitle
                )

                _uiState.update {
                    it.copy(
                        scanProgress = ScanProgressState(
                            phase = ScanPhase.COMPLETED,
                            progress = 1f,
                            currentTarget = s.scanCompletedTarget,
                            filesScanned = fileOutput.filesScanned,
                            bytesScanned = fileOutput.bytesScanned,
                            appsScanned = apps.size
                        ),
                        threats = fileOutput.threats,
                        junkItems = junk,
                        appSecurityItems = apps,
                        systemChecks = checks,
                        storageOverview = storage,
                        latestReport = report
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        scanProgress = it.scanProgress.copy(
                            phase = ScanPhase.ERROR,
                            errorMessage = e.localizedMessage ?: s.scanErrorFallback
                        )
                    )
                }
            }
        }
    }

    fun cancelScan() {
        activeScanJob?.cancel()
        val s = stringsFor(_uiState.value.language)
        _uiState.update {
            it.copy(
                scanProgress = ScanProgressState(phase = ScanPhase.IDLE),
                statusBannerMessage = s.scanCancelledBanner
            )
        }
    }

    fun scanSingleFile(uri: Uri) {
        viewModelScope.launch {
            val lang = _uiState.value.language
            val s = stringsFor(lang)
            _uiState.update {
                it.copy(
                    scanProgress = it.scanProgress.copy(
                        phase = ScanPhase.SCANNING_FILES,
                        progress = 0.5f,
                        currentTarget = s.checkingFileTarget
                    )
                )
            }
            val (threat, sizeBytes) = scannerEngine.scanSingleDocument(uri, lang)
            if (threat != null) {
                val updatedThreats = (_uiState.value.threats + threat).distinctBy { it.sha256 + it.displayPath }
                val report = recalculateCurrentReport(updatedThreats, _uiState.value.junkItems)
                _uiState.update {
                    it.copy(
                        threats = updatedThreats,
                        latestReport = report,
                        scanProgress = it.scanProgress.copy(phase = ScanPhase.COMPLETED, progress = 1f),
                        singleFileScanMessage = s.singleFileThreatBanner(threat.fileName, threat.category.label(lang))
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        scanProgress = it.scanProgress.copy(phase = ScanPhase.COMPLETED, progress = 1f),
                        singleFileScanMessage = s.singleFileCleanBanner(FormattingUtils.formatBytes(sizeBytes, lang))
                    )
                }
            }
        }
    }

    fun createAndScanEicarTest() {
        viewModelScope.launch {
            val s = stringsFor(_uiState.value.language)
            scannerEngine.createEicarTestSample()
            _uiState.update {
                it.copy(statusBannerMessage = s.eicarCreatedBanner)
            }
            startFullSecurityScan()
        }
    }

    fun quarantineThreat(threat: FileThreatItem) {
        viewModelScope.launch {
            val lang = _uiState.value.language
            val s = stringsFor(lang)
            val quarantined = scannerEngine.quarantineThreat(threat, lang)
            if (quarantined != null) {
                repository.addQuarantinedItem(quarantined)
                val remaining = _uiState.value.threats.filterNot { it.id == threat.id }
                val updatedReport = recalculateCurrentReport(remaining, _uiState.value.junkItems)
                _uiState.update {
                    it.copy(
                        threats = remaining,
                        latestReport = updatedReport,
                        statusBannerMessage = s.movedToQuarantineBanner(threat.fileName)
                    )
                }
            } else {
                _uiState.update {
                    it.copy(statusBannerMessage = s.quarantineFailedBanner)
                }
            }
        }
    }

    fun deleteThreatPermanently(threat: FileThreatItem) {
        viewModelScope.launch {
            val s = stringsFor(_uiState.value.language)
            val deleted = scannerEngine.deleteThreatPermanently(threat)
            if (deleted) {
                val remaining = _uiState.value.threats.filterNot { it.id == threat.id }
                val updatedReport = recalculateCurrentReport(remaining, _uiState.value.junkItems)
                _uiState.update {
                    it.copy(
                        threats = remaining,
                        latestReport = updatedReport,
                        statusBannerMessage = s.threatDeletedBanner(threat.fileName)
                    )
                }
            } else {
                _uiState.update {
                    it.copy(statusBannerMessage = s.threatDeleteFailedBanner)
                }
            }
        }
    }

    fun deleteQuarantinedItem(item: QuarantineItemEntity) {
        viewModelScope.launch {
            val s = stringsFor(_uiState.value.language)
            scannerEngine.deleteQuarantinedPermanently(item)
            repository.removeQuarantinedItem(item.id)
            _uiState.update {
                it.copy(statusBannerMessage = s.deletedFromQuarantineBanner(item.fileName))
            }
        }
    }

    fun toggleJunkSelection(itemId: String) {
        _uiState.update { state ->
            state.copy(
                junkItems = state.junkItems.map { item ->
                    if (item.id == itemId) item.copy(isSelected = !item.isSelected) else item
                }
            )
        }
    }

    fun selectJunkCategoryFilter(category: JunkCategory?) {
        _uiState.update { it.copy(selectedJunkCategory = category) }
    }

    fun setAllJunkSelected(selected: Boolean) {
        val filter = _uiState.value.selectedJunkCategory
        _uiState.update { state ->
            state.copy(
                junkItems = state.junkItems.map { item ->
                    if (filter == null || item.category == filter) {
                        item.copy(isSelected = selected)
                    } else item
                }
            )
        }
    }

    fun cleanSelectedJunk() {
        if (_uiState.value.isCleaning) return
        viewModelScope.launch {
            val lang = _uiState.value.language
            val s = stringsFor(lang)
            _uiState.update { it.copy(isCleaning = true) }
            val currentItems = _uiState.value.junkItems
            val result = cleanerEngine.cleanSelectedItems(currentItems)

            val remaining = currentItems.filterNot { it.isSelected }
            val remainingBytes = remaining.sumOf { it.sizeBytes }
            val updatedStorage = cleanerEngine.getDeviceStorageOverview(remainingBytes)
            val updatedReport = recalculateCurrentReport(_uiState.value.threats, remaining)

            val freedStr = FormattingUtils.formatBytes(result.freedBytes, lang)
            if (result.deletedCount > 0 && updatedReport != null) {
                repository.recordScan(
                    securityScore = updatedReport.securityScore,
                    filesScanned = updatedReport.filesScannedCount,
                    appsScanned = updatedReport.appsAuditedCount,
                    threatsDetected = updatedReport.threatsFound.size,
                    junkCleanedBytes = result.freedBytes,
                    verdictTitle = s.cleanupHistoryTitle(freedStr)
                )
            }

            _uiState.update {
                it.copy(
                    isCleaning = false,
                    junkItems = remaining,
                    storageOverview = updatedStorage,
                    latestReport = updatedReport,
                    statusBannerMessage = if (result.deletedCount > 0) {
                        s.cleanedItemsBanner(result.deletedCount, freedStr)
                    } else {
                        s.nothingSelectedToCleanBanner
                    }
                )
            }
        }
    }

    fun refreshCleanerOnly() {
        viewModelScope.launch {
            val lang = _uiState.value.language
            val treeUris = _uiState.value.authorizedFolders.map { Uri.parse(it.uriString) }
            val junk = cleanerEngine.analyzeJunkFiles(treeUris, lang)
            val storage = cleanerEngine.getDeviceStorageOverview(junk.sumOf { it.sizeBytes })
            val updatedReport = recalculateCurrentReport(_uiState.value.threats, junk)
            _uiState.update {
                it.copy(
                    junkItems = junk,
                    storageOverview = storage,
                    latestReport = updatedReport
                )
            }
        }
    }

    fun clearScanHistory() {
        viewModelScope.launch {
            val s = stringsFor(_uiState.value.language)
            repository.clearHistory()
            _uiState.update { it.copy(statusBannerMessage = s.historyClearedBanner) }
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBannerMessage = null, singleFileScanMessage = null) }
    }

    fun buildShareableReportText(): String {
        val lang = _uiState.value.language
        val report = _uiState.value.latestReport
        if (report == null) {
            return when (lang) {
                AppLanguage.KA -> "ShieldGuard — სკანირება ჯერ არ ჩატარებულა."
                AppLanguage.EN -> "ShieldGuard — No scan has been run yet."
                AppLanguage.RU -> "ShieldGuard — Проверка ещё не выполнялась."
            }
        }

        val header = when (lang) {
            AppLanguage.KA -> "=== ShieldGuard უსაფრთხოების ანგარიში ==="
            AppLanguage.EN -> "=== ShieldGuard Security Report ==="
            AppLanguage.RU -> "=== Отчёт безопасности ShieldGuard ==="
        }
        return buildString {
            appendLine(header)
            appendLine("${stringsFor(lang).updatedAt(FormattingUtils.formatTimestamp(report.generatedAt))}")
            appendLine("${stringsFor(lang).scoreOutOf100}: ${report.securityScore}/100 (${report.verdictTitle})")
            appendLine("${stringsFor(lang).statFile}: ${report.filesScannedCount} (${FormattingUtils.formatBytes(report.bytesScanned, lang)})")
            appendLine("${stringsFor(lang).statApp}: ${report.appsAuditedCount}")
            appendLine("${stringsFor(lang).statThreat}: ${report.threatsFound.size}")
            appendLine("${stringsFor(lang).statJunk}: ${report.junkItemsCount} (${FormattingUtils.formatBytes(report.junkTotalBytes, lang)})")
            appendLine()
            if (report.threatsFound.isNotEmpty()) {
                appendLine("--- ${stringsFor(lang).detectedThreats(report.threatsFound.size)} ---")
                report.threatsFound.forEach { t ->
                    appendLine("• ${t.fileName} [${t.severity.label(lang)}] — ${t.category.label(lang)}")
                    appendLine("  SHA-256: ${t.sha256}")
                }
                appendLine()
            }
            appendLine("--- ${stringsFor(lang).systemChecksTitle(report.systemChecks.size)} ---")
            report.systemChecks.forEach { c ->
                val icon = if (c.passed) "[OK]" else "[!]"
                appendLine("$icon ${c.title}: ${c.statusLabel}")
            }
            if (report.recommendations.isNotEmpty()) {
                appendLine()
                appendLine("--- ${stringsFor(lang).recommendationsTitle} ---")
                report.recommendations.forEach { r -> appendLine("• $r") }
            }
        }
    }

    private fun recalculateCurrentReport(
        threats: List<FileThreatItem>,
        junk: List<JunkFileItem>
    ): SecurityReport? {
        val current = _uiState.value.latestReport ?: return null
        return buildSecurityReport(
            filesScannedCount = current.filesScannedCount,
            bytesScanned = current.bytesScanned,
            threats = threats,
            junkItems = junk,
            apps = _uiState.value.appSecurityItems,
            systemChecks = _uiState.value.systemChecks,
            lang = _uiState.value.language
        )
    }

    private fun buildSecurityReport(
        filesScannedCount: Int,
        bytesScanned: Long,
        threats: List<FileThreatItem>,
        junkItems: List<JunkFileItem>,
        apps: List<AppSecurityItem>,
        systemChecks: List<SystemCheckItem>,
        lang: AppLanguage
    ): SecurityReport {
        val s = stringsFor(lang)
        var score = 100

        val threatPenalty = threats.sumOf { it.severity.scorePenalty }.coerceAtMost(55)
        score -= threatPenalty

        val highRiskApps = apps.count { it.riskLevel == AppRiskLevel.HIGH_RISK }
        val cautionApps = apps.count { it.riskLevel == AppRiskLevel.CAUTION }
        score -= (highRiskApps * 8 + cautionApps * 3).coerceAtMost(25)

        val failedChecksPenalty = systemChecks.filterNot { it.passed }.sumOf {
            when (it.severity) {
                ThreatSeverity.HIGH -> 14
                ThreatSeverity.MEDIUM -> 8
                ThreatSeverity.LOW -> 3
            }
        }.coerceAtMost(25)
        score -= failedChecksPenalty

        val junkBytes = junkItems.sumOf { it.sizeBytes }
        if (junkBytes > 50L * 1024L * 1024L) {
            score -= 3
        }
        val finalScore = score.coerceIn(0, 100)

        val verdictTitle: String
        val verdictSummary: String
        when {
            threats.isNotEmpty() -> {
                verdictTitle = s.verdictThreats(threats.size)
                verdictSummary = s.verdictThreatsSummary
            }
            finalScore >= 85 -> {
                verdictTitle = s.verdictProtected
                verdictSummary = s.verdictProtectedSummary
            }
            else -> {
                verdictTitle = s.verdictNeedsAttention
                verdictSummary = s.verdictNeedsAttentionSummary
            }
        }

        val recommendations = mutableListOf<String>()
        if (threats.isNotEmpty()) {
            recommendations.add(s.recCleanThreats)
        }
        if (_uiState.value.authorizedFolders.isEmpty()) {
            recommendations.add(s.recAddSafFolder)
        }
        if (junkBytes > 1024L * 1024L) {
            recommendations.add(s.recFreeJunk(FormattingUtils.formatBytes(junkBytes, lang)))
        }
        systemChecks.filterNot { it.passed }.forEach { check ->
            recommendations.add("${check.title}: ${check.description}")
        }
        if (highRiskApps > 0) {
            recommendations.add(s.recReviewHighRiskApps(highRiskApps))
        }

        return SecurityReport(
            generatedAt = System.currentTimeMillis(),
            securityScore = finalScore,
            verdictTitle = verdictTitle,
            verdictSummary = verdictSummary,
            filesScannedCount = filesScannedCount,
            bytesScanned = bytesScanned,
            appsAuditedCount = apps.size,
            threatsFound = threats,
            junkItemsCount = junkItems.size,
            junkTotalBytes = junkBytes,
            systemChecks = systemChecks,
            appRisks = apps.filter { it.riskLevel != AppRiskLevel.SAFE },
            recommendations = recommendations
        )
    }

    private fun extractFolderDisplayName(uri: Uri, lang: AppLanguage): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            docId.substringAfter(':', docId).ifBlank { stringsFor(lang).defaultSelectedFolder }
        } catch (_: Exception) {
            uri.lastPathSegment ?: stringsFor(lang).defaultSelectedFolder
        }
    }
}
