package com.stmobile.feature.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.stmobile.core.model.EnginePhase
import com.stmobile.core.model.EngineStatus
import com.stmobile.ui.theme.Ember
import com.stmobile.ui.theme.Gold
import com.stmobile.ui.theme.Moss
import com.stmobile.ui.theme.ParchmentDim

@Composable
fun EngineBanner(
    status: EngineStatus,
    onOpenServer: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (status.phase == EnginePhase.READY) return
    val color = when (status.phase) {
        EnginePhase.ERROR -> Ember
        EnginePhase.IDLE -> ParchmentDim
        else -> Gold
    }
    val message = when (status.phase) {
        EnginePhase.IDLE -> "内核未连接"
        EnginePhase.ERROR -> status.detail ?: "内核连接错误"
        EnginePhase.STARTING_PROXY -> "正在启动本地代理…"
        EnginePhase.LOADING_ENGINE -> "正在加载 SillyTavern 内核…"
        EnginePhase.READY -> ""
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenServer),
        color = color.copy(alpha = 0.12f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
            ) {
                Surface(color = color, modifier = Modifier.fillMaxWidth()) {}
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.labelMedium,
                color = color
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (status.phase == EnginePhase.IDLE) "去连接" else "查看",
                style = MaterialTheme.typography.labelMedium,
                color = color
            )
        }
    }
}

@Composable
fun EngineDot(status: EngineStatus) {
    val color = when (status.phase) {
        EnginePhase.READY -> Moss
        EnginePhase.ERROR -> Ember
        EnginePhase.IDLE -> ParchmentDim
        else -> Gold
    }
    Surface(color = color, shape = CircleShape, modifier = Modifier.size(8.dp)) {}
}

