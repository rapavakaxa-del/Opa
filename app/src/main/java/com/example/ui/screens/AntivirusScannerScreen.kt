package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.QuarantineItemEntity
import com.example.engine.FormattingUtils
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocalAppStrings
import com.example.model.FileThreatItem
import com.example.model.ScanPhase
import com.example.ui.components.ThreatItemCard
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanSecondary
import com.example.ui.theme.EmeraldPrimary
import com.example.viewmodel.SecurityUiState

private sealed interface ScannerConfirmAction {
    data class Quarantine(val threat: FileThreatItem) : ScannerConfirmAction
    data class DeleteThreat(val threat: FileThreatItem) : ScannerConfirmAction
    data class DeleteQuarantined(val item: QuarantineItemEntity) : ScannerConfirmAction
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AntivirusScannerScreen(
    uiState: SecurityUiState,
    quarantinedItems: List<QuarantineItemEntity>,
    onStartScan: () -> Unit,
    onPickFolder: () -> Unit,
    onPickSingleFile: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onRunEicarTest: () -> Unit,
    onQuarantineThreat: (FileThreatItem) -> Unit,
    onDeleteThreat: (FileThreatItem) -> Unit,
    onDeleteQuarantined: (QuarantineItemEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val s = LocalAppStrings.current
    var pendingAction by remember { mutableStateOf<ScannerConfirmAction?>(null) }

    val isScanning = uiState.scanProgress.phase == ScanPhase.SCANNING_FILES ||
        uiState.scanProgress.phase == ScanPhase.SCANNING_APPS ||
        uiState.scanProgress.phase == ScanPhase.CHECKING_SYSTEM

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Radar,
                                contentDescription = null,
                                tint = CyanSecondary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = s.scannerTitle,
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = s.scannerSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (isScanning) {
                            Spacer(modifier = Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = { uiState.scanProgress.progress },
                                modifier = Modifier.fillMaxWidth(),
                                color = CyanSecondary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = s.currentTarget(uiState.scanProgress.currentTarget, uiState.scanProgress.filesScanned),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!uiState.singleFileScanMessage.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = uiState.singleFileScanMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = onStartScan,
                            enabled = !isScanning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("scanner_start_button")
                        ) {
                            Text(if (isScanning) s.scanningInProgress else s.runFileScan)
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onPickFolder,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scanner_pick_folder_button")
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
                                    .testTag("scanner_pick_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(s.oneFileBtn, maxLines = 1)
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onRunEicarTest,
                            enabled = !isScanning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("run_eicar_test_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BugReport,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(s.runEicarTest)
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scanner_limitations_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = CyanSecondary,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = s.scannerLimitationsTitle,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = s.scannerLimitationsBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (uiState.authorizedFolders.isNotEmpty()) {
                item {
                    Column {
                        Text(
                            text = s.addedFolders(uiState.authorizedFolders.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            uiState.authorizedFolders.forEach { folder ->
                                AssistChip(
                                    onClick = {},
                                    label = { Text(folder.displayName) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.FolderOpen,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { onRemoveFolder(folder.uriString) },
                                            modifier = Modifier.size(20.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = s.removeFromList,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = s.detectedThreats(uiState.threats.size),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (uiState.threats.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        ),
                        border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.4f)),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GppGood,
                                contentDescription = s.cleanStatus,
                                tint = EmeraldPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = s.noThreatsTitle,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = s.noThreatsSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                items(uiState.threats, key = { it.id }) { threat ->
                    ThreatItemCard(
                        threat = threat,
                        onQuarantine = { pendingAction = ScannerConfirmAction.Quarantine(threat) },
                        onDeletePermanently = { pendingAction = ScannerConfirmAction.DeleteThreat(threat) }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = s.quarantineVault(quarantinedItems.size),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            if (quarantinedItems.isEmpty()) {
                item {
                    Text(
                        text = s.noQuarantinedItems,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(quarantinedItems, key = { it.id }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.categoryName} • ${FormattingUtils.formatBytes(item.sizeBytes, lang)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "SHA-256: ${FormattingUtils.shortenHash(item.sha256)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { pendingAction = ScannerConfirmAction.DeleteQuarantined(item) },
                                modifier = Modifier.testTag("delete_quarantine_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteForever,
                                    contentDescription = s.deletePermanently,
                                    tint = CrimsonAlert
                                )
                            }
                        }
                    }
                }
            }
        }

        val currentAction = pendingAction
        if (currentAction != null) {
            val isDestructive = currentAction !is ScannerConfirmAction.Quarantine
            val dialogTitle = when (currentAction) {
                is ScannerConfirmAction.Quarantine -> s.confirmQuarantineTitle
                is ScannerConfirmAction.DeleteThreat -> s.confirmDeleteThreatTitle
                is ScannerConfirmAction.DeleteQuarantined -> s.confirmDeleteQuarantinedTitle
            }
            val dialogMessage = when (currentAction) {
                is ScannerConfirmAction.Quarantine ->
                    s.confirmQuarantineMessage(currentAction.threat.fileName, currentAction.threat.displayPath)
                is ScannerConfirmAction.DeleteThreat ->
                    s.confirmDeleteThreatMessage(currentAction.threat.fileName, currentAction.threat.displayPath)
                is ScannerConfirmAction.DeleteQuarantined ->
                    s.confirmDeleteQuarantinedMessage(currentAction.item.fileName)
            }
            val confirmLabel = when (currentAction) {
                is ScannerConfirmAction.Quarantine -> s.quarantineAction
                is ScannerConfirmAction.DeleteThreat -> s.deletePermanently
                is ScannerConfirmAction.DeleteQuarantined -> s.deletePermanently
            }

            AlertDialog(
                onDismissRequest = { pendingAction = null },
                title = { Text(dialogTitle) },
                text = { Text(dialogMessage) },
                confirmButton = {
                    Button(
                        onClick = {
                            when (currentAction) {
                                is ScannerConfirmAction.Quarantine -> onQuarantineThreat(currentAction.threat)
                                is ScannerConfirmAction.DeleteThreat -> onDeleteThreat(currentAction.threat)
                                is ScannerConfirmAction.DeleteQuarantined -> onDeleteQuarantined(currentAction.item)
                            }
                            pendingAction = null
                        },
                        colors = if (isDestructive) {
                            ButtonDefaults.buttonColors(containerColor = CrimsonAlert)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier.testTag("scanner_confirm_dialog_button")
                    ) {
                        Text(confirmLabel)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingAction = null },
                        modifier = Modifier.testTag("scanner_cancel_dialog_button")
                    ) {
                        Text(s.cancelAction)
                    }
                }
            )
        }
    }
}
