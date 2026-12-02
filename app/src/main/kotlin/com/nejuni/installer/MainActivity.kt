package com.nejuni.installer

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream

// Gruvbox dark
private val BG_H = 0xFF1D2021.toInt()
private val BG = 0xFF282828.toInt()
private val BG1 = 0xFF3C3836.toInt()
private val FG = 0xFFEBDBB2.toInt()
private val YELLOW = 0xFFFABD2F.toInt()
private val GRAY = 0xFF928374.toInt()

class MainActivity : Activity() {

    private val items = ArrayList<File?>() // null = parent folder row

    @Suppress("DEPRECATION")
    private val rootDir: File = Environment.getExternalStorageDirectory()
    private var currentDir: File = rootDir

    private var installStage = false
    private var askedStorage = false
    private var askedInstall = false

    private lateinit var list: ListView
    private lateinit var pathView: TextView
    private lateinit var gate: LinearLayout
    private lateinit var gateText: TextView
    private lateinit var gateButton: Button
    private lateinit var browser: LinearLayout

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = position
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val tv = (convertView as? TextView) ?: TextView(this@MainActivity).apply {
                textSize = 16f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            val f = items[position]
            when {
                f == null -> {
                    tv.text = ".."
                    tv.setTextColor(GRAY)
                }
                f.isDirectory -> {
                    tv.text = f.name + "/"
                    tv.setTextColor(YELLOW)
                }
                else -> {
                    tv.text = f.name
                    tv.setTextColor(FG)
                }
            }
            return tv
        }
    }

    // ------------------------------------------------------------ lifecycle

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

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        val parent = currentDir.parentFile
        if (browser.visibility == View.VISIBLE && currentDir.path != rootDir.path && parent != null) {
            currentDir = parent
            load(true)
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

    // ------------------------------------------------------------ permissions

    private fun hasStorage(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    private fun canInstall(): Boolean = packageManager.canRequestPackageInstalls()

    private fun requestStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            val perm = Manifest.permission.READ_EXTERNAL_STORAGE
            if (askedStorage && !shouldShowRequestPermissionRationale(perm)) {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            } else {
                requestPermissions(arrayOf(perm), 1)
            }
        }
    }

    private fun requestInstall() {
        startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
    }

    /** storage permission -> install permission -> file list */
    private fun refresh() {
        when {
            !hasStorage() -> {
                showGate(false)
                if (!askedStorage) {
                    requestStorage()
                    askedStorage = true
                }
            }
            !canInstall() -> {
                showGate(true)
                if (!askedInstall) {
                    askedInstall = true
                    requestInstall()
                }
            }
            else -> {
                gate.visibility = View.GONE
                browser.visibility = View.VISIBLE
                if (!currentDir.isDirectory) currentDir = rootDir
                load(false)
            }
        }
    }

    private fun showGate(install: Boolean) {
        installStage = install
        gateText.text = if (install) "Allow Installer to install apps" else "Allow Installer to access storage"
        gateButton.text = "Allow"
        browser.visibility = View.GONE
        gate.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------ files

    private fun load(resetScroll: Boolean) {
        val all = (currentDir.listFiles() ?: emptyArray<File>()).filter {
            !it.name.startsWith(".") && (it.isDirectory || it.name.endsWith(".apk", ignoreCase = true))
        }
        items.clear()
        if (currentDir.path != rootDir.path && currentDir.parentFile != null) items.add(null)
        items.addAll(all.filter { it.isDirectory }.sortedByDescending { it.lastModified() })
        items.addAll(all.filter { !it.isDirectory }.sortedByDescending { it.lastModified() })
        pathView.text = currentDir.path
        adapter.notifyDataSetChanged()
        if (resetScroll) list.setSelection(0)
    }

    private fun install(file: File) {
        if (!canInstall()) {
            refresh()
            return
        }
        Thread {
            var sessionId = -1
            val installer = packageManager.packageInstaller
            try {
                sessionId = installer.createSession(
                    PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                )
                installer.openSession(sessionId).use { session ->
                    FileInputStream(file).use { input ->
                        session.openWrite("base.apk", 0, file.length()).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                    var flags = PendingIntent.FLAG_UPDATE_CURRENT
                    if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
                    val pending = PendingIntent.getBroadcast(
                        this, sessionId, Intent(this, InstallReceiver::class.java), flags
                    )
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
        }.start()
    }

    // ------------------------------------------------------------ UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    @Suppress("DEPRECATION")
    private fun buildUi(): View {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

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

        browser = LinearLayout(this)
        browser.orientation = LinearLayout.VERTICAL
        browser.setBackgroundColor(BG)

        pathView = TextView(this)
        pathView.setTextColor(YELLOW)
        pathView.textSize = 14f
        pathView.maxLines = 1
        pathView.ellipsize = TextUtils.TruncateAt.START
        pathView.setBackgroundColor(BG_H)
        pathView.setPadding(dp(16), dp(14), dp(16), dp(14))
        browser.addView(pathView, LinearLayout.LayoutParams(match, wrap))

        list = ListView(this)
        list.divider = ColorDrawable(BG1)
        list.dividerHeight = 1
        list.selector = ColorDrawable(0x33FABD2F)
        list.cacheColorHint = Color.TRANSPARENT
        list.overScrollMode = View.OVER_SCROLL_NEVER
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val f = items[position]
            if (f == null) {
                currentDir.parentFile?.let {
                    currentDir = it
                    load(true)
                }
            } else if (f.isDirectory) {
                currentDir = f
                load(true)
            } else {
                install(f)
            }
        }
        browser.addView(list, LinearLayout.LayoutParams(match, 0, 1f))
        root.addView(browser, FrameLayout.LayoutParams(match, match))

        gate = LinearLayout(this)
        gate.orientation = LinearLayout.VERTICAL
        gate.gravity = Gravity.CENTER
        gate.setBackgroundColor(BG)
        gate.setPadding(dp(32), dp(32), dp(32), dp(32))
        gate.visibility = View.GONE

        gateText = TextView(this)
        gateText.setTextColor(FG)
        gateText.textSize = 18f
        gateText.gravity = Gravity.CENTER
        gate.addView(gateText)

        gateButton = Button(this)
        gateButton.isAllCaps = false
        gateButton.setTextColor(BG)
        gateButton.setBackgroundColor(YELLOW)
        gateButton.setOnClickListener {
            if (installStage) requestInstall() else requestStorage()
        }
        val lp = LinearLayout.LayoutParams(wrap, dp(48))
        lp.topMargin = dp(24)
        gate.addView(gateButton, lp)
        root.addView(gate, FrameLayout.LayoutParams(match, match))

        return root
    }
}
