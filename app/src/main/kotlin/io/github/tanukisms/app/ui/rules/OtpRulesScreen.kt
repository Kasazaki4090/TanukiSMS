@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.tanukisms.app.ui.rules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tanukisms.rules.model.OtpConfig
import io.github.tanukisms.rules.model.OtpRule

@Composable
fun OtpRulesScreen(
    otpConfig: OtpConfig,
    onBack: () -> Unit,
    onUpdateKeywordsRegex: (String) -> Unit,
    onSaveOtpRule: (OtpRule) -> Unit,
    onDeleteOtpRule: (String) -> Unit,
) {
    var editingRule by remember { mutableStateOf<OtpRule?>(null) }
    var keywordsText by remember(otpConfig.keywordsRegex) { mutableStateOf(otpConfig.keywordsRegex) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("验证码提取规则") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingRule = OtpRule(
                        id = "otp-${System.currentTimeMillis()}",
                        enabled = true,
                        company = "",
                        codeKeyword = "",
                        codeRegex = "(?<!\\d)\\d{6}(?!\\d)",
                    )
                },
            ) {
                Icon(Icons.Default.Add, contentDescription = "新增验证码规则")
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "全局验证码关键词正则",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedTextField(
                            value = keywordsText,
                            onValueChange = { keywordsText = it },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = {
                                keywordsText = OtpConfig.DEFAULT_KEYWORDS_REGEX
                                onUpdateKeywordsRegex(OtpConfig.DEFAULT_KEYWORDS_REGEX)
                            }) {
                                Text("恢复默认")
                            }
                            Button(onClick = { onUpdateKeywordsRegex(keywordsText) }) {
                                Text("保存关键词")
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "自定义提取规则 (${otpConfig.customRules.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }

            if (otpConfig.customRules.isEmpty()) {
                item {
                    Text(
                        text = "暂无自定义提取规则，可在右下角新增，或通过「导入 JSON」迁移 XposedSmsCode 规则。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            } else {
                items(otpConfig.customRules, key = { it.id }) { rule ->
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingRule = rule },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rule.company.ifBlank { "未命名来源 (${rule.id})" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (rule.codeKeyword.isNotBlank()) {
                                    Text(
                                        text = "关键词: ${rule.codeKeyword}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = rule.codeRegex,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { onSaveOtpRule(rule.copy(enabled = it)) },
                            )
                        }
                    }
                }
            }
        }
    }

    editingRule?.let { initial ->
        val isExisting = otpConfig.customRules.any { it.id == initial.id }
        var company by remember { mutableStateOf(initial.company) }
        var codeKeyword by remember { mutableStateOf(initial.codeKeyword) }
        var codeRegex by remember { mutableStateOf(initial.codeRegex) }

        AlertDialog(
            onDismissRequest = { editingRule = null },
            title = { Text(if (isExisting) "编辑验证码规则" else "新增验证码规则") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = company,
                        onValueChange = { company = it },
                        label = { Text("来源公司 / 平台（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = codeKeyword,
                        onValueChange = { codeKeyword = it },
                        label = { Text("触发关键词（可选，如：银行）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = codeRegex,
                        onValueChange = { codeRegex = it },
                        label = { Text("验证码正则（必填）") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = codeRegex.isNotBlank(),
                    onClick = {
                        onSaveOtpRule(
                            initial.copy(
                                company = company.trim(),
                                codeKeyword = codeKeyword.trim(),
                                codeRegex = codeRegex.trim(),
                            ),
                        )
                        editingRule = null
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                Row {
                    if (isExisting) {
                        IconButton(onClick = {
                            onDeleteOtpRule(initial.id)
                            editingRule = null
                        }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    TextButton(onClick = { editingRule = null }) {
                        Text("取消")
                    }
                }
            },
        )
    }
}
