@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.tanukisms.app.ui.settings

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.tanukisms.app.ui.MainViewModel
import io.github.tanukisms.rules.model.AutoInputMode
import io.github.tanukisms.rules.model.RulesSnapshot

@Composable
fun SettingsScreen(
    rules: RulesSnapshot,
    mockMode: Boolean,
    viewModel: MainViewModel,
    onOpenFilterRules: () -> Unit,
    onOpenOtpRules: () -> Unit,
    onOpenSandbox: () -> Unit,
    onOpenJsonImportExport: () -> Unit,
    bottomPadding: PaddingValues,
) {
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val scrollState = rememberScrollState()
    var showAutoInputModeDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            LargeTopAppBar(
                title = { Text("设置") },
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
            // Section 1: 通用与核心开关
            SettingsGroupCard(title = "核心开关") {
                SwitchPreferenceRow(
                    title = "启用 TanukiSMS 总开关",
                    subtitle = "关闭后所有短信将直接放行（Fail-Open）",
                    checked = rules.settings.enabled,
                    onCheckedChange = viewModel::setGlobalEnabled,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreferenceRow(
                    title = "通讯录联系人白名单",
                    subtitle = "来自系统通讯录联系人的短信免于黑名单拦截",
                    checked = rules.settings.whitelistContacts,
                    onCheckedChange = viewModel::setWhitelistContacts,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreferenceRow(
                    title = "启用验证码识别与提取",
                    subtitle = "自动识别短信中的验证码并执行上屏/复制/通知动作",
                    checked = rules.settings.otpEnabled,
                    onCheckedChange = viewModel::setOtpEnabled,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreferenceRow(
                    title = "验证码防误杀保护",
                    subtitle = "识别为验证码短信时优先放行，不被黑名单误拦截",
                    checked = rules.settings.protectOtpFromBlacklist,
                    onCheckedChange = viewModel::setProtectOtpFromBlacklist,
                )
            }

            // Section 2: 验证码动作策略 (XposedSmsCode 风格)
            val otpActions = rules.settings.otpActions
            SettingsGroupCard(title = "验证码动作策略") {
                SwitchPreferenceRow(
                    title = "自动上屏（Auto Input）",
                    subtitle = "提取验证码后自动填入当前焦点输入框",
                    checked = otpActions.autoInput,
                    onCheckedChange = { viewModel.updateOtpActions(autoInput = it) },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ActionPreferenceRow(
                    title = "自动上屏方式",
                    subtitle = autoInputModeLabel(otpActions.autoInputMode),
                    onClick = { showAutoInputModeDialog = true },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ActionPreferenceRow(
                    title = "系统无障碍服务设置",
                    subtitle = "当 Root 输入不可用时作为备选上屏通道",
                    icon = Icons.Default.AccessibilityNew,
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreferenceRow(
                    title = "自动复制到剪贴板",
                    subtitle = "提取验证码后立即写入系统剪贴板",
                    checked = otpActions.copyToClipboard,
                    onCheckedChange = { viewModel.updateOtpActions(copyToClipboard = it) },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreferenceRow(
                    title = "显示验证码通知",
                    subtitle = "在通知栏展示验证码并提供一键复制/删除操作",
                    checked = otpActions.showNotification,
                    onCheckedChange = { viewModel.updateOtpActions(showNotification = it) },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreferenceRow(
                    title = "验证码短信自动标记已读",
                    subtitle = "提取成功后尝试将原短信标记为已读（Zygisk 侧执行）",
                    checked = otpActions.markAsRead,
                    onCheckedChange = { viewModel.updateOtpActions(markAsRead = it) },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreferenceRow(
                    title = "提取后删除原验证码短信",
                    subtitle = "谨慎开启：仅保留本地验证码记录",
                    checked = otpActions.deleteSms,
                    onCheckedChange = { viewModel.updateOtpActions(deleteSms = it) },
                )
            }

            // Section 3: 规则管理与 JSON 导入导出
            SettingsGroupCard(title = "规则、沙盒与备份") {
                ActionPreferenceRow(
                    title = "黑白名单拦截规则",
                    subtitle = "管理发件人与正文拦截/放行规则（共 ${rules.filters.size} 条）",
                    icon = Icons.Default.FilterList,
                    onClick = onOpenFilterRules,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ActionPreferenceRow(
                    title = "验证码提取规则与关键词",
                    subtitle = "自定义品牌提取正则与关键词（共 ${rules.otpConfig.customRules.size} 条）",
                    icon = Icons.Default.Tune,
                    onClick = onOpenOtpRules,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ActionPreferenceRow(
                    title = "规则测试沙盒",
                    subtitle = "输入任意发件人与正文实时预览判定与提取结果",
                    icon = Icons.Default.Science,
                    onClick = onOpenSandbox,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ActionPreferenceRow(
                    title = "导入 / 导出 JSON",
                    subtitle = "支持 TanukiSMS v1、NekoSMS v3 与 XposedSmsCode 规则迁移",
                    icon = Icons.Default.FileUpload,
                    onClick = onOpenJsonImportExport,
                )
            }

            // Section 4: 调试与 IPC 模式
            SettingsGroupCard(title = "IPC 与调试") {
                SwitchPreferenceRow(
                    title = "Mock IPC 沙盒模式",
                    subtitle = "未刷入 Zygisk 模块时使用内存模拟事件，方便本地测试",
                    checked = mockMode,
                    onCheckedChange = viewModel::setMockMode,
                )
            }
        }
    }

    if (showAutoInputModeDialog) {
        AlertDialog(
            onDismissRequest = { showAutoInputModeDialog = false },
            title = { Text("选择自动上屏方式") },
            text = {
                Column {
                    AutoInputMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.updateOtpActions(autoInputMode = mode)
                                    showAutoInputModeDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = rules.settings.otpActions.autoInputMode == mode,
                                onClick = {
                                    viewModel.updateOtpActions(autoInputMode = mode)
                                    showAutoInputModeDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(autoInputModeLabel(mode), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutoInputModeDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}

private fun autoInputModeLabel(mode: AutoInputMode): String = when (mode) {
    AutoInputMode.ROOT_THEN_ACCESSIBILITY -> "Root 优先，无障碍备选（推荐）"
    AutoInputMode.ROOT_ONLY -> "仅 Root (Companion execv input)"
    AutoInputMode.ACCESSIBILITY_ONLY -> "仅无障碍服务"
    AutoInputMode.DISABLED -> "禁用自动上屏"
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
        )
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SwitchPreferenceRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ActionPreferenceRow(
    title: String,
    subtitle: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
