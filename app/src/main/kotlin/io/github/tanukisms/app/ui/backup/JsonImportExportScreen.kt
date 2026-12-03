@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.tanukisms.app.ui.backup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private enum class ImportSourceFormat(val label: String) {
    TANUKI_V1("TanukiSMS v1"),
    NEKO_V3("NekoSMS v3"),
    XPOSED_SMSCODE("XposedSmsCode"),
}

@Composable
fun JsonImportExportScreen(
    onBack: () -> Unit,
    onExportJson: () -> String,
    onImportTanukiJson: (String, (Result<Int>) -> Unit) -> Unit,
    onImportNekoJson: (String, Boolean, Boolean, (Result<Int>) -> Unit) -> Unit,
    onImportXscJson: (String, Boolean, (Result<Int>) -> Unit) -> Unit,
    onResetDefault: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var selectedFormat by remember { mutableStateOf(ImportSourceFormat.TANUKI_V1) }
    var rawJsonInput by remember { mutableStateOf("") }
    var autoFixWildcard by remember { mutableStateOf(true) }
    var replaceExisting by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(onExportJson())
                } ?: error("无法打开输出流")
            }.onSuccess {
                onShowMessage("已导出规则 JSON 文件")
            }.onFailure {
                onShowMessage("导出失败: ${it.message}")
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    it.readText()
                } ?: error("无法读取文件")
            }.onSuccess { content ->
                rawJsonInput = content
                onShowMessage("已加载文件内容，点击「解析并导入」即可生效")
            }.onFailure {
                onShowMessage("读取文件失败: ${it.message}")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("导入 / 导出 JSON") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Export card
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "导出当前配置",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "将所有开关、黑白名单规则与自定义验证码规则导出为标准 TanukiSMS v1 JSON。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("TanukiSMS Rules", onExportJson()))
                                onShowMessage("已复制完整规则 JSON 到剪贴板")
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("复制 JSON")
                        }
                        Button(
                            onClick = { exportLauncher.launch("tanukisms_rules.json") },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("导出文件")
                        }
                    }
                }
            }

            // 2. Import JSON entry card
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "导入 JSON 规则",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ImportSourceFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                label = { Text(fmt.label) },
                            )
                        }
                    }

                    if (selectedFormat == ImportSourceFormat.NEKO_V3) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("自动修正 *10016 类通配符", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = autoFixWildcard, onCheckedChange = { autoFixWildcard = it })
                        }
                    }
                    if (selectedFormat != ImportSourceFormat.TANUKI_V1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("覆盖现有同类规则（否则追加合并）", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                        }
                    }

                    OutlinedTextField(
                        value = rawJsonInput,
                        onValueChange = { rawJsonInput = it },
                        label = { Text("粘贴 ${selectedFormat.label} JSON 内容或从文件读取") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { importFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.FileUpload, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("选择文件")
                        }
                        Button(
                            enabled = rawJsonInput.isNotBlank(),
                            onClick = {
                                val callback: (Result<Int>) -> Unit = { result ->
                                    result.onFailure { err ->
                                        onShowMessage("导入失败: ${err.message}")
                                    }
                                }
                                when (selectedFormat) {
                                    ImportSourceFormat.TANUKI_V1 ->
                                        onImportTanukiJson(rawJsonInput, callback)
                                    ImportSourceFormat.NEKO_V3 ->
                                        onImportNekoJson(rawJsonInput, autoFixWildcard, replaceExisting, callback)
                                    ImportSourceFormat.XPOSED_SMSCODE ->
                                        onImportXscJson(rawJsonInput, replaceExisting, callback)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("解析并导入")
                        }
                    }
                }
            }

            // 3. Reset default preset
            OutlinedButton(
                onClick = { confirmReset = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Restore, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("恢复默认预设规则")
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认预设规则？") },
            text = { Text("将使用内置 default_rules_preset.json 覆盖当前规则配置。") },
            confirmButton = {
                TextButton(onClick = {
                    onResetDefault()
                    confirmReset = false
                }) {
                    Text("恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text("取消")
                }
            },
        )
    }
}
