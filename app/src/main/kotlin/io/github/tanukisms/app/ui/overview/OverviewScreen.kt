@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.tanukisms.app.ui.overview

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tanukisms.app.BuildConfig
import io.github.tanukisms.app.data.ipc.ModuleStatus
import io.github.tanukisms.app.ui.common.formatTimestamp
import io.github.tanukisms.rules.model.RulesSnapshot

@Composable
fun OverviewScreen(
    status: ModuleStatus,
    rules: RulesSnapshot,
    mockMode: Boolean,
    todayOtpCount: Int,
    todaySpamCount: Int,
    totalOtpCount: Int,
    totalSpamCount: Int,
    onRefresh: () -> Unit,
    onOpenOtpTab: () -> Unit,
    onOpenSpamTab: () -> Unit,
    onOpenSandbox: () -> Unit,
    onOpenJsonImport: () -> Unit,
    onSimulateOtp: () -> Unit,
    onSimulateSpam: () -> Unit,
    bottomPadding: PaddingValues,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val scrollState = rememberScrollState()
    var showDiagnostics by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            LargeTopAppBar(
                title = { Text("TanukiSMS 狸短信") },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新状态")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(
                    top = innerPadding.calculateTopPadding() + 12.dp,
                    bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. XposedSmsCode-style Status Card
            val isHealthy = status.active && rules.settings.enabled
            val containerColor = when {
                !rules.settings.enabled -> MaterialTheme.colorScheme.surfaceVariant
                isHealthy -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.errorContainer
            }
            val contentColor = when {
                !rules.settings.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                isHealthy -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onErrorContainer
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDiagnostics = !showDiagnostics },
                colors = CardDefaults.cardColors(
                    containerColor = containerColor,
                    contentColor = contentColor,
                ),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = when {
                                !rules.settings.enabled -> Icons.Default.Shield
                                isHealthy -> Icons.Default.CheckCircle
                                else -> Icons.Default.Warning
                            },
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    !rules.settings.enabled -> "总开关已暂停"
                                    mockMode -> "已激活 (Mock IPC 沙盒模式)"
                                    isHealthy -> "Zygisk 模块已激活"
                                    else -> "模块未激活"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = status.hookDetail,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Icon(
                            imageVector = if (showDiagnostics) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "展开诊断",
                        )
                    }

                    AnimatedVisibility(visible = showDiagnostics) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HorizontalDivider(color = contentColor.copy(alpha = 0.2f))
                            Spacer(modifier = Modifier.height(4.dp))
                            DiagnosticRow("模块版本", status.moduleVersion)
                            DiagnosticRow("设备型号", "${status.manufacturer} ${status.model} (API ${status.sdkInt})")
                            DiagnosticRow("Root 权限", if (status.rootAvailable) "已授予" else "未授予")
                            DiagnosticRow("最近心跳", formatTimestamp(status.lastHeartbeatMs))
                        }
                    }
                }
            }

            // 2. Today's Statistics (OTP & Spam Bin)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.MarkEmailRead,
                    title = "今日验证码",
                    todayCount = todayOtpCount,
                    totalCount = totalOtpCount,
                    onClick = onOpenOtpTab,
                )
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.DeleteSweep,
                    title = "今日拦截垃圾",
                    todayCount = todaySpamCount,
                    totalCount = totalSpamCount,
                    onClick = onOpenSpamTab,
                )
            }

            // 3. Quick Tools: Rule Sandbox & JSON Import Entry
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "快捷工具与规则管理",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onOpenSandbox,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("规则测试沙盒")
                        }
                        FilledTonalButton(
                            onClick = onOpenJsonImport,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("导入 JSON")
                        }
                    }
                    if (mockMode) {
                        HorizontalDivider()
                        Text(
                            text = "Mock IPC 模拟测试（无需 Root）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onSimulateOtp,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("模拟验证码")
                            }
                            Button(
                                onClick = onSimulateSpam,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("模拟垃圾短信")
                            }
                        }
                    }
                }
            }

            // 4. App & Rule Snapshot Info Card (XposedSmsCode style)
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "引擎与配置信息",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    InfoPairRow("应用版本", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    InfoPairRow("规则 Schema", "v${rules.schemaVersion} · 共 ${rules.filters.size} 条拦截/放行规则")
                    InfoPairRow("自定义验证码规则", "${rules.otpConfig.customRules.size} 条")
                    InfoPairRow("最近配置更新", formatTimestamp(rules.updatedAt))
                }
            }
        }
    }
}

@Composable
private fun StatCard(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    todayCount: Int,
    totalCount: Int,
    onClick: () -> Unit,
) {
    ElevatedCard(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = todayCount.toString(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "累计 $totalCount 条",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall)
        Text(text = value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun InfoPairRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}
