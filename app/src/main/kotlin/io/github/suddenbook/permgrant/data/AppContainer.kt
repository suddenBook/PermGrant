package io.github.suddenbook.permgrant.data

import android.content.Context

/**
 * The objects that exist once per process and are shared by every ViewModel.
 *
 * Each is created on first use. The root session in particular has to outlive any single screen, because the
 * service binding and a run in progress belong to the process, not to an Activity.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val rootSession: RootSession by lazy { DefaultRootSession(LibsuRootServiceLink(appContext)) }

    val settingsRepository: SettingsRepository by lazy { DataStoreSettingsRepository(appContext) }

    val appLabelResolver: AppDisplayLabelResolver by lazy { AppDisplayLabelResolver(appContext) }
}
