package com.example.engine

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import com.example.i18n.AppLanguage
import com.example.model.AppRiskLevel
import com.example.model.AppSecurityItem
import com.example.model.SystemCheckItem
import com.example.model.ThreatSeverity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class SecurityAuditEngine(private val context: Context) {

    private fun t(lang: AppLanguage, ka: String, en: String, ru: String): String = when (lang) {
        AppLanguage.KA -> ka
        AppLanguage.EN -> en
        AppLanguage.RU -> ru
    }

    suspend fun auditInstalledApps(lang: AppLanguage = AppLanguage.KA): List<AppSecurityItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val results = mutableListOf<AppSecurityItem>()
        val seenPackages = mutableSetOf<String>()

        for (info in resolveInfos) {
            currentCoroutineContext().ensureActive()
            val pkgName = info.activityInfo?.packageName ?: continue
            if (!seenPackages.add(pkgName)) continue

            val pkgInfo: PackageInfo = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkgName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkgName, PackageManager.GET_PERMISSIONS)
                }
            } catch (_: Exception) {
                continue
            }

            val appInfo = pkgInfo.applicationInfo ?: continue
            val appName = appInfo.loadLabel(pm).toString()
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isDebuggable = (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val requestedPermissions = pkgInfo.requestedPermissions?.toList().orEmpty()

            val installer = resolveInstallerName(pm, pkgName, lang)
            val sourceFile = appInfo.sourceDir?.let { File(it) }
            val apkSize = if (sourceFile?.exists() == true) sourceFile.length() else 0L
            val apkHash = if (sourceFile != null && sourceFile.exists() && sourceFile.canRead() && apkSize <= 50L * 1024L * 1024L) {
                computeSha256(sourceFile)
            } else {
                "—"
            }

            val riskReasons = mutableListOf<String>()
            val dangerousPerms = mutableListOf<String>()

            val hasInternet = "android.permission.INTERNET" in requestedPermissions
            val hasSms = "android.permission.READ_SMS" in requestedPermissions ||
                "android.permission.RECEIVE_SMS" in requestedPermissions
            val hasMic = "android.permission.RECORD_AUDIO" in requestedPermissions
            val hasLocation = "android.permission.ACCESS_FINE_LOCATION" in requestedPermissions
            val hasContacts = "android.permission.READ_CONTACTS" in requestedPermissions
            val hasCallLog = "android.permission.READ_CALL_LOG" in requestedPermissions
            val hasOverlay = "android.permission.SYSTEM_ALERT_WINDOW" in requestedPermissions
            val hasInstallPackages = "android.permission.REQUEST_INSTALL_PACKAGES" in requestedPermissions
            val hasCamera = "android.permission.CAMERA" in requestedPermissions

            if (hasSms) dangerousPerms.add(t(lang, "SMS წაკითხვა", "Read SMS", "Чтение SMS"))
            if (hasMic) dangerousPerms.add(t(lang, "მიკროფონი", "Microphone", "Микрофон"))
            if (hasLocation) dangerousPerms.add(t(lang, "ზუსტი მდებარეობა", "Precise Location", "Точная геолокация"))
            if (hasContacts) dangerousPerms.add(t(lang, "კონტაქტები", "Contacts", "Контакты"))
            if (hasCallLog) dangerousPerms.add(t(lang, "ზარების ისტორია", "Call Log", "Журнал звонков"))
            if (hasOverlay) dangerousPerms.add(t(lang, "ეკრანზე გადაფარვა", "Display Overlay", "Поверх окон"))
            if (hasInstallPackages) dangerousPerms.add(t(lang, "აპების ინსტალაცია", "Install Packages", "Установка пакетов"))
            if (hasCamera) dangerousPerms.add(t(lang, "კამერა", "Camera", "Камера"))

            var riskScore = 0
            if (hasSms && hasInternet && !isSystem) {
                riskScore += 3
                riskReasons.add(
                    t(
                        lang,
                        "SMS და ინტერნეტ-წვდომის კომბინაცია (OTP/შეტყობინებების რისკი)",
                        "SMS + Internet permission combination (OTP/message interception risk)",
                        "Комбинация SMS и интернета (риск перехвата кодов/сообщений)"
                    )
                )
            }
            if (hasMic && hasLocation && hasInternet && !isSystem) {
                riskScore += 2
                riskReasons.add(
                    t(
                        lang,
                        "მიკროფონის, GPS-ის და ქსელის ერთობლივი უფლებები",
                        "Combined Microphone, GPS, and Network access",
                        "Совместный доступ к микрофону, GPS и сети"
                    )
                )
            }
            if (hasContacts && hasCallLog && hasInternet && !isSystem) {
                riskScore += 2
                riskReasons.add(
                    t(
                        lang,
                        "კონტაქტებსა და ზარების ისტორიაზე წვდომა ქსელთან ერთად",
                        "Contacts & Call Log access paired with Internet",
                        "Доступ к контактам и журналу звонков вместе с интернетом"
                    )
                )
            }
            if (hasOverlay && !isSystem) {
                riskScore += 1
                riskReasons.add(
                    t(
                        lang,
                        "შეუძლია სხვა აპლიკაციებზე ფანჯრის გადაფარვა (Overlay)",
                        "Can draw overlays over other apps",
                        "Может отображаться поверх других приложений"
                    )
                )
            }
            if (hasInstallPackages && !isSystem) {
                riskScore += 2
                riskReasons.add(
                    t(
                        lang,
                        "უფლება აქვს დააინსტალიროს სხვა APK პაკეტები",
                        "Allowed to install other APK packages",
                        "Разрешена установка сторонних APK-пакетов"
                    )
                )
            }
            if (isDebuggable && pkgName != context.packageName) {
                riskScore += 2
                riskReasons.add(
                    t(
                        lang,
                        "აპლიკაცია აწყობილია Debug რეჟიმში",
                        "Application is built in Debuggable mode",
                        "Приложение собрано в режиме отладки (Debug)"
                    )
                )
            }
            val unknownSourceTag = t(lang, "უცნობი წყარო (Sideload)", "Unknown Source (Sideload)", "Неизвестный источник (Sideload)")
            if (!isSystem && installer == unknownSourceTag && pkgName != context.packageName) {
                riskScore += 1
                riskReasons.add(
                    t(
                        lang,
                        "დაინსტალირებულია Play Store-ის გარეშე",
                        "Installed outside Google Play Store",
                        "Установлено вне Google Play Store"
                    )
                )
            }

            val riskLevel = when {
                riskScore >= 4 -> AppRiskLevel.HIGH_RISK
                riskScore >= 2 -> AppRiskLevel.CAUTION
                else -> AppRiskLevel.SAFE
            }

            results.add(
                AppSecurityItem(
                    packageName = pkgName,
                    appName = appName,
                    versionName = pkgInfo.versionName ?: "1.0",
                    installerSource = installer,
                    isSystemApp = isSystem,
                    isDebuggable = isDebuggable,
                    apkSizeBytes = apkSize,
                    apkSha256 = apkHash,
                    riskLevel = riskLevel,
                    riskReasons = riskReasons,
                    dangerousPermissions = dangerousPerms
                )
            )
        }

        results.sortedWith(compareByDescending<AppSecurityItem> { it.riskLevel.ordinal }.thenBy { it.appName.lowercase() })
    }

    suspend fun runSystemSecurityChecks(lang: AppLanguage = AppLanguage.KA): List<SystemCheckItem> = withContext(Dispatchers.IO) {
        val checks = mutableListOf<SystemCheckItem>()

        // 1. Device Lock Screen Security
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceSecure = keyguardManager?.isDeviceSecure == true
        checks.add(
            SystemCheckItem(
                id = "lock_screen",
                title = t(lang, "ეკრანის დაბლოკვა (PIN / ბიომეტრია)", "Screen Lock (PIN / Biometrics)", "Блокировка экрана (PIN / Биометрия)"),
                description = if (isDeviceSecure) {
                    t(lang, "მოწყობილობა დაცულია დაბლოკვის ეკრანით და მონაცემთა დაშიფვრით.", "Device is protected with screen lock and encryption.", "Устройство защищено блокировкой экрана и шифрованием данных.")
                } else {
                    t(lang, "დაბლოკვის ეკრანი არ არის დაყენებული — დააყენეთ PIN ან ბიომეტრია.", "No screen lock configured — set up a PIN or biometrics.", "Блокировка экрана не настроена — задайте PIN или биометрию.")
                },
                passed = isDeviceSecure,
                statusLabel = if (isDeviceSecure) t(lang, "დაცულია", "Protected", "Защищено") else t(lang, "რისკი", "At Risk", "Риск"),
                severity = ThreatSeverity.HIGH,
                settingsAction = Settings.ACTION_SECURITY_SETTINGS
            )
        )

        // 2. USB Debugging (ADB)
        val adbEnabled = try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        } catch (_: Exception) {
            false
        }
        checks.add(
            SystemCheckItem(
                id = "usb_debugging",
                title = t(lang, "USB გამართვა (ADB Debugging)", "USB Debugging (ADB)", "Отладка по USB (ADB)"),
                description = if (!adbEnabled) {
                    t(lang, "USB გამართვა გამორთულია — გარე კომპიუტერიდან წვდომა დაბლოკილია.", "USB debugging is disabled — external debug access is blocked.", "Отладка по USB выключена — внешний доступ заблокирован.")
                } else {
                    t(lang, "USB გამართვა ჩართულია. ყოველდღიური გამოყენებისას რეკომენდებულია გამორთვა.", "USB debugging is enabled. Turning it off is recommended for daily use.", "Отладка по USB включена. Рекомендуется отключать при обычном использовании.")
                },
                passed = !adbEnabled,
                statusLabel = if (!adbEnabled) t(lang, "გამორთულია", "Disabled", "Выключена") else t(lang, "ჩართულია", "Enabled", "Включена"),
                severity = ThreatSeverity.MEDIUM,
                settingsAction = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            )
        )

        // 3. Developer Options
        val devOptionsEnabled = try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        } catch (_: Exception) {
            false
        }
        checks.add(
            SystemCheckItem(
                id = "dev_options",
                title = t(lang, "დეველოპერის პარამეტრები", "Developer Options", "Параметры разработчика"),
                description = if (!devOptionsEnabled) {
                    t(lang, "სისტემური დეველოპერის რეჟიმი გამორთულია.", "System developer options are turned off.", "Системный режим разработчика отключён.")
                } else {
                    t(lang, "დეველოპერის რეჟიმი აქტიურია.", "Developer options are currently active.", "Режим разработчика активен.")
                },
                passed = !devOptionsEnabled,
                statusLabel = if (!devOptionsEnabled) t(lang, "დახურულია", "Off", "Выключен") else t(lang, "აქტიურია", "Active", "Активен"),
                severity = ThreatSeverity.LOW,
                settingsAction = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            )
        )

        // 4. Root / Test-Keys Integrity
        val rootIndicators = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/app/Superuser.apk"
        ).any { File(it).exists() }
        val hasTestKeys = Build.TAGS?.contains("test-keys") == true
        val integrityPassed = !rootIndicators && !hasTestKeys
        checks.add(
            SystemCheckItem(
                id = "system_integrity",
                title = t(lang, "სისტემის მთლიანობა (Root / Test-Keys)", "System Integrity (Root / Test-Keys)", "Целостность системы (Root / Test-Keys)"),
                description = if (integrityPassed) {
                    t(lang, "Root-წვდომის ბინარები და არაოფიციალური Build ტეგები არ დაფიქსირდა.", "No root binaries or unofficial test-keys build tags detected.", "Root-бинары и неофициальные build-теги не обнаружены.")
                } else {
                    t(lang, "დაფიქსირდა Root ან Test-Keys სისტემური გარემო — ფაილების უსაფრთხოება შეზღუდულია.", "Root or test-keys environment detected — OS sandboxing may be weakened.", "Обнаружена среда Root или test-keys — системная защита ослаблена.")
                },
                passed = integrityPassed,
                statusLabel = if (integrityPassed) t(lang, "ნორმალური", "Verified", "Норма") else t(lang, "გაფრთხილება", "Warning", "Предупреждение"),
                severity = ThreatSeverity.HIGH,
                settingsAction = null
            )
        )

        // 5. Android Security Patch Level
        val patchLevel = Build.VERSION.SECURITY_PATCH
        checks.add(
            SystemCheckItem(
                id = "security_patch",
                title = t(lang, "Android უსაფრთხოების პატჩი", "Android Security Patch", "Патч безопасности Android"),
                description = t(
                    lang,
                    "მიმდინარე სისტემური უსაფრთხოების განახლების დონე: $patchLevel (Android ${Build.VERSION.RELEASE}).",
                    "Current system security patch level: $patchLevel (Android ${Build.VERSION.RELEASE}).",
                    "Текущий уровень патча безопасности: $patchLevel (Android ${Build.VERSION.RELEASE})."
                ),
                passed = true,
                statusLabel = patchLevel,
                severity = ThreatSeverity.LOW,
                settingsAction = Settings.ACTION_DEVICE_INFO_SETTINGS
            )
        )

        // 6. Network & VPN Posture
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = try {
            val activeNetwork = cm?.activeNetwork
            cm?.getNetworkCapabilities(activeNetwork)
        } catch (_: SecurityException) {
            null
        }
        val hasVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val hasValidatedNet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        checks.add(
            SystemCheckItem(
                id = "network_vpn",
                title = t(lang, "ქსელის კავშირი და VPN დაცვა", "Network & VPN Protection", "Сетевое подключение и VPN"),
                description = when {
                    hasVpn -> t(lang, "აქტიურია დაშიფრული VPN გვირაბი.", "An encrypted VPN tunnel is active.", "Активен зашифрованный VPN-туннель.")
                    hasValidatedNet -> t(lang, "ქსელური კავშირი ვალიდურია; საჯარო Wi-Fi-ზე სასურველია VPN.", "Network is validated; using VPN is recommended on public Wi-Fi.", "Сеть активна; в публичных Wi-Fi сетях рекомендуется VPN.")
                    else -> t(lang, "აქტიური ინტერნეტ-კავშირი არ ფიქსირდება (ოფლაინ რეჟიმი).", "No active internet connection detected (offline mode).", "Активное интернет-соединение отсутствует (офлайн).")
                },
                passed = hasVpn || !hasValidatedNet,
                statusLabel = when {
                    hasVpn -> t(lang, "VPN აქტიურია", "VPN Active", "VPN активен")
                    hasValidatedNet -> t(lang, "VPN-ის გარეშე", "No VPN", "Без VPN")
                    else -> t(lang, "ოფლაინ", "Offline", "Офлайн")
                },
                severity = ThreatSeverity.LOW,
                settingsAction = Settings.ACTION_VPN_SETTINGS
            )
        )

        checks
    }

    private fun resolveInstallerName(pm: PackageManager, packageName: String, lang: AppLanguage): String {
        val installerPkg = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
        } catch (_: Exception) {
            null
        }

        return when (installerPkg) {
            "com.android.vending" -> "Google Play Store"
            "com.google.android.packageinstaller", "com.android.packageinstaller" ->
                t(lang, "პაკეტის ინსტალერი", "Package Installer", "Установщик пакетов")
            null -> t(lang, "უცნობი წყარო (Sideload)", "Unknown Source (Sideload)", "Неизвестный источник (Sideload)")
            else -> installerPkg
        }
    }

    private fun computeSha256(file: File): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(16384)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            "—"
        }
    }
}
