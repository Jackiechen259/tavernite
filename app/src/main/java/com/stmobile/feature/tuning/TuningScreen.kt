package com.stmobile.feature.tuning

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stmobile.core.repository.TuningState
import com.stmobile.feature.common.EngineBanner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TuningScreen(
    onOpenExtensions: () -> Unit,
    onOpenServer: () -> Unit,
    viewModel: TuningViewModel = hiltViewModel()
) {
    val tuning by viewModel.tuning.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var presetExpanded by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.notices.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("调校") },
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新状态")
                    }
                    IconButton(onClick = onOpenExtensions) {
                        Icon(Icons.Default.Extension, contentDescription = "第三方扩展")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            EngineBanner(status = status, onOpenServer = onOpenServer)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SectionCard(title = "对话预设") {
                    Box {
                        OutlinedButton(
                            onClick = { presetExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = tuning.activePreset ?: "选择预设",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (presetExpanded) {
                                    Icons.Default.ExpandLess
                                } else {
                                    Icons.Default.ExpandMore
                                },
                                contentDescription = null
                            )
                        }
                        DropdownMenu(
                            expanded = presetExpanded,
                            onDismissRequest = { presetExpanded = false },
                            modifier = Modifier.heightIn(max = 320.dp)
                        ) {
                            if (tuning.presets.isEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("引擎尚未同步预设") },
                                    onClick = { presetExpanded = false }
                                )
                            }
                            tuning.presets.forEach { preset ->
                                DropdownMenuItem(
                                    text = { Text(preset) },
                                    onClick = {
                                        presetExpanded = false
                                        viewModel.setPreset(preset)
                                    }
                                )
                            }
                        }
                    }
                }

                SectionCard(title = "世界书") {
                    if (tuning.worldInfos.isEmpty()) {
                        Text(
                            text = "引擎尚未同步世界书状态",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        tuning.worldInfos.forEachIndexed { index, world ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = world.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = world.enabled,
                                    onCheckedChange = {
                                        viewModel.toggleWorldInfo(world.name, it)
                                    }
                                )
                            }
                            if (index != tuning.worldInfos.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                )
                            }
                        }
                    }
                }

                SectionCard(title = "生成") {
                    SwitchRow(
                        title = "流式输出",
                        subtitle = "关闭后等待完整回复再显示",
                        checked = tuning.streamingEnabled,
                        onCheckedChange = viewModel::setStreamingEnabled
                    )
                }

                SectionCard(title = "高级") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { advancedExpanded = !advancedExpanded },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "上下文与作者注释",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (advancedExpanded) {
                                Icons.Default.ExpandLess
                            } else {
                                Icons.Default.ExpandMore
                            },
                            contentDescription = null
                        )
                    }
                    AnimatedVisibility(visible = advancedExpanded) {
                        AdvancedSection(
                            tuning = tuning,
                            onContextLength = viewModel::setContextLength,
                            onAuthorNote = viewModel::setAuthorNote
                        )
                    }
                }

                Text(
                    text = "采样参数等低频配置请通过「第三方扩展」或 Engine Lab 调整。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun AdvancedSection(
    tuning: TuningState,
    onContextLength: (Int) -> Unit,
    onAuthorNote: (String, Int) -> Unit
) {
    var contextValue by remember(tuning.contextLength) {
        mutableStateOf(tuning.contextLength.toFloat().coerceIn(1024f, 32768f))
    }
    var noteText by remember(tuning.authorNote) { mutableStateOf(tuning.authorNote) }
    var noteDepth by remember(tuning.authorNoteDepth) {
        mutableStateOf(tuning.authorNoteDepth.toFloat())
    }

    Column(
        Modifier.padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "上下文长度 ${contextValue.toInt()} tokens",
            style = MaterialTheme.typography.labelMedium
        )
        Slider(
            value = contextValue,
            onValueChange = { contextValue = it },
            onValueChangeFinished = { onContextLength(contextValue.toInt()) },
            valueRange = 1024f..32768f,
            steps = 30
        )
        OutlinedTextField(
            value = noteText,
            onValueChange = { noteText = it },
            label = { Text("作者注释") },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "深度 ${noteDepth.toInt()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = noteDepth,
                onValueChange = { noteDepth = it },
                valueRange = 0f..12f,
                steps = 11,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            TextButton(onClick = { onAuthorNote(noteText, noteDepth.toInt()) }) {
                Text("保存")
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
