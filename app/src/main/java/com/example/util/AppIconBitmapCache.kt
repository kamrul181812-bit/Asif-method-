package com.example.util

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lightweight memory-bounded LRU cache for installed app icons.
 * Converts Drawables to compact square bitmaps so overlay and Compose lists stay fast and low-RAM.
 */
class AppIconBitmapCache(context: Context) {

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager

    // Cap cache at ~2 MB so memory footprint stays minimal on budget devices like Symphony Inova 30.
    private val cache = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun getCached(packageName: String): Bitmap? = cache.get(packageName)

    suspend fun loadIcon(packageName: String, targetSizePx: Int = 128): Bitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val drawable = packageManager.getApplicationIcon(packageName)
                val bitmap = drawableToBitmap(drawable, targetSizePx)
                cache.put(packageName, bitmap)
                bitmap
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: Exception) {
                null
            }
        }
    }

    fun loadIconBlocking(packageName: String, targetSizePx: Int = 128): Bitmap? {
        cache.get(packageName)?.let { return it }
        return try {
            val drawable = packageManager.getApplicationIcon(packageName)
            val bitmap = drawableToBitmap(drawable, targetSizePx)
            cache.put(packageName, bitmap)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        cache.evictAll()
    }

    private fun drawableToBitmap(drawable: Drawable, targetSizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null &&
            drawable.bitmap.width <= targetSizePx && drawable.bitmap.height <= targetSizePx
        ) {
            return drawable.bitmap
        }
        val size = targetSizePx.coerceIn(64, 192)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
