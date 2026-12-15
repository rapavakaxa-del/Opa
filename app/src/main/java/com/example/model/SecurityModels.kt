package com.example.model

import com.example.i18n.AppLanguage

enum class ScanPhase {
    IDLE,
    SCANNING_FILES,
    SCANNING_APPS,
    CHECKING_SYSTEM,
    COMPLETED,
    ERROR
}

enum class ThreatSeverity(
    val labelKa: String,
    val labelEn: String,
    val labelRu: String,
    val scorePenalty: Int
) {
    HIGH("მაღალი რისკი", "High Risk", "Высокий риск", 25),
    MEDIUM("საშუალო რისკი", "Medium Risk", "Средний риск", 12),
    LOW("დაბალი რისკი", "Low Risk", "Низкий риск", 5);

    fun label(lang: AppLanguage): String = when (lang) {
        AppLanguage.KA -> labelKa
        AppLanguage.EN -> labelEn
        AppLanguage.RU -> labelRu
    }
}

enum class ThreatCategory(
    val labelKa: String,
    val labelEn: String,
    val labelRu: String
) {
    SIGNATURE_MATCH("ცნობილი მავნე სიგნატურა", "Known Malware Signature", "Известная вредоносная сигнатура"),
    SUSPICIOUS_EXECUTABLE("საეჭვო შესრულებადი ფაილი", "Suspicious Executable", "Подозрительный исполняемый файл"),
    DOUBLE_EXTENSION("შენიღბული გაფართოება", "Disguised Double Extension", "Поддельное двойное расширение"),
    MALICIOUS_SCRIPT("სახიფათო სკრიპტ-კოდი", "Dangerous Script Code", "Опасный скрипт-код"),
    SIDELOADED_APK("არავერიფიცირებული APK", "Unverified APK Package", "Непроверенный APK-пакет"),
    RISKY_PERMISSIONS("მაღალი რისკის უფლებები", "High-Risk Permissions", "Опасные разрешения"),
    DEBUG_BINARY("სადებაგო / არასტანდარტული ბინარი", "Debug / Non-Standard Binary", "Отладочный / нестандартный файл");

    fun label(lang: AppLanguage): String = when (lang) {
        AppLanguage.KA -> labelKa
        AppLanguage.EN -> labelEn
        AppLanguage.RU -> labelRu
    }
}

data class FileThreatItem(
    val id: String,
    val fileName: String,
    val displayPath: String,
    val uriString: String? = null,
    val localPath: String? = null,
    val sizeBytes: Long,
    val sha256: String,
    val severity: ThreatSeverity,
    val category: ThreatCategory,
    val description: String,
    val isInSandbox: Boolean = false,
    val isSelected: Boolean = true
)

enum class JunkCategory(
    val labelKa: String,
    val labelEn: String,
    val labelRu: String
) {
    APP_CACHE("აპლიკაციის ქეში", "App Cache", "Кэш приложения"),
    TEMP_RESIDUALS("დროებითი და ნარჩენი ფაილები", "Temp & Residuals", "Временные и остаточные"),
    EMPTY_FILES("ცარიელი (0 ბაიტი) ფაილები", "Empty Files (0 B)", "Пустые файлы (0 Б)"),
    DUPLICATE_FILES("დუბლიკატი ფაილები", "Duplicate Files", "Дубликаты файлов"),
    APK_INSTALLERS("ზედმეტი APK ინსტალერები", "Old APK Installers", "Лишние APK-установщики"),
    THUMBNAIL_CACHE("მინიატურების ქეში", "Thumbnail Cache", "Кэш миниатюр");

    fun label(lang: AppLanguage): String = when (lang) {
        AppLanguage.KA -> labelKa
        AppLanguage.EN -> labelEn
        AppLanguage.RU -> labelRu
    }
}

data class JunkFileItem(
    val id: String,
    val name: String,
    val displayPath: String,
    val uriString: String? = null,
    val localPath: String? = null,
    val sizeBytes: Long,
    val category: JunkCategory,
    val reason: String,
    val isSelected: Boolean = true
)

enum class AppRiskLevel(
    val labelKa: String,
    val labelEn: String,
    val labelRu: String
) {
    SAFE("უსაფრთხო", "Safe", "Безопасно"),
    CAUTION("საყურადღებო", "Caution", "Внимание"),
    HIGH_RISK("მაღალი რისკი", "High Risk", "Высокий риск");

    fun label(lang: AppLanguage): String = when (lang) {
        AppLanguage.KA -> labelKa
        AppLanguage.EN -> labelEn
        AppLanguage.RU -> labelRu
    }
}

data class AppSecurityItem(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val installerSource: String,
    val isSystemApp: Boolean,
    val isDebuggable: Boolean,
    val apkSizeBytes: Long,
    val apkSha256: String,
    val riskLevel: AppRiskLevel,
    val riskReasons: List<String>,
    val dangerousPermissions: List<String>
)

data class SystemCheckItem(
    val id: String,
    val title: String,
    val description: String,
    val passed: Boolean,
    val statusLabel: String,
    val severity: ThreatSeverity,
    val settingsAction: String? = null
)

data class StorageOverview(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val appCacheBytes: Long = 0L,
    val cleanableBytes: Long = 0L
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class AuthorizedFolder(
    val uriString: String,
    val displayName: String
)

data class SecurityReport(
    val generatedAt: Long,
    val securityScore: Int,
    val verdictTitle: String,
    val verdictSummary: String,
    val filesScannedCount: Int,
    val bytesScanned: Long,
    val appsAuditedCount: Int,
    val threatsFound: List<FileThreatItem>,
    val junkItemsCount: Int,
    val junkTotalBytes: Long,
    val systemChecks: List<SystemCheckItem>,
    val appRisks: List<AppSecurityItem>,
    val recommendations: List<String>
)

data class ScanProgressState(
    val phase: ScanPhase = ScanPhase.IDLE,
    val progress: Float = 0f,
    val currentTarget: String = "",
    val filesScanned: Int = 0,
    val bytesScanned: Long = 0L,
    val appsScanned: Int = 0,
    val errorMessage: String? = null
)
