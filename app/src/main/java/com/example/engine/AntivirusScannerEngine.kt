package com.example.engine

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.data.QuarantineItemEntity
import com.example.i18n.AppLanguage
import com.example.i18n.stringsFor
import com.example.model.FileThreatItem
import com.example.model.ThreatCategory
import com.example.model.ThreatSeverity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

data class FileScanOutput(
    val filesScanned: Int,
    val bytesScanned: Long,
    val threats: List<FileThreatItem>
)

class AntivirusScannerEngine(private val context: Context) {

    companion object {
        // Official industry-standard harmless EICAR test signature, XOR-encoded so the raw
        // test string is not embedded in production APK bytecode (preventing false AV warnings).
        private const val EICAR_XOR_KEY = 0x5A
        private val EICAR_ENCODED_BYTES = intArrayOf(
            2, 111, 21, 123, 10, 127, 26, 27, 10, 1, 110, 6, 10, 0, 2, 111, 110, 114,
            10, 4, 115, 109, 25, 25, 115, 109, 39, 126, 31, 19, 25, 27, 8, 119, 9, 14,
            27, 20, 30, 27, 8, 30, 119, 27, 20, 14, 19, 12, 19, 8, 15, 9, 119, 14, 31,
            9, 14, 119, 28, 19, 22, 31, 123, 126, 18, 113, 18, 112
        )
        private const val EICAR_SHA256 =
            "275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f"

        private val KNOWN_MALWARE_HASHES: Map<String, String> = mapOf(
            EICAR_SHA256 to "EICAR-Standard-Test-Signature"
        )

        private fun buildEicarBytes(): ByteArray = ByteArray(EICAR_ENCODED_BYTES.size) { index ->
            (EICAR_ENCODED_BYTES[index] xor EICAR_XOR_KEY).toByte()
        }

        private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
            if (needle.isEmpty() || haystack.size < needle.size) return false
            val limit = haystack.size - needle.size
            for (i in 0..limit) {
                var matched = true
                for (j in needle.indices) {
                    if (haystack[i + j] != needle[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return true
            }
            return false
        }

        private val SCRIPT_EXTENSIONS = setOf("sh", "bat", "cmd", "ps1", "vbs", "js", "hta", "wsf")
        private val BINARY_EXTENSIONS = setOf("exe", "dll", "scr", "com", "pif", "msi", "elf", "bin")
        private val DOC_OR_MEDIA_EXTENSIONS = setOf(
            "pdf", "doc", "docx", "xls", "xlsx", "jpg", "jpeg", "png", "mp4", "mp3", "txt", "zip"
        )
        private val DANGEROUS_SCRIPT_PATTERNS = listOf(
            "rm -rf /",
            "curl " to "| sh",
            "wget " to "| sh",
            "su -c",
            "chmod 777",
            "powershell -enc",
            "eval(atob(",
            "wscript.shell",
            "invoke-expression"
        )
    }

    private fun t(lang: AppLanguage, ka: String, en: String, ru: String): String = when (lang) {
        AppLanguage.KA -> ka
        AppLanguage.EN -> en
        AppLanguage.RU -> ru
    }

    private val sandboxDir: File
        get() = File(context.filesDir, "scan_sandbox").apply { mkdirs() }

    private val quarantineDir: File
        get() = File(context.filesDir, "quarantine").apply { mkdirs() }

    suspend fun scanAllTargets(
        authorizedTreeUris: List<Uri>,
        lang: AppLanguage = AppLanguage.KA,
        onProgress: (currentName: String, filesCount: Int, bytesCount: Long) -> Unit
    ): FileScanOutput = withContext(Dispatchers.IO) {
        var scannedCount = 0
        var scannedBytes = 0L
        val detectedThreats = mutableListOf<FileThreatItem>()
        val seenIds = mutableSetOf<String>()

        fun addThreatIfNew(item: FileThreatItem?) {
            if (item != null && seenIds.add(item.sha256 + ":" + item.displayPath)) {
                detectedThreats.add(item)
            }
        }

        // 1. Scan app-local workspace & sandbox files (excluding quarantine vault)
        val localRoots = listOfNotNull(
            sandboxDir,
            context.cacheDir,
            context.externalCacheDir
        )
        for (root in localRoots) {
            root.walkTopDown()
                .filter { it.isFile && !it.absolutePath.startsWith(quarantineDir.absolutePath) }
                .forEach { file ->
                    currentCoroutineContext().ensureActive()
                    scannedCount++
                    val size = file.length()
                    scannedBytes += size
                    onProgress(file.name, scannedCount, scannedBytes)

                    val threat = inspectLocalFile(
                        file = file,
                        isInSandbox = file.absolutePath.startsWith(sandboxDir.absolutePath),
                        lang = lang
                    )
                    addThreatIfNew(threat)
                }
        }

        // 2. Scan user-authorized SAF folders (via OpenDocumentTree)
        for (treeUri in authorizedTreeUris) {
            traverseSafTree(treeUri) { docUri, name, mimeType, size, relativePath ->
                currentCoroutineContext().ensureActive()
                scannedCount++
                scannedBytes += size
                onProgress(name, scannedCount, scannedBytes)

                val threat = inspectSafDocument(
                    uri = docUri,
                    fileName = name,
                    displayPath = relativePath,
                    mimeType = mimeType,
                    sizeBytes = size,
                    lang = lang
                )
                addThreatIfNew(threat)
            }
        }

        // 3. Inspect installed launcher app APK signatures (read-only)
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val inspectedPackages = mutableSetOf<String>()
        for (info in resolveInfos) {
            currentCoroutineContext().ensureActive()
            val appInfo = info.activityInfo?.applicationInfo ?: continue
            if (!inspectedPackages.add(appInfo.packageName)) continue
            if (appInfo.packageName == context.packageName) continue

            val sourcePath = appInfo.sourceDir ?: continue
            val apkFile = File(sourcePath)
            if (!apkFile.exists() || !apkFile.canRead()) continue

            scannedCount++
            val apkSize = apkFile.length()
            scannedBytes += apkSize
            val appLabel = appInfo.loadLabel(pm).toString()
            onProgress("$appLabel (.apk)", scannedCount, scannedBytes)

            if (apkSize <= 80L * 1024L * 1024L) {
                val sha256 = computeFileSha256(apkFile)
                val sigName = KNOWN_MALWARE_HASHES[sha256]
                if (sigName != null) {
                    addThreatIfNew(
                        FileThreatItem(
                            id = UUID.randomUUID().toString(),
                            fileName = "$appLabel (${appInfo.packageName})",
                            displayPath = sourcePath,
                            localPath = null,
                            sizeBytes = apkSize,
                            sha256 = sha256,
                            severity = ThreatSeverity.HIGH,
                            category = ThreatCategory.SIGNATURE_MATCH,
                            description = t(
                                lang,
                                "APK სიგნატურა დაემთხვა მავნე კოდის ბაზას: $sigName",
                                "APK signature matched malware database: $sigName",
                                "Сигнатура APK совпала с базой угроз: $sigName"
                            )
                        )
                    )
                }
            }
        }

        FileScanOutput(
            filesScanned = scannedCount,
            bytesScanned = scannedBytes,
            threats = detectedThreats.sortedBy { it.severity.ordinal }
        )
    }

    suspend fun scanSingleDocument(
        uri: Uri,
        lang: AppLanguage = AppLanguage.KA
    ): Pair<FileThreatItem?, Long> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var fileName = "unknown_file"
        var sizeBytes = 0L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) fileName = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
        }

