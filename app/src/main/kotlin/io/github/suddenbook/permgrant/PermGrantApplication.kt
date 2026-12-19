package io.github.suddenbook.permgrant

import android.app.Application
import com.topjohnwu.superuser.Shell

/**
 * Application entry point configuring libsu's default root shell builder without main-thread I/O.
 */
class PermGrantApplication : Application() {
    companion object {
        init {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_MOUNT_MASTER)
                    .setTimeout(15),
            )
        }
    }
}
