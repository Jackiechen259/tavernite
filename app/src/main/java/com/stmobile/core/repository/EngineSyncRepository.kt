package com.stmobile.core.repository

import com.stmobile.core.model.QuickReply
import com.stmobile.core.model.WorldInfo
import com.stmobile.core.stengine.EngineCommand
import com.stmobile.core.stengine.EngineController
import com.stmobile.core.stengine.EngineEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class TuningState(
    val activePreset: String? = null,
    val presets: List<String> = emptyList(),
    val worldInfos: List<WorldInfo> = emptyList(),
    val personas: List<String> = emptyList(),
    val authorNote: String = "",
    val authorNoteDepth: Int = 4,
    val quickReplies: List<QuickReply> = emptyList(),
    val streamingEnabled: Boolean = true,
    val contextLength: Int = 8192
)

/**
 * Single collector for engine events: keeps Room and lightweight UI state in
 * sync, so ViewModels never have to mutate the cache themselves.
 */
@Singleton
class EngineSyncRepository @Inject constructor(
    private val controller: EngineController,
    private val characters: CharacterRepository,
    private val chats: ChatRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    private val _activeChatId = MutableStateFlow<String?>(null)
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    private val _activeCharacterId = MutableStateFlow<String?>(null)
    val activeCharacterId: StateFlow<String?> = _activeCharacterId.asStateFlow()

    private val _activeCharacterName = MutableStateFlow<String?>(null)
    val activeCharacterName: StateFlow<String?> = _activeCharacterName.asStateFlow()

    private val _generating = MutableStateFlow(false)
    val generating: StateFlow<Boolean> = _generating.asStateFlow()

    private val _tuning = MutableStateFlow(TuningState())
    val tuning: StateFlow<TuningState> = _tuning.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            controller.events.collect { event -> handle(event) }
        }
    }

    private suspend fun handle(event: EngineEvent) {
        when (event) {
            is EngineEvent.Ready -> {
                controller.send(EngineCommand.REQUEST_CHARACTERS)
                controller.send(EngineCommand.REQUEST_QUICK_REPLIES)
            }

            is EngineEvent.CharactersSync -> {
                characters.replaceAll(event.characters)
                chats.ensureSessionsForCharacters(event.characters)
            }

            is EngineEvent.ChatLoaded -> {
                _activeChatId.value = event.chatId
                _activeCharacterId.value = event.characterId
                _activeCharacterName.value =
                    characters.getById(event.characterId)?.name ?: _activeCharacterName.value
                chats.applyChatLoaded(event.chatId, event.characterId, event.messages)
            }

            is EngineEvent.StreamToken -> {
                val chatId = _activeChatId.value ?: return
                chats.applyStreamToken(
                    chatId = chatId,
                    messageId = event.messageId,
                    swipeId = event.swipeId,
                    rawText = event.rawText,
                    displayText = event.displayText
                )
                _generating.value = true
            }

            is EngineEvent.MessageUpdated -> {
                val chatId = _activeChatId.value ?: event.message.chatId
                chats.applyMessageUpdated(chatId, event.message)
            }

            is EngineEvent.GenerationState -> {
                _generating.value = event.isGenerating
                if (!event.isGenerating) chats.markGenerationEnded(_activeChatId.value)
            }

            is EngineEvent.PresetsSync -> {
                _tuning.update { current ->
                    current.copy(
                        activePreset = event.activePreset ?: current.activePreset,
                        presets = event.presets.ifEmpty { current.presets },
                        worldInfos = when {
                            event.worldInfo.isNotEmpty() -> event.worldInfo
                            event.activeWorldInfo.isNotEmpty() ->
                                event.activeWorldInfo.map { WorldInfo(it, true) }
                            else -> current.worldInfos
                        },
                        personas = event.personas.ifEmpty { current.personas },
                        authorNote = event.authorNote ?: current.authorNote,
                        authorNoteDepth = event.authorNoteDepth ?: current.authorNoteDepth,
                        streamingEnabled = event.streamingEnabled ?: current.streamingEnabled,
                        contextLength = event.contextLength ?: current.contextLength
                    )
                }
            }

            is EngineEvent.QuickRepliesSync -> {
                _tuning.update { it.copy(quickReplies = event.quickReplies) }
            }

            is EngineEvent.SlashResult -> {
                if (!event.ok) _notices.tryEmit(event.output ?: "Slash command failed")
            }

            is EngineEvent.EngineError -> _notices.tryEmit(event.message)

            is EngineEvent.Unknown -> Unit
        }
    }

    fun setPreset(name: String) {
        controller.send(
            EngineCommand.SET_PRESET,
            buildJsonObject { put("presetName", name) }
        )
        _tuning.update { it.copy(activePreset = name) }
    }

    fun toggleWorldInfo(name: String, enabled: Boolean) {
        controller.send(
            EngineCommand.TOGGLE_WORLD_INFO,
            buildJsonObject {
                put("name", name)
                put("enabled", enabled)
            }
        )
        _tuning.update { current ->
            current.copy(
                worldInfos = current.worldInfos.map {
                    if (it.name == name) it.copy(enabled = enabled) else it
                }
            )
        }
    }

    fun setStreamingEnabled(enabled: Boolean) {
        controller.send(
            EngineCommand.SET_STREAMING,
            buildJsonObject { put("enabled", enabled) }
        )
        _tuning.update { it.copy(streamingEnabled = enabled) }
    }

    fun setContextLength(value: Int) {
        val clamped = value.coerceIn(1024, 200_000)
        controller.send(
            EngineCommand.SET_CONTEXT_LENGTH,
            buildJsonObject { put("value", clamped) }
        )
        _tuning.update { it.copy(contextLength = clamped) }
    }

    fun setAuthorNote(text: String, depth: Int) {
        controller.send(
            EngineCommand.UPDATE_AUTHOR_NOTE,
            buildJsonObject {
                put("text", text)
                put("depth", depth)
            }
        )
        _tuning.update { it.copy(authorNote = text, authorNoteDepth = depth) }
    }

    fun executeQuickReply(reply: QuickReply) {
        val command = reply.command.trim()
        if (command.startsWith("/")) {
            controller.send(
                EngineCommand.EXECUTE_SLASH_CMD,
                buildJsonObject { put("command", command) }
            )
        } else if (command.isNotEmpty()) {
            controller.send(
                EngineCommand.SEND_MESSAGE,
                buildJsonObject { put("text", command) }
            )
        }
    }
}
