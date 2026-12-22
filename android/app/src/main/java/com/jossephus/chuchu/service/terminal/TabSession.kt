package com.jossephus.chuchu.service.terminal

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class TabSession(
    val id: String,
    var spec: TabSpec,
    val engine: TerminalSessionEngine,
) {
    val sessionState: StateFlow<SessionState> get() = engine.state
    val hostKeyPrompt: StateFlow<HostKeyPrompt?> get() = engine.hostKeyPrompt
    val programStatus: Flow<ProgramStatus?> =
        engine.state.map { it.programStatus }.distinctUntilChanged()
}

data class TabDescriptor(
    val id: String,
    val hostId: Long?,
    val label: String,
)
