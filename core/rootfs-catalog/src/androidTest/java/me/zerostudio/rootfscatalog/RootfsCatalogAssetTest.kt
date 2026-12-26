package me.zerostudio.rootfscatalog

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the real Android AssetManager and packaged compressed catalog assets.
 *
 * These checks intentionally run as instrumentation tests. Loading merged APK
 * assets and exercising the Android Brotli decoder are platform integration
 * behavior, not pure JVM unit-test behavior.
 */
@RunWith(AndroidJUnit4::class)
class RootfsCatalogAssetTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun bundledArchiveIndexContainsAllInstallableRootfsUrls() {
        val entries = RootfsCatalog.load(context)

        assertEquals(1626, entries.size)
        assertEquals(1482, entries.count { it.sourceId == RootfsCatalog.UBUNTU_BASE_MINIMAL })
        assertEquals(72, entries.count { it.sourceId == RootfsCatalog.UBUNTU_WSL_STANDARD })
        assertEquals(39, entries.count { it.sourceId == RootfsCatalog.DEBIAN_LXC_DEFAULT })
        assertEquals(33, entries.count { it.sourceId == RootfsCatalog.DEBIAN_LXC_CLOUD })
        assertTrue(entries.any {
            it.release == "noble" && it.profile == "minimal" && it.architecture == "arm64"
        })
    }

    @Test
    fun bundledResourceIndexRetainsEverySourceUrl() {
        val urls = RootfsCatalog.loadAllSourceUrls(context)

        assertEquals(5445, urls.size)
        assertTrue(urls.any { it.endsWith("/SHA256SUMS") })
        assertTrue(urls.any { it.endsWith(".gpg") })
        assertTrue(urls.any { it.endsWith(".zsync") })
    }
}
