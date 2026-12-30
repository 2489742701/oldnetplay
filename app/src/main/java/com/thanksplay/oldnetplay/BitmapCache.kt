package com.thanksplay.oldnetplay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.SoftReference
import java.security.MessageDigest
import java.util.Collections
import java.util.HashSet
import java.util.UUID

object BitmapCache {

    private const val TAG = "BitmapCache"
    private const val DISK_CACHE_SUBDIR = "tab_snapshots"
    private const val THUMBNAIL_WIDTH = 200

    private var memoryCache: android.util.LruCache<String, Bitmap>? = null
    private var reusableBitmaps: MutableSet<SoftReference<Bitmap>>? = null
    private var diskCacheDir: File? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return

        val maxMemory = (Runtime.getRuntime().maxMemory() / 1024).toInt()
        val cacheSize = maxMemory / 8

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
            reusableBitmaps = Collections.synchronizedSet(HashSet())
        }

        memoryCache = object : android.util.LruCache<String, Bitmap>(cacheSize) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return value.byteCount / 1024
            }

            override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
                if (reusableBitmaps != null && oldValue.isMutable && !oldValue.isRecycled) {
                    reusableBitmaps!!.add(SoftReference(oldValue))
                }
            }
        }

        diskCacheDir = File(context.filesDir, DISK_CACHE_SUBDIR)
        if (!diskCacheDir!!.exists()) {
            diskCacheDir!!.mkdirs()
        }

        initialized = true
        Log.d(TAG, "BitmapCache initialized, cache size: ${cacheSize}KB")
    }

    fun generateTabId(): String {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16)
    }

    private fun hashKey(key: String): String {
        return try {
            val md = MessageDigest.getInstance("MD5")
            val digest = md.digest(key.toByteArray())
            digest.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            key.replace("[^a-zA-Z0-9]".toRegex(), "_")
        }
    }

    private fun getCacheFileName(key: String): String {
        return "${hashKey(key)}.jpg"
    }

    fun addBitmapToCache(key: String, bitmap: Bitmap, saveToDisk: Boolean = true) {
        if (!initialized || memoryCache == null) return

        synchronized(memoryCache!!) {
            memoryCache!!.put(key, bitmap)
        }

        if (saveToDisk && diskCacheDir != null) {
            saveBitmapToDiskAsync(key, bitmap)
        }
    }

    fun getBitmapFromMemCache(key: String): Bitmap? {
        if (!initialized || memoryCache == null) return null
        val bitmap = memoryCache!!.get(key)
        if (bitmap != null && bitmap.isRecycled) {
            memoryCache!!.remove(key)
            return null
        }
        return bitmap
    }

    fun getBitmapFromDiskCache(key: String): Bitmap? {
        if (!initialized || diskCacheDir == null) return null

        val cacheFile = File(diskCacheDir, getCacheFileName(key))
        if (!cacheFile.exists() || cacheFile.length() < 1024) {
            return null
        }

        return try {
            val options = BitmapFactory.Options()
            options.inJustDecodeBounds = true
            BitmapFactory.decodeFile(cacheFile.absolutePath, options)

            options.inSampleSize = calculateInSampleSize(options, THUMBNAIL_WIDTH, THUMBNAIL_WIDTH)
            options.inJustDecodeBounds = false
            options.inMutable = true

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
                options.inBitmap = getBitmapFromReusableSet(options)
            }

            BitmapFactory.decodeFile(cacheFile.absolutePath, options)
        } catch (e: Exception) {
            Log.e(TAG, "Error loading bitmap from disk: ${e.message}")
            null
        }
    }

    private fun getBitmapFromReusableSet(options: BitmapFactory.Options): Bitmap? {
        if (reusableBitmaps == null || reusableBitmaps!!.isEmpty()) {
            return null
        }

        synchronized(reusableBitmaps!!) {
            val iterator = reusableBitmaps!!.iterator()
            while (iterator.hasNext()) {
                val bitmapRef = iterator.next()
                val bitmap = bitmapRef.get()
                if (bitmap != null && bitmap.isMutable && canUseForInBitmap(bitmap, options)) {
                    iterator.remove()
                    return bitmap
                } else if (bitmap == null) {
                    iterator.remove()
                }
            }
        }
        return null
    }

    private fun canUseForInBitmap(candidate: Bitmap, targetOptions: BitmapFactory.Options): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                val width = targetOptions.outWidth / targetOptions.inSampleSize
                val height = targetOptions.outHeight / targetOptions.inSampleSize
                val byteCount = width * height * 4
                byteCount <= candidate.allocationByteCount
            } else {
                candidate.width == targetOptions.outWidth && 
                candidate.height == targetOptions.outHeight && 
                targetOptions.inSampleSize == 1
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun saveBitmapToDiskAsync(key: String, bitmap: Bitmap) {
        Thread {
            try {
                if (diskCacheDir == null) {
                    Log.e(TAG, "diskCacheDir is null, cannot save bitmap")
                    return@Thread
                }
                
                if (!diskCacheDir!!.exists()) {
                    val created = diskCacheDir!!.mkdirs()
                    if (!created) {
                        Log.e(TAG, "Failed to create disk cache directory: ${diskCacheDir!!.absolutePath}")
                        return@Thread
                    }
                }
                
                val fileName = getCacheFileName(key)
                val cacheFile = File(diskCacheDir, fileName)
                val tempFile = File(diskCacheDir, "$fileName.tmp")

                val outputStream = FileOutputStream(tempFile)
                bitmap.compress(Bitmap.CompressFormat.JPEG, 80, outputStream)
                outputStream.flush()
                outputStream.close()

                if (cacheFile.exists()) {
                    cacheFile.delete()
                }
                if (tempFile.renameTo(cacheFile)) {
                    Log.d(TAG, "Bitmap saved to disk: $key -> $fileName")
                } else {
                    Log.e(TAG, "Failed to rename temp file")
                    tempFile.delete()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error saving bitmap to disk: ${e.message}")
            }
        }.start()
    }

    fun evictBitmap(key: String) {
        if (!initialized) return

        memoryCache?.remove(key)

        if (diskCacheDir != null) {
            val cacheFile = File(diskCacheDir, getCacheFileName(key))
            if (cacheFile.exists()) {
                cacheFile.delete()
            }
        }
    }

    fun evictAll() {
        if (!initialized) return

        memoryCache?.evictAll()

        diskCacheDir?.listFiles()?.forEach { it.delete() }

        reusableBitmaps?.clear()

        Log.d(TAG, "All cache evicted")
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    fun getCacheStats(): String {
        if (!initialized || memoryCache == null) return "Not initialized"
        return "Memory: ${memoryCache!!.size()}/${memoryCache!!.maxSize()}KB"
    }
}
