package org.example.niannian.feature.family

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver

internal enum class ElderTab(val label: String) {
    TODAY("今日"), CHAT("聊聊"), MEMORY("记忆"), MINE("我的")
}

internal class ElderNavigationState(initial: ElderTab = ElderTab.TODAY) {
    var tab by mutableStateOf(initial)
        private set

    fun select(next: ElderTab) {
        tab = next
    }

    companion object {
        val Saver = Saver<ElderNavigationState, String>(
            save = { it.tab.name },
            restore = { ElderNavigationState(ElderTab.valueOf(it)) }
        )
    }
}
