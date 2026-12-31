package com.v2ray.ang.ui.mobile

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MayaConfig
import com.v2ray.ang.handler.MayaConfigFile
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager

class MayaActivity : ComponentActivity() {

    private lateinit var lockBox: CheckBox
    private lateinit var noteInput: EditText
    private lateinit var daysInput: EditText

    private val saveFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) export(uri) }

    private val openFile = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) import(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        lockBox = CheckBox(this).apply {
            text = "Lock (hide Host/SNI and server)"
            isChecked = true
        }
        noteInput = EditText(this).apply { hint = "Note (optional)" }
        daysInput = EditText(this).apply {
            hint = "Expires after how many days (optional, locked only)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val exportButton = Button(this).apply {
            text = "Export selected profile"
            setOnClickListener {
                if (exportableProfile() != null) saveFile.launch("config${MayaConfigFile.EXTENSION}")
            }
        }
        val importButton = Button(this).apply {
            text = "Import .maya file"
            setOnClickListener { openFile.launch(arrayOf("*/*")) }
        }
        val title = TextView(this).apply {
            text = "Maya Files"
            textSize = 24f
        }
        listOf(title, lockBox, noteInput, daysInput, exportButton, importButton)
            .forEach { layout.addView(it) }

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(layout)
        })
    }

    private fun exportableProfile() = MmkvManager.getSelectServer()
        ?.let { MmkvManager.decodeServerConfig(it) }
        .let { profile ->
            val unsupported = listOf(
                EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND,
                EConfigType.POLICYGROUP, EConfigType.PROXYCHAIN
            )
            when {
                profile == null -> null.also { show("Select a profile first") }
                profile.locked == true -> null.also { show("Locked profiles can't be exported") }
                profile.configType in unsupported -> null.also { show("This profile type isn't supported") }
                else -> profile
            }
        }

    private fun export(uri: Uri) {
        val profile = exportableProfile() ?: return
        val locked = lockBox.isChecked
        val days = daysInput.text.toString().toLongOrNull() ?: 0L
        val expiresAt =
            if (locked && days > 0) System.currentTimeMillis() + days * 86_400_000L else 0L

        runCatching {
            val clean = profile.copy(
                subscriptionId = "", description = null,
                locked = null, expiresAt = null, lockNote = null
            )
            val config = MayaConfig(clean, locked, noteInput.text.toString(), expiresAt)
            val bytes = MayaConfigFile.encrypt(config, BuildConfig.MAYA_KEY)
            contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        }.onSuccess { show("Exported") }
            .onFailure { show("Export failed") }
    }

    private fun import(uri: Uri) {
        runCatching {
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val config = MayaConfigFile.decrypt(bytes, BuildConfig.MAYA_KEY)
                ?: return show("Not a valid .maya file")
            if (config.isExpired()) return show("This config has expired")

            val profile = config.profile.copy(
                subscriptionId = "",
                addedTime = System.currentTimeMillis(),
                locked = config.locked,
                expiresAt = config.expiresAt,
                lockNote = config.note
            )
            profile.description = AngConfigManager.generateDescription(profile)
            MmkvManager.setSelectServer(MmkvManager.encodeServerConfig("", profile))
            SettingsChangeManager.makeSetupGroupTab()

            AlertDialog.Builder(this)
                .setTitle("Imported: ${profile.remarks}")
                .setMessage(profile.lockNote.orEmpty())
                .setPositiveButton("OK") { _, _ -> finish() }
                .show()
        }.onFailure { show("Import failed") }
    }

    private fun show(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
