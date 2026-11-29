package com.stmobile.feature.tuning

import androidx.lifecycle.ViewModel
import com.stmobile.core.model.EngineStatus
import com.stmobile.core.repository.EngineSyncRepository
import com.stmobile.core.repository.TuningState
import com.stmobile.core.stengine.EngineCommand
import com.stmobile.core.stengine.EngineController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class TuningViewModel @Inject constructor(
    private val sync: EngineSyncRepository,
    private val controller: EngineController
) : ViewModel() {

    val tuning: StateFlow<TuningState> = sync.tuning
    val status: StateFlow<EngineStatus> = controller.status
    val notices = sync.notices

    fun setPreset(name: String) = sync.setPreset(name)

    fun toggleWorldInfo(name: String, enabled: Boolean) = sync.toggleWorldInfo(name, enabled)

    fun setStreamingEnabled(enabled: Boolean) = sync.setStreamingEnabled(enabled)

    fun setContextLength(value: Int) = sync.setContextLength(value)

    fun setAuthorNote(text: String, depth: Int) = sync.setAuthorNote(text, depth)

    fun refresh() {
        controller.send(EngineCommand.REQUEST_CHARACTERS)
        controller.send(EngineCommand.REQUEST_QUICK_REPLIES)
    }
}
