package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.FormattingUtils
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocalAppStrings
import com.example.model.ScanPhase
import com.example.ui.components.SecurityRadarGauge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanSecondary
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.SecurityMonoFamily
import com.example.viewmodel.SecurityUiState

@Composable
fun ShieldDashboardScreen(
    uiState: SecurityUiState,
    onStartFullScan: () -> Unit,
    onCancelScan: () -> Unit,
    onPickFolder: () -> Unit,
    onPickSingleFile: () -> Unit,
    onNavigateToScanner: () -> Unit,
    onNavigateToCleaner: () -> Unit,
    onNavigateToReport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val s = LocalAppStrings.current

    val isScanning = uiState.scanProgress.phase == ScanPhase.SCANNING_FILES ||
        uiState.scanProgress.phase == ScanPhase.SCANNING_APPS ||
        uiState.scanProgress.phase == ScanPhase.CHECKING_SYSTEM

    val report = uiState.latestReport
    val failedSystemCount = uiState.systemChecks.count { !it.passed }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_cyber_shield_banner_1797290817175),
                            contentDescription = s.shieldTitle,
                            contentScale = ContentScale.Crop,
                            alpha = 0.28f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(340.dp)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(340.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.40f),
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                                        )
                                    )
                                )
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = s.shieldTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(20.dp)
                                ) {
                                    Text(
                                        text = if (uiState.authorizedFolders.isEmpty()) s.basicMode else s.foldersCount(uiState.authorizedFolders.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            SecurityRadarGauge(
                                score = report?.securityScore,
                                scanProgress = uiState.scanProgress,
                                threatsCount = uiState.threats.size
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = when {
                                    isScanning -> uiState.scanProgress.currentTarget
                                    report != null -> report.verdictTitle
                                    else -> s.startScanPrompt
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = when {
                                    isScanning -> s.filesScannedProgress(
                                        uiState.scanProgress.filesScanned,
                                        FormattingUtils.formatBytes(uiState.scanProgress.bytesScanned, lang)
                                    )
                                    report != null -> report.verdictSummary
                                    else -> s.startScanSubtitle
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            Button(
                                onClick = if (isScanning) onCancelScan else onStartFullScan,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isScanning) CrimsonAlert else MaterialTheme.colorScheme.primary
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("primary_full_scan_button")
                            ) {
                                Icon(
                                    imageVector = if (isScanning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isScanning) s.stopScan else s.fullScan,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PillarQuickCard(
                            title = s.pillarAntivirus,
                            value = if (uiState.threats.isEmpty()) s.cleanStatus else s.threatsCountLabel(uiState.threats.size),
                            subtitle = if (report != null) s.filesCountLabel(report.filesScannedCount) else s.scanLabel,
                            icon = Icons.Filled.Security,
                            accentColor = if (uiState.threats.isEmpty()) EmeraldPrimary else CrimsonAlert,
                            onClick = onNavigateToScanner,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("card_antivirus_pillar")
                        )
                        PillarQuickCard(
                            title = s.pillarCleaner,
                            value = FormattingUtils.formatBytes(uiState.storageOverview.cleanableBytes, lang),
                            subtitle = s.residualFilesCount(uiState.junkItems.size),
                            icon = Icons.Filled.CleaningServices,
                            accentColor = CyanSecondary,
                            onClick = onNavigateToCleaner,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("card_cleaner_pillar")
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PillarQuickCard(
                            title = s.pillarAppsAudit,
                            value = if (uiState.appSecurityItems.isEmpty()) s.ready else s.appsCountLabel(uiState.appSecurityItems.size),
                            subtitle = s.cautionCountLabel(report?.appRisks?.size ?: 0),
                            icon = Icons.Filled.AdminPanelSettings,
                            accentColor = if ((report?.appRisks?.size ?: 0) > 0) AmberWarning else EmeraldPrimary,
                            onClick = onNavigateToReport,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("card_apps_pillar")
                        )
                        PillarQuickCard(
                            title = s.pillarSystemReport,
                            value = if (failedSystemCount == 0) s.protectedStatus else s.warningsCountLabel(failedSystemCount),
                            subtitle = s.securityReportLabel,
                            icon = Icons.Filled.Assessment,
                            accentColor = if (failedSystemCount == 0) EmeraldPrimary else AmberWarning,
                            onClick = onNavigateToReport,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("card_report_pillar")
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = s.storageStatusTitle,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = s.freeSpaceLabel(FormattingUtils.formatBytes(uiState.storageOverview.freeBytes, lang)),
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { uiState.storageOverview.usedFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(6.dp)),
                            color = if (uiState.storageOverview.usedFraction > 0.85f) AmberWarning else CyanSecondary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                            strokeCap = StrokeCap.Round
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = s.usedSpaceLabel(FormattingUtils.formatBytes(uiState.storageOverview.usedBytes, lang)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = s.totalSpaceLabel(FormattingUtils.formatBytes(uiState.storageOverview.totalBytes, lang)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = s.folderFileAccessTitle,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = s.folderFileAccessSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onPickFolder,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_pick_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(s.folderBtn, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onPickSingleFile,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_pick_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(s.fileBtn, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillarQuickCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = SecurityMonoFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
