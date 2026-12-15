package com.example.data

import kotlinx.coroutines.flow.Flow

class SecurityRepository(
    private val scanHistoryDao: ScanHistoryDao,
    private val quarantineDao: QuarantineDao
) {
    val scanHistory: Flow<List<ScanHistoryEntity>> = scanHistoryDao.observeHistory()
    val quarantinedItems: Flow<List<QuarantineItemEntity>> = quarantineDao.observeQuarantined()

    suspend fun recordScan(
        securityScore: Int,
        filesScanned: Int,
        appsScanned: Int,
        threatsDetected: Int,
        junkCleanedBytes: Long,
        verdictTitle: String
    ) {
        scanHistoryDao.insertReport(
            ScanHistoryEntity(
                timestamp = System.currentTimeMillis(),
                securityScore = securityScore,
                filesScanned = filesScanned,
                appsScanned = appsScanned,
                threatsDetected = threatsDetected,
                junkCleanedBytes = junkCleanedBytes,
                verdictTitle = verdictTitle
            )
        )
    }

    suspend fun clearHistory() {
        scanHistoryDao.clearHistory()
    }

    suspend fun addQuarantinedItem(item: QuarantineItemEntity) {
        quarantineDao.insertItem(item)
    }

    suspend fun removeQuarantinedItem(id: String) {
        quarantineDao.deleteById(id)
    }
}
