package com.tgfile

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

private const val TELEGRAM_PACKAGE = "org.telegram.messenger"
private val VIDEO_DIR = File("/storage/emulated/0/Android/media/org.telegram.messenger/Telegram/Telegram Video")
private val VIDEO_EXT = setOf("mp4", "mkv", "mov", "webm", "3gp", "avi")

class MainActivity : Activity() {

    private val videos = mutableListOf<File>()
    private lateinit var status: TextView
    private lateinit var list: ListView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        list = findViewById(R.id.list)
        list.adapter = Adapter()
        if (!hasAccess()) requestAccess()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        reload()
    }

    private fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 1)
        }
    }

    private fun reload() {
        videos.clear()
        when {
            !hasAccess() -> status.text = "Allow file access to see videos"
            !VIDEO_DIR.isDirectory -> status.text = "Telegram video folder not found"
            else -> {
                videos.addAll(
                    VIDEO_DIR.listFiles().orEmpty()
                        .filter { it.isFile && it.extension.lowercase() in VIDEO_EXT }
                        .sortedByDescending { it.lastModified() }
                )
                status.text = if (videos.isEmpty()) "No videos" else "${videos.size} videos"
            }
        }
        (list.adapter as BaseAdapter).notifyDataSetChanged()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun mime(f: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "video/*"

    private fun shareToTelegram(f: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            setPackage(TELEGRAM_PACKAGE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast("Telegram is not installed")
        }
    }

    private fun saveToGallery(f: File) {
        Thread {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, f.name)
                        put(MediaStore.Video.Media.MIME_TYPE, mime(f))
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Telegram")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values
                    ) ?: error("could not create file")
                    contentResolver.openOutputStream(uri)!!.use { out ->
                        f.inputStream().use { it.copyTo(out) }
                    }
                    val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                    contentResolver.update(uri, done, null, null)
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Telegram")
                    dir.mkdirs()
                    val dest = File(dir, f.name)
                    f.copyTo(dest, overwrite = true)
                    MediaScannerConnection.scanFile(this, arrayOf(dest.path), arrayOf(mime(f)), null)
                }
                runOnUiThread { toast("Saved to Movies/Telegram") }
            } catch (e: Exception) {
                runOnUiThread { toast("Save failed: ${e.message}") }
            }
        }.start()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = videos.size
        override fun getItem(position: Int): Any = videos[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_video, parent, false)
            val f = videos[position]
            view.findViewById<TextView>(R.id.name).text = f.name
            view.findViewById<TextView>(R.id.size).text = "%.1f MB".format(f.length() / 1048576.0)
            view.findViewById<Button>(R.id.share).setOnClickListener { shareToTelegram(f) }
            view.findViewById<Button>(R.id.save).setOnClickListener { saveToGallery(f) }
            return view
        }
    }
}
