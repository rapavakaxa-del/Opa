package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.AntivirusScannerEngine
import com.example.engine.SecurityAuditEngine
import com.example.engine.StorageCleanerEngine
import com.example.model.ThreatCategory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `app name matches ShieldGuard`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ShieldGuard", appName)
    }

    @Test
    fun `antivirus detects eicar signature, quarantines, and shreds permanently`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AntivirusScannerEngine(context)

        val sample = engine.createEicarTestSample()
        assertTrue(sample.exists())

        val scanResult = engine.scanAllTargets(emptyList()) { _, _, _ -> }
        val eicarThreat = scanResult.threats.firstOrNull { it.fileName == "eicar_antivirus_test.txt" }
        assertNotNull(eicarThreat)
        assertEquals(ThreatCategory.SIGNATURE_MATCH, eicarThreat!!.category)

        val quarantined = engine.quarantineThreat(eicarThreat)
        assertNotNull(quarantined)
        assertFalse(sample.exists())
        assertTrue(File(quarantined!!.quarantinePath).exists())

        val shredded = engine.deleteQuarantinedPermanently(quarantined)
        assertTrue(shredded)
        assertFalse(File(quarantined.quarantinePath).exists())
    }

    @Test
    fun `antivirus detects disguised double extension and malicious script`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sandbox = File(context.filesDir, "scan_sandbox").apply { mkdirs() }
        val disguised = File(sandbox, "invoice.pdf.apk").apply { writeText("dummy apk payload") }
        val badScript = File(sandbox, "cleanup.sh").apply { writeText("#!/bin/sh\nrm -rf /\n") }

        val engine = AntivirusScannerEngine(context)
        val result = engine.scanAllTargets(emptyList()) { _, _, _ -> }

        assertTrue(result.threats.any { it.fileName == "invoice.pdf.apk" && it.category == ThreatCategory.DOUBLE_EXTENSION })
        assertTrue(result.threats.any { it.fileName == "cleanup.sh" && it.category == ThreatCategory.MALICIOUS_SCRIPT })

        disguised.delete()
        badScript.delete()
    }

    @Test
    fun `storage cleaner analyzes and deletes local cache files`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File(context.cacheDir, "residual_cache.tmp").apply { writeBytes(ByteArray(2048)) }

        val cleaner = StorageCleanerEngine(context)
        val items = cleaner.analyzeJunkFiles(emptyList())
        assertTrue(items.any { it.name == "residual_cache.tmp" })

        val result = cleaner.cleanSelectedItems(items)
        assertTrue(result.deletedCount >= 1)
        assertTrue(result.freedBytes >= 2048L)
        assertFalse(tempFile.exists())
    }

    @Test
    fun `storage cleaner refuses to delete files outside cache directories`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sensitiveFile = File(context.filesDir, "user_important.txt").apply { writeText("keep me") }

        val cleaner = StorageCleanerEngine(context)
        val craftedItem = com.example.model.JunkFileItem(
            id = "crafted-1",
            name = "user_important.txt",
            displayPath = sensitiveFile.absolutePath,
            localPath = sensitiveFile.absolutePath,
            sizeBytes = sensitiveFile.length(),
            category = com.example.model.JunkCategory.TEMP_RESIDUALS,
            reason = "test",
            isSelected = true
        )

        val result = cleaner.cleanSelectedItems(listOf(craftedItem))
        assertEquals(0, result.deletedCount)
        assertTrue(sensitiveFile.exists())
        sensitiveFile.delete()
    }

    @Test
    fun `security audit engine runs system posture checks cleanly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audit = SecurityAuditEngine(context)
        val checks = audit.runSystemSecurityChecks()
        assertTrue(checks.isNotEmpty())
    }
}
