package me.rerere.rikkahub

import android.content.Context
import android.os.Build
import com.whl.quickjs.android.QuickJSLoader
import me.rerere.rikkahub.di.appModule
import me.rerere.rikkahub.di.dataSourceModule
import me.rerere.rikkahub.di.repositoryModule
import me.rerere.rikkahub.di.viewModelModule
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

/**
 * Lazy process runtime for ChatAI. Koin and QuickJS are initialized only when a ChatAI
 * entry point is opened, not for ordinary IDE launches.
 */
object RikkaHubRuntime {
    @Volatile private var quickJsInitialized = false

    @Synchronized
    fun ensureStarted(context: Context) {
        if (GlobalContext.getOrNull() == null) {
            startKoin {
                androidLogger()
                androidContext(context.applicationContext)
                workManagerFactory()
                modules(appModule, viewModelModule, dataSourceModule, repositoryModule)
            }
        }
        if (!quickJsInitialized && Build.FINGERPRINT != "robolectric") {
            QuickJSLoader.init()
            quickJsInitialized = true
        }
    }
}
