package com.sitara.assistant.viewmodel

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.sitara.assistant.model.AppCommand
import com.sitara.assistant.service.AccessibilityHelperService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Executes phone commands: open/close apps, calls, SMS, WhatsApp,
 * volume, torch, WiFi, Bluetooth, prime contacts.
 * Results flow back via _commandResult → MainActivity → Gemini as text.
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _commandResult = MutableLiveData<String?>()
    val commandResult: LiveData<String?> = _commandResult

    // ---------- Prime contacts (JSON array in SharedPreferences) ----------

    data class PrimeContact(val name: String, val number: String)

    fun loadPrimeContacts(): List<PrimeContact> {
        val prefs = getPrefs()
        val json = prefs.getString("prime_contacts_json", null)
        val list = mutableListOf<PrimeContact>()
        if (json != null) {
            try {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(PrimeContact(o.optString("name"), o.optString("number")))
                }
            } catch (e: Exception) { /* corrupt → empty */ }
        } else {
            // Legacy migration: old single prime_name + prime_number keys
            val name = prefs.getString("prime_name", null)
            val number = prefs.getString("prime_number", null)
            if (!name.isNullOrBlank() && !number.isNullOrBlank()) {
                list.add(PrimeContact(name, number))
                savePrimeContacts(list)
            }
        }
        return list
    }

    fun savePrimeContacts(list: List<PrimeContact>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("name", it.name).put("number", it.number)) }
        getPrefs().edit().putString("prime_contacts_json", arr.toString()).apply()
    }

    private fun getPrefs() =
        getApplication<Application>().getSharedPreferences("sitara_prefs", Context.MODE_PRIVATE)

    // ---------- Command execution ----------

    fun execute(command: AppCommand) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = when (command.type) {
                AppCommand.OPEN_APP -> openApp(command.params["app_name"] ?: "")
                AppCommand.CLOSE_APP -> closeApp()
                AppCommand.CALL -> callNumber(command.params["name"] ?: "")
                AppCommand.SMS -> sendSms(command.params["name"] ?: "", command.params["message"] ?: "")
                AppCommand.WHATSAPP_MSG -> whatsappMessage(command.params["name"] ?: "", command.params["message"] ?: "")
                AppCommand.WHATSAPP_CALL -> whatsappCall(command.params["name"] ?: "")
                AppCommand.PRIME_CALL -> primeCall(command.params["index"]?.toIntOrNull() ?: 0)
                AppCommand.PRIME_MSG -> primeMsg(command.params["index"]?.toIntOrNull() ?: 0)
                AppCommand.VOLUME_UP -> volume(true)
                AppCommand.VOLUME_DOWN -> volume(false)
                AppCommand.FLASHLIGHT_ON -> torch(true)
                AppCommand.FLASHLIGHT_OFF -> torch(false)
                AppCommand.WIFI_ON -> toggleWifi(true)
                AppCommand.WIFI_OFF -> toggleWifi(false)
                AppCommand.BLUETOOTH_ON -> toggleBluetooth(true)
                AppCommand.BLUETOOTH_OFF -> toggleBluetooth(false)
                else -> "Unknown command"
            }
            _commandResult.postValue(result)
        }
    }

    fun clearResult() { _commandResult.value = null }

    // ---------- Implementations ----------

    private fun openApp(name: String): String {
        val ctx = getApplication<Application>()
        val pkg = APP_PACKAGES[name.lowercase().trim()]
            ?: findPackageByLabel(name)
            ?: return "$name nahi mila phone mein"
        return try {
            val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
                ?: return "$name open nahi ho paya"
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            "$name khol diya"
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    private fun findPackageByLabel(name: String): String? {
        val pm = getApplication<Application>().packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        return apps.firstOrNull {
            pm.getApplicationLabel(it).toString().equals(name, ignoreCase = true)
        }?.packageName
    }

    private fun closeApp(): String {
        val service = AccessibilityHelperService.instance
        return if (service != null) {
            service.closeCurrentApp()
            "App band kar diya"
        } else {
            "Accessibility service OFF hai — Settings mein enable karo"
        }
    }

    private fun callNumber(nameOrNumber: String): String {
        val number = if (nameOrNumber.all { it.isDigit() || it in "+-" })
            nameOrNumber else resolveContact(nameOrNumber) ?: return "$nameOrNumber contact mein nahi"
        return try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ContextCompat.startActivity(getApplication(), intent, null)
            "Calling $nameOrNumber"
        } catch (e: SecurityException) {
            "CALL_PHONE permission nahi hai"
        }
    }

    private fun sendSms(name: String, message: String): String {
        val number = resolveContact(name) ?: return "$name contact mein nahi"
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("smsto:$number"))
                .putExtra("sms_body", message)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(intent)
            "SMS khola $name ke liye"
        } catch (e: Exception) {
            "SMS error: ${e.message}"
        }
    }

    private fun whatsappMessage(name: String, message: String): String {
        val number = if (name.all { it.isDigit() || it in "+-" }) name
            else resolveContact(name) ?: return "$name contact mein nahi"
        val digits = number.filter { it.isDigit() }
        val url = "https://wa.me/$digits?text=${Uri.encode(message)}"
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(intent)
            "WhatsApp khola $name ke liye"
        } catch (e: Exception) {
            "WhatsApp installed nahi hai"
        }
    }

    private fun whatsappCall(name: String): String {
        val number = if (name.all { it.isDigit() || it in "+-" }) name
            else resolveContact(name) ?: return "$name contact mein nahi"
        val digits = number.filter { it.isDigit() }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://call/$digits"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(intent)
            "WhatsApp call $name"
        } catch (e: Exception) {
            "WhatsApp call fail: ${e.message}"
        }
    }

    private fun primeCall(index: Int): String {
        val contacts = loadPrimeContacts()
        val c = contacts.getOrNull(index) ?: return "Prime contact ${index + 1} save nahi"
        return callNumber(c.number)
    }

    private fun primeMsg(index: Int): String {
        val contacts = loadPrimeContacts()
        val c = contacts.getOrNull(index) ?: return "Prime contact ${index + 1} save nahi"
        return whatsappMessage(c.number, "Hi!")
    }

    private fun volume(up: Boolean): String {
        return try {
            val am = getApplication<Application>()
                .getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            if (up) {
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.ADJUST_RAISE, 0)
            } else {
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.ADJUST_LOWER, 0)
            }
            if (up) "Volume badha diya" else "Volume kam kar diya"
        } catch (e: Exception) { "Volume error" }
    }

    private fun torch(on: Boolean): String {
        return try {
            val cm = getApplication<Application>()
                .getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Flash nahi mila"
            cm.setTorchMode(cameraId, on)
            if (on) "Torch on" else "Torch off"
        } catch (e: Exception) { "Torch error: ${e.message}" }
    }

    private fun toggleWifi(on: Boolean): String {
        // Android 10+ cannot toggle WiFi directly — open settings panel
        return try {
            val ctx = getApplication<Application>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val intent = Intent(Settings.ACTION_WIFI_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                "WiFi settings khola — wahan toggle karo"
            } else {
                @Suppress("DEPRECATION")
                val am = ctx.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
                @Suppress("DEPRECATION")
                am.isWifiEnabled = on
                if (on) "WiFi on" else "WiFi off"
            }
        } catch (e: Exception) { "WiFi error: ${e.message}" }
    }

    private fun toggleBluetooth(on: Boolean): String {
        return try {
            val ctx = getApplication<Application>()
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            if (on) "Bluetooth settings khola (on karo)" else "Bluetooth settings khola (off karo)"
        } catch (e: Exception) { "Bluetooth error: ${e.message}" }
    }

    private fun resolveContact(name: String): String? {
        return try {
            val cr: ContentResolver = getApplication<Application>().contentResolver
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val proj = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            cr.query(uri, proj, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val n = cursor.getString(nameIdx) ?: continue
                    if (n.equals(name, ignoreCase = true) ||
                        n.lowercase().contains(name.lowercase())) {
                        return cursor.getString(numIdx)
                    }
                }
                null
            }
        } catch (e: SecurityException) {
            null
        }
    }

    // ---------- Call accept / reject ----------

    fun acceptCall(): String = try {
        val tm = getApplication<Application>()
            .getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            tm.acceptRingingCall()
            "Call accept kar liya"
        } else "Unsupported"
    } catch (e: Exception) { "Accept error: ${e.message}" }

    fun rejectCall(): String = try {
        val tm = getApplication<Application>()
            .getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        tm.endCall()
        "Call reject kar diya"
    } catch (e: Exception) { "Reject error: ${e.message}" }

    fun callEnded() {
        viewModelScope.launch { _commandResult.postValue(null) }
    }

    companion object {
        private const val TAG = "SitaraVM"

        private val APP_PACKAGES = mapOf(
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "instagram" to "com.instagram.android",
            "facebook" to "com.facebook.katana",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "spotify" to "com.spotify.music",
            "netflix" to "com.netflix.mediaclient",
            "twitter" to "com.twitter.android",
            "x" to "com.twitter.android",
            "telegram" to "org.telegram.messenger",
            "snapchat" to "com.snapchat.android",
            "settings" to "com.android.settings",
            "calculator" to "com.android.calculator2",
            "calendar" to "com.google.android.calendar",
            "clock" to "com.google.android.deskclock",
            "phone" to "com.android.dialer",
            "contacts" to "com.android.contacts",
            "play store" to "com.android.vending",
            "playstore" to "com.android.vending",
            "amazon" to "com.amazon.mShop.android.shopping",
            "flipkart" to "com.flipkart.android",
            "paytm" to "net.one97.paytm",
            "phonepe" to "com.phonepe.app",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "google pay" to "com.google.android.apps.nbu.paisa.user",
            "zoom" to "us.zoom.videomeetings",
            "meet" to "com.google.android.apps.tachyon",
            "teams" to "com.microsoft.teams",
            "tiktok" to "com.zhiliaoapp.musically",
            "discord" to "com.discord",
            "linkedin" to "com.linkedin.android"
        )
    }
}
