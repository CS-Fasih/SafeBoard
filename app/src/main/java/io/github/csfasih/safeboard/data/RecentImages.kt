package io.github.csfasih.safeboard.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors

/**
 * Offers the screenshot you just took, or a picture you just copied, for one tap into the text field.
 *
 * Screenshots need the photo permission, which is off until the user grants it. Only the newest entry of
 * the last two minutes is looked at. It is copied to the private cache so it can be handed to the app
 * being typed in, and the copy is replaced or removed the next time.
 */
class RecentImages(private val context: Context, private val prefs: Prefs) {
    class Item(val uri: Uri, val mime: String, val thumbnail: Bitmap, val screenshot: Boolean, val time: Long, internal val key: String)

    var onChange: (() -> Unit)? = null
    private var item: Item? = null
    private var dismissed: String? = null
    private var watching = false
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val folder = File(context.cacheDir, "shared")

    /** The Google Play edition leaves the permission out, see docs/RELEASING.md. */
    val screenshotsPossible: Boolean by lazy {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        info.requestedPermissions?.contains(permission) == true
    }

    val permission: String get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    val permitted: Boolean get() = screenshotsPossible && context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = look()
    }

    /** Called while the keyboard is on screen. */
    fun start() {
        if (watching || !prefs.screenshots || !permitted) return
        watching = true
        context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        look()
    }

    fun stop() {
        if (watching) context.contentResolver.unregisterContentObserver(observer)
        watching = false
    }

    fun current(): Item? = item?.takeIf { it.key != dismissed && System.currentTimeMillis() - it.time < FRESH_MS && !prefs.incognito && (!it.screenshot || prefs.screenshots) }
    fun dismiss() { item?.let { dismissed = it.key } }

    private fun look() = worker.execute {
        try {
            val newest = newestScreenshot() ?: return@execute
            if (item?.key != newest.first.toString()) offer(newest.first, newest.second, screenshot = true)
        } catch (e: Exception) {
            Log.w(TAG, "Recent screenshot could not be read", e)
        }
    }

    private fun newestScreenshot(): Pair<Uri, Long>? {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val place = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else @Suppress("DEPRECATION") MediaStore.Images.Media.DATA
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.DISPLAY_NAME, place)
        val since = (System.currentTimeMillis() - FRESH_MS) / 1000
        context.contentResolver.query(images, columns, "${MediaStore.Images.Media.DATE_ADDED} >= ?", arrayOf(since.toString()), "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val where = c.getString(2).orEmpty() + "/" + c.getString(3).orEmpty()
                if (where.contains("screenshot", ignoreCase = true) || where.contains("screen_shot", ignoreCase = true)) {
                    return ContentUris.withAppendedId(images, c.getLong(0)) to c.getLong(1) * 1000
                }
            }
        }
        return null
    }

    /** A picture was copied; the clipboard lets us read it without any permission. */
    fun copied(uri: Uri) = worker.execute {
        try {
            offer(uri, System.currentTimeMillis(), screenshot = false)
        } catch (e: Exception) {
            Log.w(TAG, "Copied picture could not be read", e)
        }
    }

    private fun offer(source: Uri, time: Long, screenshot: Boolean) {
        val mime = context.contentResolver.getType(source)?.takeIf { it.startsWith("image/") } ?: return
        folder.mkdirs()
        folder.listFiles()?.forEach { it.delete() }
        val copy = File(folder, "image_$time." + mime.substringAfter('/').replace("jpeg", "jpg").filter { it.isLetterOrDigit() })
        context.contentResolver.openInputStream(source)?.use { input -> copy.outputStream().use { input.copyTo(it) } } ?: return
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(copy.path, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= THUMBNAIL) sample *= 2
        val thumbnail = BitmapFactory.decodeFile(copy.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        val shared = FileProvider.getUriForFile(context, context.packageName + ".images", copy)
        val found = Item(shared, mime, thumbnail, screenshot, time, source.toString())
        main.post {
            item = found
            if (!screenshot) dismissed = null
            onChange?.invoke()
        }
    }

    private companion object {
        const val TAG = "SafeBoard"
        const val FRESH_MS = 2 * 60 * 1000L
        const val THUMBNAIL = 96
    }
}
