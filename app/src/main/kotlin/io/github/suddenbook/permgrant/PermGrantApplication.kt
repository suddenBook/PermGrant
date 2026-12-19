package io.github.suddenbook.permgrant

import android.app.Application
import com.topjohnwu.superuser.Shell
import io.github.suddenbook.permgrant.data.AppContainer

/**
 * Application entry point: configures libsu's default root shell without main-thread I/O and owns the objects
 * that exist once per process.
 */
class PermGrantApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    companion object {
        init {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(Shell.Builder.create().setTimeout(15))
        }
    }
}
