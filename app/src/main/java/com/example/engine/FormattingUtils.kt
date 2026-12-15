package com.example.engine

import com.example.i18n.AppLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object FormattingUtils {
    fun formatBytes(bytes: Long, lang: AppLanguage = AppLanguage.KA): String {
        val units = when (lang) {
            AppLanguage.KA -> arrayOf("ბ", "კბ", "მბ", "გბ", "ტბ")
            AppLanguage.EN -> arrayOf("B", "KB", "MB", "GB", "TB")
            AppLanguage.RU -> arrayOf("Б", "КБ", "МБ", "ГБ", "ТБ")
        }
        if (bytes <= 0L) return "0 ${units[0]}"
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            "$bytes ${units[0]}"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun formatTimestamp(millis: Long): String {
        val sdf = SimpleDateFormat("dd.MM.yyyy • HH:mm", Locale.getDefault())
        return sdf.format(Date(millis))
    }

    fun shortenHash(hash: String): String {
        return if (hash.length > 16) "${hash.take(8)}…${hash.takeLast(8)}" else hash
    }
}
