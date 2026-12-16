package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import com.example.i18n.AppLanguage
import com.example.model.JunkCategory
import com.example.model.JunkFileItem
import com.example.model.StorageOverview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class CleanupResult(
    val deletedCount: Int,
    val freedBytes: Long
)

class StorageCleanerEngine(private val context: Context) {

    companion object {
        private val TEMP_EXTENSIONS = setOf(
            "tmp", "temp", "log", "bak", "old", "chk", "dmp", "crdownload", "part", "swp", "cache"
        )
        private val TEMP_EXACT_NAMES = setOf("thumbs.db", ".ds_store", "desktop.ini")
        private val CACHE_DIR_KEYWORDS = setOf(".thumbnails", "thumbnails", "cache", "temp", "logs")
    }

    private fun t(lang: AppLanguage, ka: String, en: String, ru: String): String = when (lang) {
        AppLanguage.KA -> ka
        AppLanguage.EN -> en
        AppLanguage.RU -> ru
    }

    fun getDeviceStorageOverview(cleanableBytes: Long = 0L): StorageOverview {
        val statFs = StatFs(Environment.getDataDirectory().path)
        val total = statFs.totalBytes
        val free = statFs.availableBytes
        val used = (total - free).coerceAtLeast(0L)
        val appCache = calculateLocalCacheBytes()
        return StorageOverview(
            totalBytes = total,
            usedBytes = used,
            freeBytes = free,
            appCacheBytes = appCache,
            cleanableBytes = cleanableBytes
        )
    }

    private fun calculateLocalCacheBytes(): Long {
        val dirs = listOfNotNull(context.cacheDir, context.externalCacheDir, context.codeCacheDir)
        var total = 0L
        for (dir in dirs) {
            dir.walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        }
        return total
    }

    suspend fun analyzeJunkFiles(
        authorizedTreeUris: List<Uri>,
        lang: AppLanguage = AppLanguage.KA
    ): List<JunkFileItem> = withContext(Dispatchers.IO) {
        val junkItems = mutableListOf<JunkFileItem>()

        // 1. App Cache & Temp Directories
        val localCacheDirs = listOfNotNull(
            context.cacheDir to t(lang, "შიდა აპლიკაციის ქეში", "Internal App Cache", "Внутренний кэш"),
            context.externalCacheDir to t(lang, "გარე აპლიკაციის ქეში", "External App Cache", "Внешний кэш"),
            context.codeCacheDir to t(lang, "კოდის დროებითი ქეში", "Code Temp Cache", "Временный кэш кода")
        )
        for ((dir, label) in localCacheDirs) {
            dir.walkTopDown()
                .filter { it.isFile }
                .forEach { file ->
                    currentCoroutineContext().ensureActive()
                    junkItems.add(
                        JunkFileItem(
                            id = UUID.randomUUID().toString(),
                            name = file.name,
                            displayPath = "$label/${file.name}",
                            localPath = file.absolutePath,
                            sizeBytes = file.length(),
                            category = JunkCategory.APP_CACHE,
                            reason = t(
                                lang,
                                "აპლიკაციის დროებითი ქეშ-ფაილი",
                                "Temporary application cache file",
                                "Временный кэш-файл приложения"
                            )
                        )
                    )
                }
        }

        // 2. Analyze user-authorized SAF folders for residuals, empty files, APKs & duplicates
        val sizeBuckets = mutableMapOf<Long, MutableList<SafCandidate>>()
        val resolver = context.contentResolver

        for (treeUri in authorizedTreeUris) {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri) ?: continue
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
                                continue
                            }

                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val lower = name.lowercase()
                            val ext = lower.substringAfterLast('.', "")
                            val inThumbOrCacheFolder = parentPath.lowercase().split('/').any { it in CACHE_DIR_KEYWORDS }

