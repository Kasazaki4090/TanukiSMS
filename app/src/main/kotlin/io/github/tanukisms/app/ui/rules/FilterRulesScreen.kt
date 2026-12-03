@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.tanukisms.app.ui.rules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tanukisms.rules.model.FilterAction
import io.github.tanukisms.rules.model.FilterRule
import io.github.tanukisms.rules.model.MatchMode
import io.github.tanukisms.rules.model.PatternSpec

@Composable
fun FilterRulesScreen(
    filters: List<FilterRule>,
    onBack: () -> Unit,
    onSaveRule: (FilterRule) -> Unit,
    onDeleteRule: (String) -> Unit,
) {
    var editingRule by remember { mutableStateOf<FilterRule?>(null) }
    var filterTab by remember { mutableStateOf<FilterAction?>(null) }

    val displayed = remember(filters, filterTab) {
        val sorted = filters.sortedBy { it.priority }
        if (filterTab == null) sorted else sorted.filter { it.action == filterTab }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("黑白名单规则 (${filters.size})") },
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
                    editingRule = FilterRule(
                        id = "rule-${System.currentTimeMillis()}",
                        enabled = true,
                        priority = 100,
                        action = filterTab ?: FilterAction.BLOCK,
                        note = "",
                    )
                },
            ) {
                Icon(Icons.Default.Add, contentDescription = "新增规则")
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = filterTab == null,
                    onClick = { filterTab = null },
                    label = { Text("全部 (${filters.size})") },
                )
                FilterChip(
                    selected = filterTab == FilterAction.ALLOW,
                    onClick = { filterTab = FilterAction.ALLOW },
                    label = { Text("白名单 (${filters.count { it.action == FilterAction.ALLOW }})") },
                )
                FilterChip(
                    selected = filterTab == FilterAction.BLOCK,
                    onClick = { filterTab = FilterAction.BLOCK },
                    label = { Text("黑名单 (${filters.count { it.action == FilterAction.BLOCK }})") },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(displayed, key = { it.id }) { rule ->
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
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        shape = MaterialTheme.shapes.extraSmall,
                                        color = if (rule.action == FilterAction.ALLOW) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.errorContainer
                                        },
                                        contentColor = if (rule.action == FilterAction.ALLOW) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        },
                                    ) {
                                        Text(
                                            text = if (rule.action == FilterAction.ALLOW) "白名单" else "黑名单",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = rule.note.ifBlank { rule.id },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                rule.sender?.let {
                                    Text(
                                        text = "发件人 [${it.mode.name}]: ${it.pattern}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                rule.body?.let {
                                    Text(
                                        text = "正文 [${it.mode.name}]: ${it.pattern}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { onSaveRule(rule.copy(enabled = it)) },
                            )
                        }
                    }
                }
            }
        }
    }

    editingRule?.let { initial ->
        FilterRuleEditorDialog(
            initial = initial,
            isExisting = filters.any { it.id == initial.id },
            onDismiss = { editingRule = null },
            onSave = {
                onSaveRule(it)
                editingRule = null
            },
            onDelete = {
                onDeleteRule(initial.id)
                editingRule = null
            },
        )
    }
}

@Composable
private fun FilterRuleEditorDialog(
    initial: FilterRule,
    isExisting: Boolean,
    onDismiss: () -> Unit,
    onSave: (FilterRule) -> Unit,
    onDelete: () -> Unit,
) {
    var action by remember { mutableStateOf(initial.action) }
    var note by remember { mutableStateOf(initial.note) }
    var priorityText by remember { mutableStateOf(initial.priority.toString()) }
    var senderMode by remember { mutableStateOf(initial.sender?.mode ?: MatchMode.CONTAINS) }
    var senderPattern by remember { mutableStateOf(initial.sender?.pattern.orEmpty()) }
    var bodyMode by remember { mutableStateOf(initial.body?.mode ?: MatchMode.CONTAINS) }
    var bodyPattern by remember { mutableStateOf(initial.body?.pattern.orEmpty()) }
    var caseSensitive by remember {
        mutableStateOf(initial.sender?.caseSensitive == true || initial.body?.caseSensitive == true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isExisting) "编辑规则" else "新增规则") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = action == FilterAction.BLOCK,
                        onClick = { action = FilterAction.BLOCK },
                        label = { Text("黑名单拦截") },
                    )
                    FilterChip(
                        selected = action == FilterAction.ALLOW,
                        onClick = { action = FilterAction.ALLOW },
                        label = { Text("白名单放行") },
                    )
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("规则备注") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = priorityText,
                    onValueChange = { priorityText = it.filter(Char::isDigit) },
                    label = { Text("优先级（数字越小越先匹配）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("发件人匹配（留空不限）", style = MaterialTheme.typography.labelMedium)
                MatchModeRow(selected = senderMode, onSelect = { senderMode = it })
                OutlinedTextField(
                    value = senderPattern,
                    onValueChange = { senderPattern = it },
                    label = { Text("发件人模式") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("正文匹配（留空不限）", style = MaterialTheme.typography.labelMedium)
                MatchModeRow(selected = bodyMode, onSelect = { bodyMode = it })
                OutlinedTextField(
                    value = bodyPattern,
                    onValueChange = { bodyPattern = it },
                    label = { Text("正文模式") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("区分大小写", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = caseSensitive, onCheckedChange = { caseSensitive = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = senderPattern.isNotBlank() || bodyPattern.isNotBlank(),
                onClick = {
                    val senderSpec = senderPattern.takeIf { it.isNotBlank() }?.let {
                        PatternSpec(mode = senderMode, pattern = it, caseSensitive = caseSensitive)
                    }
                    val bodySpec = bodyPattern.takeIf { it.isNotBlank() }?.let {
                        PatternSpec(mode = bodyMode, pattern = it, caseSensitive = caseSensitive)
                    }
                    onSave(
                        initial.copy(
                            action = action,
                            note = note.trim(),
                            priority = priorityText.toIntOrNull() ?: 100,
                            sender = senderSpec,
                            body = bodySpec,
                        ),
                    )
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            Row {
                if (isExisting) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "删除",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        },
    )
}

@Composable
private fun MatchModeRow(selected: MatchMode, onSelect: (MatchMode) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MatchMode.entries.forEach { mode ->
            FilterChip(
                selected = selected == mode,
                onClick = { onSelect(mode) },
                label = { Text(mode.name.lowercase()) },
            )
        }
    }
}