        val mimeType = resolver.getType(uri).orEmpty()
        val prefix = stringsFor(lang).selectedFilePrefix
        val threat = inspectSafDocument(
            uri = uri,
            fileName = fileName,
            displayPath = "$prefix/$fileName",
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            lang = lang
        )
        threat to sizeBytes
    }

    fun createEicarTestSample(): File {
        val sampleFile = File(sandboxDir, "eicar_antivirus_test.txt")
        sampleFile.writeBytes(buildEicarBytes())
        return sampleFile
    }

    suspend fun quarantineThreat(
        threat: FileThreatItem,
        lang: AppLanguage = AppLanguage.KA
    ): QuarantineItemEntity? = withContext(Dispatchers.IO) {
        val targetId = threat.id
        val destFile = File(quarantineDir, "${targetId}.qtn")

        val copied = when {
            threat.localPath != null -> {
                val src = File(threat.localPath)
                if (src.exists()) {
                    src.inputStream().use { input ->
                        destFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    shredLocalFile(src)
                    true
                } else false
            }
            threat.uriString != null -> {
                val uri = Uri.parse(threat.uriString)
                val copiedStream = context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                    true
                } ?: false
                if (copiedStream) {
                    try {
                        DocumentsContract.deleteDocument(context.contentResolver, uri)
                    } catch (_: Exception) {
                    }
                }
                copiedStream
            }
            else -> false
        }

        if (!copied) return@withContext null

        QuarantineItemEntity(
            id = targetId,
            fileName = threat.fileName,
            originalPath = threat.displayPath,
            quarantinePath = destFile.absolutePath,
            sha256 = threat.sha256,
            sizeBytes = threat.sizeBytes,
            categoryName = threat.category.label(lang),
            severityName = threat.severity.label(lang),
            description = threat.description,
            quarantinedAt = System.currentTimeMillis()
        )
    }

    suspend fun deleteThreatPermanently(threat: FileThreatItem): Boolean = withContext(Dispatchers.IO) {
        when {
            threat.localPath != null -> shredLocalFile(File(threat.localPath))
            threat.uriString != null -> {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(threat.uriString))
                } catch (_: Exception) {
                    false
                }
            }
            else -> false
        }
    }

    suspend fun deleteQuarantinedPermanently(entity: QuarantineItemEntity): Boolean = withContext(Dispatchers.IO) {
        val file = File(entity.quarantinePath)
        if (!file.exists()) return@withContext true
        shredLocalFile(file)
    }

    private fun shredLocalFile(file: File): Boolean {
        if (!file.exists()) return false
        return try {
            val length = file.length().coerceAtMost(2L * 1024L * 1024L)
            if (length > 0L) {
                FileOutputStream(file).use { out ->
                    val zeros = ByteArray(4096)
                    var remaining = length
                    while (remaining > 0) {
                        val chunk = minOf(remaining, zeros.size.toLong()).toInt()
                        out.write(zeros, 0, chunk)
                        remaining -= chunk
                    }
                    out.fd.sync()
                }
            }
            file.delete()
        } catch (_: Exception) {
            file.delete()
        }
    }

    private fun inspectLocalFile(file: File, isInSandbox: Boolean, lang: AppLanguage): FileThreatItem? {
        if (!file.exists() || !file.canRead()) return null
        val size = file.length()
        if (size == 0L) return null

        val headerAndHash = FileInputStream(file).use { stream ->
            analyzeStream(file.name, size, stream, lang)
        } ?: return null

        val labPrefix = t(lang, "უსაფრთხოების ტესტ-ლაბი", "Security Test Lab", "Тест-лаборатория")
        return FileThreatItem(
            id = UUID.randomUUID().toString(),
            fileName = file.name,
            displayPath = if (isInSandbox) "$labPrefix/${file.name}" else file.absolutePath,
            localPath = file.absolutePath,
            sizeBytes = size,
            sha256 = headerAndHash.sha256,
            severity = headerAndHash.severity,
            category = headerAndHash.category,
            description = headerAndHash.description,
            isInSandbox = isInSandbox
        )
    }

    private fun inspectSafDocument(
        uri: Uri,
        fileName: String,
        displayPath: String,
        mimeType: String,
        sizeBytes: Long,
        lang: AppLanguage
    ): FileThreatItem? {
        if (sizeBytes <= 0L) return null
        val analysis = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                analyzeStream(fileName, sizeBytes, stream, lang)
            }
        } catch (_: Exception) {
            null
        } ?: return null

        return FileThreatItem(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            displayPath = displayPath,
            uriString = uri.toString(),
            sizeBytes = sizeBytes,
            sha256 = analysis.sha256,
            severity = analysis.severity,
            category = analysis.category,
            description = analysis.description
        )
    }

    private data class StreamAnalysisResult(
        val sha256: String,
        val severity: ThreatSeverity,
        val category: ThreatCategory,
        val description: String
    )

    private fun analyzeStream(
        fileName: String,
        sizeBytes: Long,
        input: InputStream,
        lang: AppLanguage
    ): StreamAnalysisResult? {
        val digest = MessageDigest.getInstance("SHA-256")
        val headBuffer = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var totalRead = 0L
        val maxHeadBytes = 65536

        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
            if (headBuffer.size() < maxHeadBytes) {
                val toCopy = minOf(read, maxHeadBytes - headBuffer.size())
                headBuffer.write(buffer, 0, toCopy)
            }
            totalRead += read
            if (totalRead > 150L * 1024L * 1024L) break
        }

        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        val headBytes = headBuffer.toByteArray()
        val headText = String(headBytes, Charsets.UTF_8)

        // 1. Exact SHA-256 signature match
        KNOWN_MALWARE_HASHES[sha256]?.let { malwareName ->
            return StreamAnalysisResult(
                sha256 = sha256,
                severity = ThreatSeverity.HIGH,
                category = ThreatCategory.SIGNATURE_MATCH,
                description = t(
                    lang,
                    "აღმოჩენილია ცნობილი სიგნატურა ($malwareName) • SHA-256 დამთხვევა",
                    "Known signature matched ($malwareName) • SHA-256 verified",
                    "Обнаружена известная сигнатура ($malwareName) • совпадение SHA-256"
                )
            )
        }

        // 2. EICAR test bytes inside any file
        if (containsBytes(headBytes, buildEicarBytes())) {
            return StreamAnalysisResult(
                sha256 = sha256,
                severity = ThreatSeverity.HIGH,
                category = ThreatCategory.SIGNATURE_MATCH,
                description = t(
                    lang,
                    "აღმოჩენილია უსაფრთხო EICAR ანტივირუსული ტესტ-სიგნატურა",
                    "Harmless EICAR standard antivirus test signature detected",
                    "Обнаружена безопасная тестовая сигнатура EICAR"
                )
            )
        }

        // 3. Double extension spoofing
        val lowerName = fileName.lowercase()
        val parts = lowerName.split('.')
        if (parts.size >= 3) {
            val prevExt = parts[parts.size - 2]
            val finalExt = parts.last()
            if (prevExt in DOC_OR_MEDIA_EXTENSIONS && (finalExt == "apk" || finalExt in BINARY_EXTENSIONS || finalExt in SCRIPT_EXTENSIONS)) {
                return StreamAnalysisResult(
                    sha256 = sha256,
                    severity = ThreatSeverity.HIGH,
                    category = ThreatCategory.DOUBLE_EXTENSION,
                    description = t(
                        lang,
                        "ფაილი იყენებს შენიღბულ ორმაგ გაფართოებას (.$prevExt.$finalExt)",
                        "File uses a disguised double extension (.$prevExt.$finalExt)",
                        "Файл использует маскирующее двойное расширение (.$prevExt.$finalExt)"
                    )
                )
            }
        }

        // 4. Magic-byte executable detection
        if (headBytes.size >= 4) {
            val isPeExecutable = headBytes[0] == 0x4D.toByte() && headBytes[1] == 0x5A.toByte()
            val isElfBinary = headBytes[0] == 0x7F.toByte() &&
                headBytes[1] == 'E'.code.toByte() &&
                headBytes[2] == 'L'.code.toByte() &&
                headBytes[3] == 'F'.code.toByte()

            val ext = lowerName.substringAfterLast('.', "")
            if (isPeExecutable && ext !in setOf("exe", "dll", "msi")) {
                return StreamAnalysisResult(
                    sha256 = sha256,
                    severity = ThreatSeverity.HIGH,
                    category = ThreatCategory.SUSPICIOUS_EXECUTABLE,
                    description = t(
                        lang,
                        "ფაილის სათაური შეიცავს Windows PE (MZ) შესრულებად კოდს შეუსაბამო გაფართოებით",
                        "File header contains Windows PE (MZ) executable bytes with mismatched extension",
                        "Заголовок содержит исполняемый код Windows PE (MZ) с несоответствующим расширением"
                    )
                )
            }
            if (isPeExecutable || (isElfBinary && ext !in setOf("so", "elf"))) {
                return StreamAnalysisResult(
                    sha256 = sha256,
                    severity = ThreatSeverity.MEDIUM,
                    category = ThreatCategory.SUSPICIOUS_EXECUTABLE,
                    description = t(
                        lang,
                        "მოწყობილობაში აღმოჩენილია არასტანდარტული შესრულებადი ბინარული ფაილი",
                        "Non-standard executable binary detected in storage",
                        "В памяти обнаружен нестандартный исполняемый бинарный файл"
                    )
                )
            }
        }

        // 5. Script heuristic analysis
        val ext = lowerName.substringAfterLast('.', "")
        if (ext in SCRIPT_EXTENSIONS) {
            val lowerText = headText.lowercase()
            for (pattern in DANGEROUS_SCRIPT_PATTERNS) {
                val matched = when (pattern) {
                    is String -> lowerText.contains(pattern)
                    is Pair<*, *> -> lowerText.contains(pattern.first as String) && lowerText.contains(pattern.second as String)
                    else -> false
                }
                if (matched) {
                    return StreamAnalysisResult(
                        sha256 = sha256,
                        severity = ThreatSeverity.HIGH,
                        category = ThreatCategory.MALICIOUS_SCRIPT,
                        description = t(
                            lang,
                            "სკრიპტი შეიცავს პოტენციურად საშიშ სისტემურ ბრძანებებს",
                            "Script contains potentially dangerous system commands",
                            "Скрипт содержит потенциально опасные системные команды"
                        )
                    )
                }
            }
        }

        // 6. Unverified sideloaded APK file sitting in storage
        if (ext == "apk") {
            return StreamAnalysisResult(
                sha256 = sha256,
                severity = ThreatSeverity.MEDIUM,
                category = ThreatCategory.SIDELOADED_APK,
                description = t(
                    lang,
                    "გარე საინსტალაციო APK პაკეტი — გადაამოწმეთ წყარო დაყენებამდე",
                    "External APK installer package — verify source before installing",
                    "Внешний установочный APK-пакет — проверьте источник перед установкой"
                )
            )
        }

        return null
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16384)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun traverseSafTree(
        treeUri: Uri,
        onDocument: suspend (uri: Uri, name: String, mimeType: String, size: Long, relativePath: String) -> Unit
    ) {
        val resolver: ContentResolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri) ?: return
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootDocId to "")

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        var visitedDirs = 0
        while (queue.isNotEmpty() && visitedDirs < 200) {
            currentCoroutineContext().ensureActive()
            val (parentId, parentPath) = queue.removeFirst()
            visitedDirs++

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            try {
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "file" else "file"
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                        val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                        val relPath = if (parentPath.isEmpty()) name else "$parentPath/$name"

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(docId to relPath)
                        } else {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            onDocument(docUri, name, mime, size, relPath)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}
