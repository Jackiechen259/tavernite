package com.stmobile.service

import android.content.Context
import com.stmobile.core.stengine.EngineController
import com.stmobile.core.stengine.EngineEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Starts the dataSync foreground service while the engine is generating. */
@Singleton
class GenerationServiceBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    private val controller: EngineController
) {
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            controller.events.collect { event ->
                when (event) {
                    is EngineEvent.GenerationState -> {
                        if (event.isGenerating) {
                            GenerationForegroundService.start(context)
                        } else {
                            GenerationForegroundService.stop(context)
                        }
                    }
                    is EngineEvent.EngineError -> GenerationForegroundService.stop(context)
                    else -> Unit
                }
            }
        }
    }
}