                            when {
                                size == 0L && !lower.startsWith(".") -> {
                                    junkItems.add(
                                        JunkFileItem(
                                            id = UUID.randomUUID().toString(),
                                            name = name,
                                            displayPath = relPath,
                                            uriString = docUri.toString(),
                                            sizeBytes = 0L,
                                            category = JunkCategory.EMPTY_FILES,
                                            reason = t(
                                                lang,
                                                "ცარიელი 0-ბაიტიანი ნარჩენი ფაილი",
                                                "Empty 0-byte residual file",
                                                "Пустой остаточный файл (0 Б)"
                                            ),
                                            isSelected = false
                                        )
                                    )
                                }
                                ext in TEMP_EXTENSIONS || lower in TEMP_EXACT_NAMES || lower.startsWith("~$") -> {
                                    junkItems.add(
                                        JunkFileItem(
                                            id = UUID.randomUUID().toString(),
                                            name = name,
                                            displayPath = relPath,
                                            uriString = docUri.toString(),
                                            sizeBytes = size,
                                            category = JunkCategory.TEMP_RESIDUALS,
                                            reason = t(
                                                lang,
                                                "დროებითი / სარეზერვო ნარჩენი (.$ext)",
                                                "Temporary / backup residual (.$ext)",
                                                "Временный / резервный остаток (.$ext)"
                                            ),
                                            isSelected = false
                                        )
                                    )
                                }
                                inThumbOrCacheFolder -> {
                                    junkItems.add(
                                        JunkFileItem(
                                            id = UUID.randomUUID().toString(),
                                            name = name,
                                            displayPath = relPath,
                                            uriString = docUri.toString(),
                                            sizeBytes = size,
                                            category = JunkCategory.THUMBNAIL_CACHE,
                                            reason = t(
                                                lang,
                                                "მინიატურების ან ქეშის საქაღალდის ნარჩენი",
                                                "Thumbnail or cache folder residual",
                                                "Остаток из папки кэша или миниатюр"
                                            ),
                                            isSelected = false
                                        )
                                    )
                                }
                                ext == "apk" -> {
                                    junkItems.add(
                                        JunkFileItem(
                                            id = UUID.randomUUID().toString(),
                                            name = name,
                                            displayPath = relPath,
                                            uriString = docUri.toString(),
                                            sizeBytes = size,
                                            category = JunkCategory.APK_INSTALLERS,
                                            reason = t(
                                                lang,
                                                "საინსტალაციო APK პაკეტი (დაყენების შემდეგ ზედმეტია)",
                                                "APK installer package (unneeded after install)",
                                                "Установочный APK-пакет (лишний после установки)"
                                            ),
                                            isSelected = false
                                        )
                                    )
                                }
                                size in 1024L..(50L * 1024L * 1024L) -> {
                                    sizeBuckets.getOrPut(size) { mutableListOf() }.add(
                                        SafCandidate(docUri, name, relPath, size)
                                    )
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }

        // 3. Detect exact duplicate files by SHA-256 content hash
        for ((_, candidates) in sizeBuckets) {
            if (candidates.size < 2) continue
            val seenHashes = mutableMapOf<String, String>()
            for (candidate in candidates) {
                currentCoroutineContext().ensureActive()
                val hash = computeUriSha256(candidate.uri) ?: continue
                val originalName = seenHashes[hash]
                if (originalName != null) {
                    junkItems.add(
                        JunkFileItem(
                            id = UUID.randomUUID().toString(),
                            name = candidate.name,
                            displayPath = candidate.relativePath,
                            uriString = candidate.uri.toString(),
                            sizeBytes = candidate.sizeBytes,
                            category = JunkCategory.DUPLICATE_FILES,
                            reason = t(
                                lang,
                                "ზუსტი დუბლიკატი ფაილისა: $originalName",
                                "Exact duplicate of: $originalName",
                                "Точный дубликат файла: $originalName"
                            ),
                            isSelected = false
                        )
                    )
                } else {
                    seenHashes[hash] = candidate.name
                }
            }
        }

        junkItems.sortedByDescending { it.sizeBytes }
    }

    suspend fun cleanSelectedItems(items: List<JunkFileItem>): CleanupResult = withContext(Dispatchers.IO) {
        var deletedCount = 0
        var freedBytes = 0L
        val allowedCacheRoots = listOfNotNull(
            context.cacheDir,
            context.externalCacheDir,
            context.codeCacheDir
        ).mapNotNull { runCatching { it.canonicalPath }.getOrNull() }

        for (item in items.filter { it.isSelected }) {
            currentCoroutineContext().ensureActive()
            val deleted = when {
                item.localPath != null -> {
                    val file = File(item.localPath)
                    val canonical = runCatching { file.canonicalPath }.getOrNull()
                    val isInsideAllowedCache = canonical != null && allowedCacheRoots.any { root ->
                        canonical.startsWith("$root${File.separator}")
                    }
                    isInsideAllowedCache && file.exists() && file.isFile && file.delete()
                }
                item.uriString != null -> {
                    try {
                        DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(item.uriString))
                    } catch (_: Exception) {
                        false
                    }
                }
                else -> false
            }
            if (deleted) {
                deletedCount++
                freedBytes += item.sizeBytes
            }
        }

        CleanupResult(deletedCount = deletedCount, freedBytes = freedBytes)
    }

    private fun computeUriSha256(uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(16384)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class SafCandidate(
        val uri: Uri,
        val name: String,
        val relativePath: String,
        val sizeBytes: Long
    )
}
