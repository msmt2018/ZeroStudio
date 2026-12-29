package com.zerostudio.ai.agent.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.zerostudio.ai.agent.api.AgentRuntime

/**
 * ViewModelProvider factory for a runtime borrowed from an explicit IDE feature session.
 *
 * The factory does not own or close the AgentRuntime. Its owner must close the corresponding
 * IdeAgentRuntimeSessionManager session when the Workbench interaction ends.
 */
class IdeAgentWorkbenchViewModelFactory(
    private val runtime: AgentRuntime,
    private val requestFactory: IdeAgentRunRequestFactory,
) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(IdeAgentWorkbenchViewModel::class.java)) {
            throw IllegalArgumentException(
                "Unsupported ViewModel type: ${modelClass.name}",
            )
        }

        @Suppress("UNCHECKED_CAST")
        return IdeAgentWorkbenchViewModel(
            runtime = runtime,
            requestFactory = requestFactory,
        ) as T
    }
}
