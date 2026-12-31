package com.mozhi.reader.feature.reader

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderTypographyCandidate
import com.mozhi.reader.core.datastore.ReaderTypographyPreset
import com.mozhi.reader.core.datastore.ReaderTypographyTransfer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 排版细调卡片底部的「导入 / 导出」栏。
 *
 * 自带 SAF 文件选择、Legado/MoRead 解析、多配置挑选与预览确认弹窗，
 * 不挤占半屏排版一级页的固定一屏空间。
 */
@Composable
internal fun ReaderTypographyTransferBar(
    settings: ReaderSettings,
    palette: ReaderPalette,
    onApplyPreset: (ReaderTypographyPreset) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var candidateList by remember { mutableStateOf<List<ReaderTypographyCandidate>?>(null) }
    var confirmCandidate by remember { mutableStateOf<ReaderTypographyCandidate?>(null) }
    var exportJson by remember { mutableStateOf<String?>(null) }

    val readFailedFallback = stringResource(R.string.typography_transfer_read_failed)
    val importFailedFallback = stringResource(R.string.typography_transfer_import_failed)
    val writeFailedFallback = stringResource(R.string.typography_transfer_write_failed)
    val exportFailedTemplate = stringResource(R.string.typography_transfer_export_failed)
    val exportedMessage = stringResource(R.string.typography_transfer_exported)
    val exportNameTemplate = stringResource(R.string.typography_transfer_export_name)

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val fileName = context.queryDisplayName(uri)
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException(readFailedFallback)
                ReaderTypographyTransfer.decode(bytes, fileName)
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { list ->
                        if (list.size == 1) confirmCandidate = list.first() else candidateList = list
                    },
                    onFailure = { e ->
                        onShowMessage(e.message ?: importFailedFallback)
                    }
                )
            }
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        val payload = exportJson
        if (uri == null || payload.isNullOrEmpty()) {
            return@rememberLauncherForActivityResult
        }
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                    stream.flush()
                } ?: error(writeFailedFallback)
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { onShowMessage(exportedMessage) },
                    onFailure = { e ->
                        val detail = e.message ?: writeFailedFallback
                        onShowMessage(exportFailedTemplate.replace("%1\$s", detail))
                    }
                )
            }
        }
    }

    val dialogContainer = palette.glassStrong.compositeOver(palette.background)

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = palette.glassBorder)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TransferActionButton(
                    text = stringResource(R.string.typography_transfer_import),
                    palette = palette,
                    modifier = Modifier.weight(1f)
                ) {
                    openLauncher.launch(arrayOf("application/json", "application/zip", "application/octet-stream", "text/plain", "*/*"))
                }
                TransferActionButton(
                    text = stringResource(R.string.typography_transfer_export),
                    palette = palette,
                    modifier = Modifier.weight(1f)
                ) {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date())
                    exportJson = ReaderTypographyTransfer.encode(
                        settings,
                        name = exportNameTemplate.replace("%1\$s", stamp)
                    )
                    saveLauncher.launch("MoRead-Typography-$stamp.json")
                }
            }
            Text(
                text = stringResource(R.string.typography_transfer_hint),
                style = MaterialTheme.typography.labelSmall,
                color = palette.muted,
                maxLines = 1
            )
        }
    }

    candidateList?.let { list ->
        AlertDialog(
            onDismissRequest = { candidateList = null },
            containerColor = dialogContainer,
            titleContentColor = palette.onBackground,
            textContentColor = palette.onBackground,
            title = {
                Text(
                    stringResource(R.string.typography_transfer_pick_title, list.size),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    list.forEach { item ->
                        Surface(
                            onClick = {
                                candidateList = null
                                confirmCandidate = item
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = palette.glass,
                            border = BorderStroke(1.dp, palette.glassBorder)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    ReaderTypographyTransfer.describePreset(item.preset),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { candidateList = null }) {
                    Text(stringResource(R.string.typography_transfer_cancel), color = palette.accent)
                }
            }
        )
    }

    confirmCandidate?.let { candidate ->
        AlertDialog(
            onDismissRequest = { confirmCandidate = null },
            containerColor = dialogContainer,
            titleContentColor = palette.onBackground,
            textContentColor = palette.onBackground,
            title = {
                Text(
                    stringResource(R.string.typography_transfer_confirm_title, candidate.name),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.typography_transfer_source, candidate.sourceLabel),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.muted
                    )
                    Text(
                        ReaderTypographyTransfer.describePreset(candidate.preset),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.typography_transfer_confirm_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmCandidate = null
                        onApplyPreset(candidate.preset)
                    }
                ) {
                    Text(stringResource(R.string.typography_transfer_apply), color = palette.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCandidate = null }) {
                    Text(stringResource(R.string.typography_transfer_cancel), color = palette.muted)
                }
            }
        )
    }
}

@Composable
private fun TransferActionButton(
    text: String,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.Transparent,
        contentColor = palette.onBackground,
        border = BorderStroke(1.dp, palette.glassBorder)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = palette.accent)
        }
    }
}

private fun android.content.Context.queryDisplayName(uri: Uri): String? = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()
