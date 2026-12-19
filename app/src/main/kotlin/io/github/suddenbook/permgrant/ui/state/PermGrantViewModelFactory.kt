package io.github.suddenbook.permgrant.ui.state

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.suddenbook.permgrant.PermGrantApplication

/**
 * Constructs PermGrantViewModel from the process-wide objects of the application, without annotation-processor
 * overhead.
 */
class PermGrantViewModelFactory(
    context: Context,
) : ViewModelProvider.Factory {
    private val container = (context.applicationContext as PermGrantApplication).container

    /** Instantiates PermGrantViewModel on top of the shared root session and settings store. */
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(PermGrantViewModel::class.java)) {
            "Unsupported ViewModel class: ${modelClass.name}"
        }
        return PermGrantViewModel(
            session = container.rootSession,
            settingsRepository = container.settingsRepository,
            resolveAppLabels = container.appLabelResolver::resolveLabels,
        ) as T
    }
}
