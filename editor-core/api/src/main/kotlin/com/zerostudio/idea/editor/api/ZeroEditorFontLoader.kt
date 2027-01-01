package com.zerostudio.idea.editor.api

import android.content.Context
import android.graphics.Typeface
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Bounded, process-local Typeface cache for ZeroEditor.
 *
 * Typeface creation and filesystem metadata reads run on Dispatchers.IO. Cache access is
 * synchronized because editors may request fonts concurrently from different lifecycle scopes.
 */
internal object ZeroEditorFontLoader {

    private const val CACHE_CAPACITY = 16

    private val cache = object : LruCache<String, Typeface>(CACHE_CAPACITY) {}

    suspend fun loadFromAsset(context: Context, assetPath: String): Typeface? =
        withContext(Dispatchers.IO) {
            val path = assetPath.trim()
            if (path.isEmpty() || path.startsWith("/") || path.split('/').any { it == ".." }) {
                return@withContext null
            }

            val key = "asset:${context.packageName}:$path"
            synchronized(cache) {
                cache.get(key)
            } ?: runCatching {
                Typeface.createFromAsset(context.assets, path)
            }.getOrNull()?.also { typeface ->
                synchronized(cache) {
                    cache.put(key, typeface)
                }
            }
        }

    suspend fun loadFromFile(file: File): Typeface? =
        withContext(Dispatchers.IO) {
            val canonical = runCatching { file.canonicalFile }.getOrNull()
                ?: return@withContext null
            if (!canonical.isFile || !canonical.canRead() || canonical.length() <= 0L) {
                return@withContext null
            }

            val key = "file:${canonical.path}:${canonical.lastModified()}:${canonical.length()}"
            synchronized(cache) {
                cache.get(key)
            } ?: runCatching {
                Typeface.createFromFile(canonical)
            }.getOrNull()?.also { typeface ->
                synchronized(cache) {
                    cache.put(key, typeface)
                }
            }
        }

    fun clearCache() {
        synchronized(cache) {
            cache.evictAll()
        }
    }
}
