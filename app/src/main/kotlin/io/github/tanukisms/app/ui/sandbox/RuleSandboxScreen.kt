@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.tanukisms.app.ui.sandbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import io.github.tanukisms.rules.model.SmsDecision

@Composable
fun RuleSandboxScreen(
    onBack: () -> Unit,
    onEvaluate: (sender: String, body: String, isContact: Boolean) -> SmsDecision,
    onSimulateInsert: (sender: String, body: String, isContact: Boolean, onDone: (SmsDecision) -> Unit) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    var sender by remember { mutableStateOf("106900001234") }
    var body by remember { mutableStateOf("【Tanuki平台】您的验证码是 839201，5分钟内有效。") }
    var isContact by remember { mutableStateOf(false) }

    val decision = remember(sender, body, isContact) {
        onEvaluate(sender, body, isContact)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("规则测试沙盒") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(
                    onClick = {
                        sender = "106900001234"
                        body = "【某平台】您的验证码是 839201，5分钟内有效。"
                    },
                    label = { Text("验证码样本") },
                )
                AssistChip(
                    onClick = {
                        sender = "106988886666"
                        body = "【XX金融】您已获得预授信备用金20万额度，点击立即申请，退订回T。"
                    },
                    label = { Text("网贷广告") },
                )
                AssistChip(
                    onClick = {
                        sender = "95555"
                        body = "您尾号1234储蓄卡03月12日消费支出128.50元，余额2000.00元。"
                    },
                    label = { Text("银行动账") },
                )
            }

            OutlinedTextField(
                value = sender,
                onValueChange = { sender = it },
                label = { Text("发件人号码") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("短信正文") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("发件人在通讯录中（联系人白名单测试）", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = isContact, onCheckedChange = { isContact = it })
            }

            // Live decision preview card
            val (containerColor, contentColor, titleText) = when (decision) {
                is SmsDecision.OtpAllow -> Triple(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                    "放行 · 提取到验证码",
                )
                is SmsDecision.Block -> Triple(
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                    "拦截 · 命中黑名单规则",
                )
                is SmsDecision.OtpBlock -> Triple(
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                    "拦截 · 含验证码但命中黑名单",
                )
                is SmsDecision.Allow -> Triple(
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer,
                    "放行 · 白名单 / 未命中拦截",
                )
                is SmsDecision.Pass -> Triple(
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    "直接放行 (${decision.reason})",
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = containerColor,
                    contentColor = contentColor,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    when (decision) {
                        is SmsDecision.OtpAllow -> {
                            Text(
                                text = "验证码: ${decision.otp.code}",
                                style = MaterialTheme.typography.titleLarge,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                            if (decision.otp.company.isNotBlank()) {
                                Text("来源品牌: ${decision.otp.company}")
                            }
                            Text("判定原因: ${decision.reason}")
                            decision.matchedAllowRule?.let {
                                Text("命中放行规则: ${it.note.ifBlank { it.id }}")
                            }
                        }
                        is SmsDecision.Block -> {
                            Text("规则 ID: ${decision.matchedRule.id}")
                            Text("规则备注: ${decision.matchedRule.note.ifBlank { "无" }}")
                            Text("优先级: ${decision.matchedRule.priority}")
                        }
                        is SmsDecision.OtpBlock -> {
                            Text("提取到验证码: ${decision.otp.code}")
                            Text("拦截规则: ${decision.matchedBlockRule.note.ifBlank { decision.matchedBlockRule.id }}")
                        }
                        is SmsDecision.Allow -> {
                            Text("判定原因: ${decision.reason}")
                            decision.matchedRule?.let {
                                Text("命中白名单规则: ${it.note.ifBlank { it.id }}")
                            }
                        }
                        is SmsDecision.Pass -> {
                            Text("原因: ${decision.reason}")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("返回")
                }
                Button(
                    onClick = {
                        onSimulateInsert(sender, body, isContact) { result ->
                            val msg = when (result) {
                                is SmsDecision.OtpAllow -> "已写入验证码记录 (${result.otp.code})"
                                is SmsDecision.Block, is SmsDecision.OtpBlock -> "已写入垃圾短信回收箱"
                                else -> "该短信被直接放行，无需入库"
                            }
                            onShowMessage(msg)
                        }
                    },
                    modifier = Modifier.weight(1.5f),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("模拟入库测试")
                }
            }
        }
    }
}
