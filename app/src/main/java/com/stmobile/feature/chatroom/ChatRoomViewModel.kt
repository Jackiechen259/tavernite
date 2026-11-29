package com.stmobile.feature.chatroom

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stmobile.core.model.ChatSession
import com.stmobile.core.model.EnginePhase
import com.stmobile.core.model.Message
import com.stmobile.core.model.QuickReply
import com.stmobile.core.model.ReadingMode
import com.stmobile.core.repository.ChatRepository
import com.stmobile.core.repository.EngineSyncRepository
import com.stmobile.core.repository.TuningState
import com.stmobile.core.settings.SettingsStore
import com.stmobile.core.stengine.EngineCommand
import com.stmobile.core.stengine.EngineController
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayOutputStream
import javax.inject.Inject

data class PendingAttachment(
    val mime: String,
    val base64: String,
    val label: String
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChatRoomViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val chats: ChatRepository,
    private val sync: EngineSyncRepository,
    private val controller: EngineController,
    private val settings: SettingsStore,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val routeChatId: String = savedStateHandle.get<String>("chatId").orEmpty()
    private val routeCharacterId: String = savedStateHandle.get<String>("characterId").orEmpty()

    private val resolvedChatId = MutableStateFlow(routeChatId)
    val chatId: StateFlow<String> = resolvedChatId.asStateFlow()

    val messages: StateFlow<List<Message>> = resolvedChatId
        .flatMapLatest { id ->
            if (id.isBlank()) flowOf(emptyList<Message>()) else chats.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val session: StateFlow<ChatSession?> = resolvedChatId
        .flatMapLatest { id ->
            if (id.isBlank()) flowOf<ChatSession?>(null) else chats.observeChat(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val readingMode: StateFlow<ReadingMode> = settings.readingMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReadingMode.BUBBLE)

    val generating: StateFlow<Boolean> = sync.generating
    val tuning: StateFlow<TuningState> = sync.tuning
    val localOrigin: StateFlow<String?> = controller.localOrigin
    val status: StateFlow<com.stmobile.core.model.EngineStatus> = controller.status
    val activeCharacterName: StateFlow<String?> = sync.activeCharacterName
    val notices = sync.notices

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    private val _attachment = MutableStateFlow<PendingAttachment?>(null)
    val attachment: StateFlow<PendingAttachment?> = _attachment.asStateFlow()

    init {
        viewModelScope.launch {
            sync.activeChatId.collect { active ->
                if (active.isNullOrBlank()) return@collect
                val activeCharacter = sync.activeCharacterId.value
                val routeIsProvisional = routeChatId.isBlank() || routeChatId == routeCharacterId
                when {
                    routeCharacterId.isNotBlank() && activeCharacter == routeCharacterId ->
                        resolvedChatId.value = active
                    active == routeChatId -> resolvedChatId.value = active
                    routeIsProvisional && activeCharacter == null ->
                        resolvedChatId.value = active
                }
            }
        }
        viewModelScope.launch {
            controller.status.first { it.phase == EnginePhase.READY }
            if (routeCharacterId.isNotBlank()) {
                controller.send(
                    EngineCommand.SELECT_CHARACTER,
                    buildJsonObject {
                        put("characterId", routeCharacterId)
                        if (routeChatId.isNotBlank() && routeChatId != routeCharacterId) {
                            put("chatFile", routeChatId)
                        }
                    }
                )
            }
        }
    }

    fun onDraftChange(value: String) {
        _draft.value = value
    }

    fun send() {
        if (controller.status.value.phase != EnginePhase.READY) return
        val text = _draft.value.trim()
        val attachment = _attachment.value
        if (text.isEmpty() && attachment == null) return
        val chatId = resolvedChatId.value
        viewModelScope.launch {
            if (chatId.isNotBlank() && text.isNotEmpty()) {
                chats.insertOptimisticUserMessage(chatId, text)
            }
            controller.send(
                EngineCommand.SEND_MESSAGE,
                buildJsonObject {
                    put("text", text)
                    if (attachment != null) {
                        putJsonArray("attachments") {
                            add(
                                buildJsonObject {
                                    put("mime", attachment.mime)
                                    put("base64", attachment.base64)
                                }
                            )
                        }
                    }
                }
            )
            _draft.value = ""
            _attachment.value = null
        }
    }

    fun stopGeneration() {
        controller.send(EngineCommand.STOP_GENERATION)
    }

    fun swipe(messageId: Int, direction: String) {
        controller.send(
            EngineCommand.SWIPE_MESSAGE,
            buildJsonObject {
                put("messageId", messageId)
                put("direction", direction)
            }
        )
    }

    fun regenerate() {
        controller.send(EngineCommand.REGENERATE)
    }

    fun continueGeneration() {
        controller.send(EngineCommand.CONTINUE_GENERATION)
    }

    fun refresh() {
        controller.send(EngineCommand.REQUEST_CHARACTERS)
        controller.send(EngineCommand.REQUEST_CURRENT_CHAT)
    }

    fun editMessage(messageId: Int, newRawText: String) {
        controller.send(
            EngineCommand.EDIT_MESSAGE,
            buildJsonObject {
                put("messageId", messageId)
                put("newRawText", newRawText)
            }
        )
    }

    fun deleteMessage(messageId: Int, deleteFollowing: Boolean) {
        val chatId = resolvedChatId.value
        viewModelScope.launch {
            if (chatId.isNotBlank()) {
                chats.removeMessage(chatId, messageId, deleteFollowing)
            }
        }
        controller.send(
            EngineCommand.DELETE_MESSAGE,
            buildJsonObject {
                put("messageId", messageId)
                put("deleteFollowing", deleteFollowing)
            }
        )
    }

    fun toggleReadingMode() {
        viewModelScope.launch {
            val next = if (readingMode.value == ReadingMode.BUBBLE) {
                ReadingMode.NOVEL
            } else {
                ReadingMode.BUBBLE
            }
            settings.setReadingMode(next)
        }
    }

    fun setPersona(name: String) {
        controller.send(
            EngineCommand.EXECUTE_SLASH_CMD,
            buildJsonObject { put("command", "/persona $name") }
        )
    }

    fun setPreset(name: String) = sync.setPreset(name)

    fun toggleWorldInfo(name: String, enabled: Boolean) = sync.toggleWorldInfo(name, enabled)

    fun setStreamingEnabled(enabled: Boolean) = sync.setStreamingEnabled(enabled)

    fun setContextLength(value: Int) = sync.setContextLength(value)

    fun saveAuthorNote(text: String, depth: Int) = sync.setAuthorNote(text, depth)

    fun executeQuickReply(reply: QuickReply) = sync.executeQuickReply(reply)

    fun executeSlash(command: String) {
        controller.send(
            EngineCommand.EXECUTE_SLASH_CMD,
            buildJsonObject { put("command", command) }
        )
    }

    fun attachImage(uri: Uri) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri) ?: "image/png"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    if (bytes == null || bytes.size > MAX_ATTACHMENT_BYTES) {
                        null
                    } else {
                        PendingAttachment(
                            mime = mime,
                            base64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                            label = uri.lastPathSegment ?: "image"
                        )
                    }
                }.getOrNull()
            }
            if (loaded != null) _attachment.value = loaded
        }
    }

    fun attachBitmap(bitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.Default) {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            val bytes = stream.toByteArray()
            if (bytes.size <= MAX_ATTACHMENT_BYTES) {
                _attachment.value = PendingAttachment(
                    mime = "image/png",
                    base64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                    label = "camera.png"
                )
            }
        }
    }

    fun clearAttachment() {
        _attachment.value = null
    }

    companion object {
        private const val MAX_ATTACHMENT_BYTES = 12 * 1024 * 1024
    }
}
