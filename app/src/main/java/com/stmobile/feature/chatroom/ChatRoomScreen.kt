package com.stmobile.feature.chatroom

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stmobile.core.model.EnginePhase
import com.stmobile.core.model.Message
import com.stmobile.core.model.ReadingMode
import com.stmobile.feature.widgetsandbox.WebViewPool
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun ChatRoomScreen(
    onBack: () -> Unit,
    viewModel: ChatRoomViewModel = hiltViewModel()
) {
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val generating by viewModel.generating.collectAsStateWithLifecycle()
    val readingMode by viewModel.readingMode.collectAsStateWithLifecycle()
    val tuning by viewModel.tuning.collectAsStateWithLifecycle()
    val localOrigin by viewModel.localOrigin.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val attachment by viewModel.attachment.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val activeCharacterName by viewModel.activeCharacterName.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val pool = remember { WebViewPool(context) }
    DisposableEffect(pool) {
        onDispose { pool.destroy() }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    var autoScroll by remember { mutableStateOf(true) }
    var autoScrolling by remember { mutableStateOf(false) }
    var plusExpanded by rememberSaveable { mutableStateOf(false) }
    var actionMessage by remember { mutableStateOf<Message?>(null) }
    var editingMessage by remember { mutableStateOf<Message?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(viewModel::attachImage) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap -> bitmap?.let(viewModel::attachBitmap) }

    LaunchedEffect(viewModel) {
        viewModel.notices.collect { snackbarHostState.showSnackbar(it) }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !autoScrolling) {
                autoScroll = false
            } else if (!scrolling && !autoScrolling && !listState.canScrollForward) {
                autoScroll = true
            }
        }
    }

    val lastTextLength = messages.lastOrNull()?.displayText?.length ?: 0
    LaunchedEffect(messages.size, lastTextLength, messages.lastOrNull()?.isStreaming) {
        if (autoScroll && messages.isNotEmpty()) {
            autoScrolling = true
            try {
                listState.animateScrollToItem(messages.lastIndex)
            } finally {
                autoScrolling = false
            }
        }
    }

    val titleName = session?.characterName?.takeIf { it.isNotBlank() }
        ?: activeCharacterName
        ?: session?.title
        ?: "Chat"
    val statusText = when {
        generating -> "正在生成…"
        status.phase == EnginePhase.READY -> "在线"
        status.phase == EnginePhase.ERROR -> status.detail ?: "连接错误"
        status.phase == EnginePhase.IDLE -> "未连接"
        else -> "连接中…"
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CharacterAvatar(
                            url = absoluteAvatar(localOrigin, session?.characterAvatarUrl),
                            name = titleName,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = titleName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (status.phase == EnginePhase.READY) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleReadingMode) {
                        Icon(
                            imageVector = if (readingMode == ReadingMode.NOVEL) {
                                Icons.Default.Forum
                            } else {
                                Icons.Default.MenuBook
                            },
                            contentDescription = "切换阅读模式"
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("继续生成") },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.continueGeneration()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("重新生成") },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.regenerate()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("刷新对话") },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.refresh()
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column {
                AnimatedVisibility(visible = plusExpanded) {
                    PlusPanel(
                        tuning = tuning,
                        onAuthorNoteSave = viewModel::saveAuthorNote,
                        onPersonaClick = viewModel::setPersona,
                        onQuickReply = viewModel::executeQuickReply,
                        onPickImage = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onTakePhoto = { cameraLauncher.launch(null) }
                    )
                }
                ChatInputBar(
                    draft = draft,
                    onDraftChange = viewModel::onDraftChange,
                    generating = generating,
                    attachment = attachment,
                    plusExpanded = plusExpanded,
                    onTogglePlus = {
                        plusExpanded = !plusExpanded
                        if (plusExpanded) {
                            keyboard?.hide()
                            focusManager.clearFocus()
                        }
                    },
                    onClearAttachment = viewModel::clearAttachment,
                    onSend = {
                        autoScroll = true
                        viewModel.send()
                    },
                    onStop = viewModel::stopGeneration
                )
            }
        },
        floatingActionButton = {
            if (!autoScroll && messages.isNotEmpty()) {
                SmallFloatingActionButton(
                    onClick = {
                        autoScroll = true
                        scope.launch {
                            listState.animateScrollToItem(messages.lastIndex)
                        }
                    }
                ) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "回到底部")
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (messages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (status.phase == EnginePhase.READY) "开始新的故事…" else "内核未连接",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = if (status.phase == EnginePhase.READY) {
                            "发送第一条消息，或等待引擎同步历史记录。"
                        } else {
                            "请先前往「连接」页配置并连接 SillyTavern 服务器。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 10.dp)
                ) {
                    itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
                        MessageBubble(
                            message = message,
                            characterName = message.characterName ?: titleName,
                            characterAvatarUrl = session?.characterAvatarUrl,
                            localOrigin = localOrigin,
                            readingMode = readingMode,
                            pool = pool,
                            collapseWidgets = index < messages.size - 5,
                            onSwipe = viewModel::swipe,
                            onLongPress = { actionMessage = it },
                            onSlashCommand = viewModel::executeSlash
                        )
                    }
                }
            }
        }
    }

    actionMessage?.let { message ->
        MessageActionSheet(
            message = message,
            onDismiss = { actionMessage = null },
            onEdit = {
                editingMessage = message
                actionMessage = null
            },
            onCopy = {
                clipboard.setText(AnnotatedString(message.rawText))
                actionMessage = null
            },
            onContinue = {
                viewModel.continueGeneration()
                actionMessage = null
            },
            onRegenerate = {
                viewModel.regenerate()
                actionMessage = null
            },
            onFork = {
                viewModel.executeSlash("/fork")
                actionMessage = null
            },
            onDelete = {
                viewModel.deleteMessage(message.id, deleteFollowing = false)
                actionMessage = null
            },
            onDeleteFollowing = {
                viewModel.deleteMessage(message.id, deleteFollowing = true)
                actionMessage = null
            }
        )
    }

    editingMessage?.let { message ->
        EditMessageDialog(
            message = message,
            onDismiss = { editingMessage = null },
            onSave = { text ->
                viewModel.editMessage(message.id, text)
                editingMessage = null
            }
        )
    }
}
