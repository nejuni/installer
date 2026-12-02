package com.nejuni.installer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.TextUtils
import android.text.format.Formatter
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

// Gruvbox dark palette
private val BG_H = 0xFF1D2021.toInt()
private val BG = 0xFF282828.toInt()
private val BG1 = 0xFF3C3836.toInt()
private val FG = 0xFFEBDBB2.toInt()
private val GRAY = 0xFF928374.toInt()
private val YELLOW = 0xFFFABD2F.toInt()
private val AQUA = 0xFF8EC07C.toInt()

class MainActivity : Activity() {

    private enum class Sort(val title: String, val shortName: String) {
        NEWEST("Date modified (newest first)", "Newest"),
        OLDEST("Date modified (oldest first)", "Oldest"),
        NAME("Name (A-Z)", "Name"),
        SIZE("Size (largest first)", "Size")
    }

    private enum class Stage { STORAGE, INSTALL }

    private class Entry(val file: File, val isUp: Boolean = false)

    private class ApkInfo(val label: String, val version: String, val icon: Bitmap?)

    private val items = ArrayList<Entry>()
    private val adapter = FileAdapter()
    private val pool = Executors.newFixedThreadPool(3)
    private val apkCache = LruCache<String, ApkInfo>(200)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    @Suppress("DEPRECATION")
    private val rootDir: File = Environment.getExternalStorageDirectory()
    private var currentDir: File = rootDir
    private var sort = Sort.NEWEST

    private var gateStage = Stage.STORAGE
    private var askedStorage = false
    private var askedInstall = false

    private lateinit var browser: LinearLayout
    private lateinit var gate: LinearLayout
    private lateinit var gateTitle: TextView
    private lateinit var gateText: TextView
    private lateinit var gateButton: Button
    private lateinit var pathView: TextView
    private lateinit var sortView: TextView
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView

