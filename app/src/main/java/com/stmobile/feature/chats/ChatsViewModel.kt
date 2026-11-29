package com.stmobile.feature.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stmobile.core.model.ChatSession
import com.stmobile.core.model.EngineStatus
import com.stmobile.core.repository.ChatRepository
import com.stmobile.core.repository.EngineSyncRepository
import com.stmobile.core.stengine.EngineCommand
import com.stmobile.core.stengine.EngineController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChatsViewModel @Inject constructor(
    private val chats: ChatRepository,
    private val controller: EngineController,
    sync: EngineSyncRepository
) : ViewModel() {

    private val query = MutableStateFlow("")
    val searchQuery: StateFlow<String> = query.asStateFlow()

    val sessions: StateFlow<List<ChatSession>> = combine(
        chats.observeChats(),
        query
    ) { list, queryText ->
        if (queryText.isBlank()) {
            list
        } else {
            list.filter { session ->
                session.title.contains(queryText, ignoreCase = true) ||
                    session.characterName.contains(queryText, ignoreCase = true) ||
                    session.lastMessage.contains(queryText, ignoreCase = true)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val status: StateFlow<EngineStatus> = controller.status
    val localOrigin: StateFlow<String?> = controller.localOrigin

    init {
        sync.ensureStarted()
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun togglePin(session: ChatSession) {
        viewModelScope.launch { chats.setPinned(session.id, !session.pinned) }
    }

    fun archive(session: ChatSession) {
        viewModelScope.launch { chats.setArchived(session.id, true) }
    }

    fun delete(session: ChatSession) {
        viewModelScope.launch { chats.deleteChat(session.id) }
    }

    fun refresh() {
        controller.send(EngineCommand.REQUEST_CHARACTERS)
    }
}
