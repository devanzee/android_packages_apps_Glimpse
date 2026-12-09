package org.lineageos.glimpse

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

object BrankasStore {
    private fun prefs(c: Context) = c.getSharedPreferences("brankas", Context.MODE_PRIVATE)

    fun dir(c: Context): File = File(c.filesDir, "brankas").apply { mkdirs() }

    fun hasPin(c: Context) = prefs(c).contains("hash")

    fun setPin(c: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", hash(salt, pin))
            .apply()
    }

    fun checkPin(c: Context, pin: String): Boolean {
        val p = prefs(c)
        val salt = Base64.decode(p.getString("salt", "") ?: "", Base64.NO_WRAP)
        return hash(salt, pin) == p.getString("hash", null)
    }

    private fun hash(salt: ByteArray, pin: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return Base64.encodeToString(md.digest(pin.toByteArray()), Base64.NO_WRAP)
    }
}

class BrankasActivity : Activity() {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private lateinit var root: FrameLayout
    private var unlocked = false
    private var picking = false
    private var setupPin: String? = null
    private var viewer: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#0D1117"))
        root.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            insets
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!unlocked) showPin()
    }

    override fun onStop() {
        super.onStop()
        viewer?.dismiss()
        viewer = null
        if (!picking) unlocked = false
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    private fun glass() = GradientDrawable().apply {
        setColor(Color.parseColor("#26FFFFFF"))
        cornerRadius = dp(18).toFloat()
        setStroke(dp(1), Color.parseColor("#40FFFFFF"))
    }

    private fun label(t: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(Color.WHITE)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun btn(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        setTextColor(Color.WHITE)
        background = glass()
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun setScreen(v: View) {
        root.removeAllViews()
        root.addView(v, MATCH, MATCH)
    }

    private fun showPin() {
        val creating = !BrankasStore.hasPin(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        val title = label(
            when {
                creating && setupPin == null -> "Buat PIN baru"
                creating -> "Ulangi PIN"
                else -> "Masukkan PIN"
            }, 22f, true
        )
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            gravity = Gravity.CENTER
            textSize = 28f
            setTextColor(Color.WHITE)
            background = glass()
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val ok = btn("Lanjut") {
            val pin = input.text.toString()
            if (pin.length < 4) {
                toast("Minimal 4 angka")
            } else if (creating) {
                val first = setupPin
                if (first == null) {
                    setupPin = pin
                    showPin()
                } else if (first == pin) {
                    BrankasStore.setPin(this, pin)
                    setupPin = null
                    unlocked = true
                    showList()
                } else {
                    setupPin = null
                    toast("PIN tidak sama, ulangi")
                    showPin()
                }
            } else if (BrankasStore.checkPin(this, pin)) {
                unlocked = true
                showList()
            } else {
                toast("PIN salah")
                input.setText("")
            }
        }
        col.addView(title)
        col.addView(input, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(24) })
        col.addView(ok, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })
        setScreen(col)
    }

    private fun shownName(f: File) = f.name.substringAfter("__")

    private fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    private fun showList() {
        val files = BrankasStore.dir(this).listFiles()
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        col.addView(label("Brankas", 26f, true))
        col.addView(label("${files.size} file tersembunyi", 14f).apply { alpha = 0.7f })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(btn("+ Sembunyikan") { pick() }, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(btn("Kunci") {
            unlocked = false
            showPin()
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })

        if (files.isEmpty()) {
            col.addView(
                label("Belum ada file. Tap + Sembunyikan.", 15f).apply { alpha = 0.7f },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(24) }
            )
        }
        val names = files.map { "${shownName(it)}\n${it.length() / 1024} KB" }
        val list = ListView(this).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(8)
            adapter = object : ArrayAdapter<String>(
                this@BrankasActivity, android.R.layout.simple_list_item_1, names
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getView(position, convertView, parent) as TextView
                    v.setTextColor(Color.WHITE)
                    v.background = glass()
                    v.setPadding(dp(16), dp(12), dp(16), dp(12))
                    return v
                }
            }
            setOnItemClickListener { _, _, pos, _ -> options(files[pos]) }
        }
        col.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(16) })
        setScreen(col)
    }

    private fun pick() {
        picking = true
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        startActivityForResult(i, 1)
    }

    private fun nameOf(u: Uri): String {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) return c.getString(0) }
        return "file_${System.currentTimeMillis()}"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        picking = false
        if (requestCode != 1 || resultCode != RESULT_OK || data == null) return
        val uris = LinkedHashSet<Uri>()
        data.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        data.data?.let { uris.add(it) }
        toast("Memproses ${uris.size} file...")
        Thread {
            var ok = 0
            var deleted = 0
            for (u in uris) {
                val out = File(
                    BrankasStore.dir(this),
                    "${System.currentTimeMillis()}_${ok}__" + nameOf(u).replace('/', '_')
                )
                try {
                    val input = contentResolver.openInputStream(u) ?: continue
                    input.use { s -> out.outputStream().use { s.copyTo(it) } }
                    ok++
                    try {
                        if (DocumentsContract.deleteDocument(contentResolver, u)) deleted++
                    } catch (e: Exception) {
                    }
                } catch (e: Exception) {
                    out.delete()
                }
            }
            runOnUiThread {
                toast(
                    "$ok file disembunyikan, $deleted file asli terhapus" +
                        if (deleted < ok) ". Sisanya hapus manual lewat galeri/file manager" else ""
                )
                showList()
            }
        }.start()
    }

    private fun options(f: File) {
        val mime = mimeOf(shownName(f))
        val canOpen = mime.startsWith("image/") || mime.startsWith("video/")
        val items = if (canOpen) arrayOf("Buka", "Kembalikan", "Hapus permanen")
        else arrayOf("Kembalikan", "Hapus permanen")
        AlertDialog.Builder(this).setTitle(shownName(f)).setItems(items) { _, which ->
            when (items[which]) {
                "Buka" -> open(f, mime)
                "Kembalikan" -> restore(f)
                else -> AlertDialog.Builder(this)
                    .setMessage("Hapus permanen? Tidak bisa dibatalkan.")
                    .setPositiveButton("Hapus") { _, _ ->
                        f.delete()
                        showList()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        }.show()
    }

    private fun open(f: File, mime: String) {
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.window?.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        val frame = FrameLayout(this)
        if (mime.startsWith("image/")) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (o.outWidth / s > 2048 || o.outHeight / s > 2048) s *= 2
            val bmp = BitmapFactory.decodeFile(
                f.path, BitmapFactory.Options().apply { inSampleSize = s }
            )
            frame.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, MATCH, MATCH)
        } else {
            val vv = VideoView(this)
            vv.setMediaController(MediaController(this).also { it.setAnchorView(vv) })
            vv.setOnPreparedListener { it.start() }
            vv.setVideoPath(f.path)
            frame.addView(vv, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        }
        d.setContentView(frame)
        viewer = d
        d.show()
    }

    private fun restore(f: File) {
        Thread {
            val name = shownName(f)
            val mime = mimeOf(name)
            val (base, dir) = when {
                mime.startsWith("image/") ->
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
                mime.startsWith("video/") ->
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
                else ->
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
            }
            var ok = false
            try {
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/Brankas")
                }
                val u = contentResolver.insert(base, v)
                if (u != null) {
                    val wrote = contentResolver.openOutputStream(u)?.use { o ->
                        f.inputStream().use { it.copyTo(o) }
                        true
                    } ?: false
                    ok = wrote && f.delete()
                }
            } catch (e: Exception) {
            }
            runOnUiThread {
                toast(if (ok) "Dikembalikan ke $dir/Brankas" else "Gagal mengembalikan")
                showList()
            }
        }.start()
    }
}
