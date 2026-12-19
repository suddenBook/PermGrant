package io.github.suddenbook.permgrant.ui.state

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.suddenbook.permgrant.data.AppDisplayLabelResolver
import io.github.suddenbook.permgrant.data.DataStorePreferencesRepository
import io.github.suddenbook.permgrant.data.LibsuRootSessionRepository

/**
 * Constructs PermGrantViewModel with production repositories without annotation-processor overhead.
 */
class PermGrantViewModelFactory(
    context: Context,
) : ViewModelProvider.Factory {
    private val appContext: Context = context.applicationContext

    /**
     * Instantiates PermGrantViewModel backed by libsu RootService, DataStore, and local PackageManager.
     *
     * @param modelClass Requested ViewModel class token (shape: scalar Class<T>, units: JVM type).
     * @return Created ViewModel instance (shape: scalar T, units: ViewModel).
     */
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(PermGrantViewModel::class.java)) {
            "Unsupported ViewModel class: ${modelClass.name}"
        }
        val labelResolver = AppDisplayLabelResolver(appContext)
        return PermGrantViewModel(
            rootSessionRepository = LibsuRootSessionRepository(appContext),
            preferencesRepository = DataStorePreferencesRepository(appContext),
            resolveAppLabels = labelResolver::resolveLabels,
        ) as T
    }
}
