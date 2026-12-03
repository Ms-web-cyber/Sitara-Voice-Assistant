package com.sitara.assistant.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sitara.assistant.R
import com.sitara.assistant.service.AccessibilityHelperService
import com.sitara.assistant.viewmodel.MainViewModel

/**
 * All settings: provider + API keys (Gemini / OpenAI), user name, model,
 * voice, prime contacts, accessibility status. Save → "Restart app to apply".
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var providerSpinner: Spinner
    private lateinit var apiInput: EditText
    private lateinit var openaiKeyInput: EditText
    private lateinit var openaiModelSpinner: Spinner
    private lateinit var openaiVoiceSpinner: Spinner
    private lateinit var nameInput: EditText
    private lateinit var modelSpinner: Spinner
    private lateinit var voiceSpinner: Spinner
    private lateinit var accessibilityStatus: TextView
    private lateinit var primeRecycler: RecyclerView
    private lateinit var primeAdapter: PrimeContactAdapter

    private val viewModel: MainViewModel by lazy {
        androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        providerSpinner = findViewById(R.id.providerSpinner)
        apiInput = findViewById(R.id.apiKeyInput)
        openaiKeyInput = findViewById(R.id.openaiKeyInput)
        openaiModelSpinner = findViewById(R.id.openaiModelSpinner)
        openaiVoiceSpinner = findViewById(R.id.openaiVoiceSpinner)
        nameInput = findViewById(R.id.nameInput)
        modelSpinner = findViewById(R.id.modelSpinner)
        voiceSpinner = findViewById(R.id.voiceSpinner)
        accessibilityStatus = findViewById(R.id.accessibilityStatus)
        primeRecycler = findViewById(R.id.primeRecycler)

        findViewById<ImageButton>(R.id.backBtn).setOnClickListener { finish() }

        setupSpinners()
        setupPrimeContacts()
        loadPrefs()

        accessibilityStatus.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.saveButton).setOnClickListener {
            savePrefs()
            Toast.makeText(this, "Restart app to apply changes", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        updateAccessibilityStatus()
    }

    private fun setupSpinners() {
        providerSpinner.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "Gemini Live (Google)",
                "OpenAI Realtime"
            ))
        openaiModelSpinner.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "gpt-4o-realtime-preview",
                "gpt-4o-realtime-mini",
                "gpt-realtime"
            ))
        openaiVoiceSpinner.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "alloy", "echo", "shimmer", "coral", "sage", "verse"
            ))
        modelSpinner.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "Native Audio (Human Voice)",
                "Flash Live (Fast)",
                "Pro Audio Dialog"
            ))
        voiceSpinner.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "Aoede (Female)", "Charon (Male)", "Kore (Female)", "Fenrir (Male)",
                "Puck (Male)", "Leda (Female)", "Orus (Male)", "Zephyr (Female)"
            ))
    }

    private fun setupPrimeContacts() {
        primeAdapter = PrimeContactAdapter(
            contacts = viewModel.loadPrimeContacts().toMutableList(),
            onDelete = { contact ->
                val list = primeAdapter.contacts.toMutableList().also { it.remove(contact) }
                viewModel.savePrimeContacts(list)
                primeAdapter.update(list)
            }
        )
        primeRecycler.layoutManager = LinearLayoutManager(this)
        primeRecycler.adapter = primeAdapter

        findViewById<Button>(R.id.addPrimeButton).setOnClickListener {
            showAddPrimeDialog()
        }
    }

    private fun showAddPrimeDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_add_prime_contact, null)
        val nameEdit = view.findViewById<EditText>(R.id.dialogNameInput)
        val numberEdit = view.findViewById<EditText>(R.id.dialogNumberInput)

        AlertDialog.Builder(this)
            .setTitle("Add Prime Contact")
            .setView(view)
            .setPositiveButton("ADD") { _, _ ->
                val name = nameEdit.text.toString().trim()
                val number = numberEdit.text.toString().trim()
                if (name.isEmpty() || number.isEmpty()) {
                    Toast.makeText(this, "Name + number dono bharo", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val list = primeAdapter.contacts.toMutableList().apply {
                    add(MainViewModel.PrimeContact(name, number))
                }
                viewModel.savePrimeContacts(list)
                primeAdapter.update(list)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadPrefs() {
        val prefs = getSharedPreferences("sitara_prefs", Context.MODE_PRIVATE)

        // Provider: "gemini" (default) or "openai"
        providerSpinner.setSelection(if (prefs.getString("provider", "gemini") == "openai") 1 else 0)

        apiInput.setText(prefs.getString("api_key", ""))
        openaiKeyInput.setText(prefs.getString("openai_api_key", ""))
        nameInput.setText(prefs.getString("user_name", ""))

        val openaiModels = listOf(
            "gpt-4o-realtime-preview", "gpt-4o-realtime-mini", "gpt-realtime")
        val openaiModel = prefs.getString("openai_model", openaiModels[0]) ?: openaiModels[0]
        openaiModelSpinner.setSelection(openaiModels.indexOf(openaiModel).coerceAtLeast(0))

        val openaiVoices = listOf("alloy", "echo", "shimmer", "coral", "sage", "verse")
        val openaiVoice = prefs.getString("openai_voice", "alloy") ?: "alloy"
        openaiVoiceSpinner.setSelection(openaiVoices.indexOf(openaiVoice).coerceAtLeast(0))

        val model = prefs.getString("gemini_model", "native") ?: "native"
        modelSpinner.setSelection(when (model) {
            "flash" -> 1
            "pro" -> 2
            else -> 0
        })

        val voice = prefs.getString("gemini_voice", "Aoede") ?: "Aoede"
        val voices = listOf("Aoede", "Charon", "Kore", "Fenrir", "Puck", "Leda", "Orus", "Zephyr")
        voiceSpinner.setSelection(voices.indexOf(voice).coerceAtLeast(0))

    }

    private fun savePrefs() {
        val prefs = getSharedPreferences("sitara_prefs", Context.MODE_PRIVATE)
        val provider = if (providerSpinner.selectedItemPosition == 1) "openai" else "gemini"
        val openaiModels = listOf(
            "gpt-4o-realtime-preview", "gpt-4o-realtime-mini", "gpt-realtime")
        val openaiVoices = listOf("alloy", "echo", "shimmer", "coral", "sage", "verse")
        val model = when (modelSpinner.selectedItemPosition) {
            1 -> "flash"
            2 -> "pro"
            else -> "native"
        }
        val voices = listOf("Aoede", "Charon", "Kore", "Fenrir", "Puck", "Leda", "Orus", "Zephyr")
        prefs.edit()
            .putString("provider", provider)
            .putString("api_key", apiInput.text.toString().trim())
            .putString("openai_api_key", openaiKeyInput.text.toString().trim())
            .putString("openai_model", openaiModels[openaiModelSpinner.selectedItemPosition])
            .putString("openai_voice", openaiVoices[openaiVoiceSpinner.selectedItemPosition])
            .putString("user_name", nameInput.text.toString().trim())
            .putString("gemini_model", model)
            .putString("gemini_voice", voices[voiceSpinner.selectedItemPosition])
            .apply()
    }

    private fun updateAccessibilityStatus() {
        if (AccessibilityHelperService.isEnabled(this)) {
            accessibilityStatus.text = "Accessibility: ENABLED ✅ (tap to open settings)"
            accessibilityStatus.setTextColor(getColor(R.color.success))
        } else {
            accessibilityStatus.text = "Accessibility: OFF ❌ (tap to enable)"
            accessibilityStatus.setTextColor(getColor(R.color.danger))
        }
    }

}

// ---------------- Prime contact list ----------------

class PrimeContactAdapter(
    val contacts: MutableList<MainViewModel.PrimeContact>,
    private val onDelete: (MainViewModel.PrimeContact) -> Unit
) : RecyclerView.Adapter<PrimeContactAdapter.VH>() {

    inner class VH(view: android.view.View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.primeItemName)
        val number: TextView = view.findViewById(R.id.primeItemNumber)
        val delete: ImageButton = view.findViewById(R.id.primeItemDelete)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val v = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_prime_contact, parent, false)
        return VH(v)
    }

    override fun getItemCount() = contacts.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val c = contacts[position]
        holder.name.text = c.name
        holder.number.text = c.number
        holder.delete.setOnClickListener { onDelete(c) }
    }

    fun update(list: List<MainViewModel.PrimeContact>) {
        contacts.clear()
        contacts.addAll(list)
        notifyDataSetChanged()
    }
}