    // ---------------------------------------------------------------- lifecycle

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG_H
        window.navigationBarColor = BG_H
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        pool.shutdownNow()
        super.onDestroy()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        val parent = currentDir.parentFile
        if (browser.visibility == View.VISIBLE && currentDir.path != rootDir.path && parent != null) {
            go(parent)
        } else {
            super.onBackPressed()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    // ---------------------------------------------------------------- permissions

    private fun hasStorage(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    private fun canInstall(): Boolean = packageManager.canRequestPackageInstalls()

    private fun requestStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            val uri = Uri.parse("package:$packageName")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, uri))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            val perm = Manifest.permission.READ_EXTERNAL_STORAGE
            if (askedStorage && !shouldShowRequestPermissionRationale(perm)) {
                // Permanently denied: send the user to app settings.
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            } else {
                requestPermissions(arrayOf(perm), 1)
            }
        }
    }

    private fun requestInstall() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        )
    }

    /** Decides what to show: storage gate -> install gate -> file list. */
    private fun refresh() {
        when {
            !hasStorage() -> {
                showGate(Stage.STORAGE)
                if (!askedStorage) {
                    requestStorage()
                    askedStorage = true
                }
            }
            !canInstall() -> {
                showGate(Stage.INSTALL)
                if (!askedInstall) {
                    askedInstall = true
                    requestInstall()
                }
            }
            else -> showBrowser()
        }
    }

    private fun showGate(stage: Stage) {
        gateStage = stage
        if (stage == Stage.STORAGE) {
            gateTitle.text = "Allow file access"
            gateText.text = "Installer needs access to your storage to find APK files."
            gateButton.text = "Allow access"
        } else {
            gateTitle.text = "Allow app installs"
            gateText.text = "Allow Installer to install apps so the APKs you pick can be installed."
            gateButton.text = "Allow installs"
        }
        browser.visibility = View.GONE
        gate.visibility = View.VISIBLE
    }

    private fun showBrowser() {
        gate.visibility = View.GONE
        browser.visibility = View.VISIBLE
        if (!currentDir.isDirectory) currentDir = rootDir
        load(false)
    }

    // ---------------------------------------------------------------- file list

    private fun go(dir: File) {
        currentDir = dir
        load(true)
    }

    private fun load(resetScroll: Boolean) {
        val all = (currentDir.listFiles() ?: emptyArray<File>()).filter {
            !it.name.startsWith(".") && (it.isDirectory || it.name.endsWith(".apk", ignoreCase = true))
        }
        val dirs = all.filter { it.isDirectory }
        val apks = all.filter { !it.isDirectory }

        val sortedDirs = when (sort) {
            Sort.NEWEST -> dirs.sortedByDescending { it.lastModified() }
            Sort.OLDEST -> dirs.sortedBy { it.lastModified() }
            Sort.NAME, Sort.SIZE -> dirs.sortedBy { it.name.lowercase() }
        }
        val sortedApks = when (sort) {
            Sort.NEWEST -> apks.sortedByDescending { it.lastModified() }
            Sort.OLDEST -> apks.sortedBy { it.lastModified() }
            Sort.NAME -> apks.sortedBy { it.name.lowercase() }
            Sort.SIZE -> apks.sortedByDescending { it.length() }
        }

        items.clear()
        val parent = currentDir.parentFile
        if (currentDir.path != rootDir.path && parent != null) items.add(Entry(parent, true))
        sortedDirs.forEach { items.add(Entry(it)) }
        sortedApks.forEach { items.add(Entry(it)) }

        pathView.text = currentDir.path
        sortView.text = "Sort: " + sort.shortName
        emptyView.visibility = if (sortedDirs.isEmpty() && sortedApks.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        if (resetScroll) listView.setSelection(0)
    }

    private fun showSortDialog() {
        val titles: Array<CharSequence> = Sort.values().map { it.title as CharSequence }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Sort by")
            .setSingleChoiceItems(titles, sort.ordinal) { dialog, which ->
                sort = Sort.values()[which]
                dialog.dismiss()
                load(true)
            }
            .show()
    }

    // ---------------------------------------------------------------- APK info

    @Suppress("DEPRECATION")
    private fun loadApk(file: File): ApkInfo {
        return try {
            val pm = packageManager
            val pkg = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(0))
            } else {
                pm.getPackageArchiveInfo(file.path, 0)
            }
            val app = pkg?.applicationInfo
            if (pkg == null || app == null) {
                ApkInfo("Unreadable APK", "", null)
            } else {
                app.sourceDir = file.path
                app.publicSourceDir = file.path
                val label = app.loadLabel(pm).toString()
                val icon = try {
                    toBitmap(app.loadIcon(pm), 144)
                } catch (t: Throwable) {
                    null
                }
                ApkInfo(label, pkg.versionName ?: "", icon)
            }
        } catch (t: Throwable) {
            ApkInfo("Unreadable APK", "", null)
        }
    }

    private fun toBitmap(d: Drawable, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        d.setBounds(0, 0, size, size)
        d.draw(canvas)
        return bmp
    }

    // ---------------------------------------------------------------- install

    private fun install(file: File) {
        if (!canInstall()) {
            refresh()
            return
        }
        pool.execute {
            var sessionId = -1
            val installer = packageManager.packageInstaller
            try {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    FileInputStream(file).use { input ->
                        session.openWrite("base.apk", 0, file.length()).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                    val intent = Intent(this, InstallReceiver::class.java)
                    var flags = PendingIntent.FLAG_UPDATE_CURRENT
                    if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
                    val pending = PendingIntent.getBroadcast(this, sessionId, intent, flags)
                    session.commit(pending.intentSender)
                }
            } catch (e: Exception) {
                if (sessionId >= 0) {
                    try {
                        installer.abandonSession(sessionId)
                    } catch (ignored: Exception) {
                    }
                }
                runOnUiThread {
                    Toast.makeText(this, "Could not install: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    @Suppress("DEPRECATION")
    private fun buildUi(): View {
        val root = FrameLayout(this)
        root.setBackgroundColor(BG_H)
        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(
                insets.systemWindowInsetLeft,
                insets.systemWindowInsetTop,
                insets.systemWindowInsetRight,
                insets.systemWindowInsetBottom
            )
            insets
        }

        // ----- browser
        browser = LinearLayout(this)
        browser.orientation = LinearLayout.VERTICAL
        browser.setBackgroundColor(BG)

        val header = LinearLayout(this)
        header.orientation = LinearLayout.VERTICAL
        header.setBackgroundColor(BG_H)
        header.setPadding(dp(16), dp(12), dp(16), dp(10))

        val titleRow = LinearLayout(this)
        titleRow.orientation = LinearLayout.HORIZONTAL
        titleRow.gravity = Gravity.CENTER_VERTICAL

        val title = TextView(this)
        title.text = "Installer"
        title.setTextColor(YELLOW)
        title.textSize = 22f
        title.typeface = Typeface.DEFAULT_BOLD
        titleRow.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        sortView = TextView(this)
        sortView.setTextColor(FG)
        sortView.textSize = 13f
        sortView.setPadding(dp(12), dp(6), dp(12), dp(6))
        sortView.background = rounded(BG1, 14)
        sortView.setOnClickListener { showSortDialog() }
        titleRow.addView(
            sortView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        header.addView(titleRow)

        pathView = TextView(this)
        pathView.setTextColor(GRAY)
        pathView.textSize = 12f
        pathView.maxLines = 1
        pathView.ellipsize = TextUtils.TruncateAt.START
        pathView.setPadding(0, dp(6), 0, 0)
        header.addView(pathView)

        browser.addView(
            header,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val listFrame = FrameLayout(this)
        listView = ListView(this)
        listView.divider = ColorDrawable(BG1)
        listView.dividerHeight = 1
        listView.selector = ColorDrawable(0x33FABD2F)
        listView.cacheColorHint = Color.TRANSPARENT
        listView.overScrollMode = View.OVER_SCROLL_NEVER
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ ->
            val e = items[position]
            if (e.isUp || e.file.isDirectory) go(e.file) else install(e.file)
        }
        listFrame.addView(
            listView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        emptyView = TextView(this)
        emptyView.text = "No APK files here"
        emptyView.setTextColor(GRAY)
        emptyView.textSize = 15f
        emptyView.gravity = Gravity.CENTER
        emptyView.visibility = View.GONE
        listFrame.addView(
            emptyView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        browser.addView(listFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(
            browser,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        // ----- permission gate
        gate = LinearLayout(this)
        gate.orientation = LinearLayout.VERTICAL
        gate.gravity = Gravity.CENTER
        gate.setBackgroundColor(BG)
        gate.setPadding(dp(32), dp(32), dp(32), dp(32))
        gate.visibility = View.GONE

        val logo = ImageView(this)
        logo.setImageResource(R.mipmap.ic_launcher)
        gate.addView(logo, LinearLayout.LayoutParams(dp(96), dp(96)))

        gateTitle = TextView(this)
        gateTitle.setTextColor(YELLOW)
        gateTitle.textSize = 22f
        gateTitle.typeface = Typeface.DEFAULT_BOLD
        gateTitle.gravity = Gravity.CENTER
        gateTitle.setPadding(0, dp(20), 0, dp(8))
        gate.addView(gateTitle)

        gateText = TextView(this)
        gateText.setTextColor(FG)
        gateText.textSize = 15f
        gateText.gravity = Gravity.CENTER
        gate.addView(gateText)

        gateButton = Button(this)
        gateButton.isAllCaps = false
        gateButton.setTextColor(BG)
        gateButton.textSize = 16f
        gateButton.typeface = Typeface.DEFAULT_BOLD
        gateButton.background = rounded(YELLOW, 24)
        gateButton.setPadding(dp(28), 0, dp(28), 0)
        gateButton.setOnClickListener {
            if (gateStage == Stage.STORAGE) requestStorage() else requestInstall()
        }
        val btnLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48))
        btnLp.topMargin = dp(28)
        gate.addView(gateButton, btnLp)

        root.addView(
            gate,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        return root
    }

    // ---------------------------------------------------------------- list adapter

    private inner class FileAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView as? Row) ?: Row(this@MainActivity)
            row.bind(items[position])
            return row
        }
    }

    private inner class Row(ctx: Context) : LinearLayout(ctx) {
        private val icon = ImageView(ctx)
        private val name = TextView(ctx)
        private val info = TextView(ctx)
        private val meta = TextView(ctx)
        private var boundKey: String? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))

            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            addView(icon, LayoutParams(dp(48), dp(48)))

            val texts = LinearLayout(ctx)
            texts.orientation = VERTICAL
            val lp = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.leftMargin = dp(14)
            addView(texts, lp)

            name.setTextColor(FG)
            name.textSize = 15f
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.MIDDLE
            texts.addView(name)

            info.setTextColor(AQUA)
            info.textSize = 13f
            info.maxLines = 1
            info.ellipsize = TextUtils.TruncateAt.END
            texts.addView(info)

            meta.setTextColor(GRAY)
            meta.textSize = 12f
            meta.maxLines = 1
            texts.addView(meta)
        }

        fun bind(e: Entry) {
            val f = e.file
            if (e.isUp) {
                boundKey = null
                name.text = ".."
                info.visibility = View.GONE
                meta.text = "Parent folder"
                icon.setImageResource(R.drawable.ic_folder)
                return
            }
            name.text = f.name
            val date = dateFormat.format(Date(f.lastModified()))
            if (f.isDirectory) {
                boundKey = null
                info.visibility = View.GONE
                meta.text = date
                icon.setImageResource(R.drawable.ic_folder)
                return
            }
            meta.text = Formatter.formatShortFileSize(context, f.length()) + " \u00B7 " + date
            val key = f.path + "|" + f.lastModified()
            boundKey = key
            val cached = apkCache.get(key)
            if (cached != null) {
                show(cached)
            } else {
                icon.setImageDrawable(packageManager.defaultActivityIcon)
                info.visibility = View.GONE
                pool.execute {
                    val result = loadApk(f)
                    apkCache.put(key, result)
                    runOnUiThread {
                        if (boundKey == key) show(result)
                    }
                }
            }
        }

        private fun show(a: ApkInfo) {
            if (a.icon != null) {
                icon.setImageBitmap(a.icon)
            } else {
                icon.setImageDrawable(packageManager.defaultActivityIcon)
            }
            val text = if (a.version.isNotEmpty()) a.label + " \u00B7 v" + a.version else a.label
            info.text = text
            info.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        }
    }
}
