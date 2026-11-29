package com.autonomous.ai

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.TelephonyManager
import com.autonomous.ai.service.ImmortalBackgroundEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ProAutonomousApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SelfHealingGuardEngine.installGlobalCrashShield(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            System.gc()
        }
    }
}

object SelfHealingGuardEngine {
    val isCallPaused = MutableStateFlow(false)
    val killsCount = MutableStateFlow(0)
    val matchesCount = MutableStateFlow(0)
    val booyahsCount = MutableStateFlow(0)
    val activeDirective = MutableStateFlow("ALL_34_RULES_ACTIVE")
    val activeForegroundApp = MutableStateFlow("")

    fun installGlobalCrashShield(context: Context) {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val revive = Intent(context, ImmortalBackgroundEngine::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(revive)
                } else {
                    context.startService(revive)
                }
            } catch (_: Throwable) { }
            if (thread.name != "main") return@setDefaultUncaughtExceptionHandler
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    fun checkPhoneCallState(context: Context) {
        try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            @Suppress("DEPRECATION")
            val state = tm?.callState ?: TelephonyManager.CALL_STATE_IDLE
            isCallPaused.value = state != TelephonyManager.CALL_STATE_IDLE
        } catch (_: Throwable) { }
    }
}

object CloudSuperBrainEngine {
    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }

    fun getApiKey(context: Context): String {
        return try {
            context.getSharedPreferences("pro_ai_prefs", Context.MODE_PRIVATE)
                .getString("gemini_api_key", "")?.trim() ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    fun saveApiKey(context: Context, key: String) {
        try {
            context.getSharedPreferences("pro_ai_prefs", Context.MODE_PRIVATE)
                .edit().putString("gemini_api_key", key.trim()).apply()
        } catch (_: Throwable) { }
    }

    suspend fun interpretCommandOnline(context: Context, userCommand: String): String = withContext(Dispatchers.IO) {
        val key = getApiKey(context)
        if (key.isEmpty() || !isOnline(context) || userCommand.isBlank()) return@withContext "ALL_34_RULES_ACTIVE"
        try {
            val prompt = "User command for Battle Royale AI: '$userCommand'. Classify priority into one tag: ONLY_SHOOT, HIGH_KILL_RUSH, SURVIVAL_ZONE, or ALL_34_RULES_ACTIVE. Reply ONLY with the tag."
            val response = callGemini(key, prompt)
            if (response.isNotBlank()) {
                SelfHealingGuardEngine.activeDirective.value = response.trim()
                response.trim()
            } else "ALL_34_RULES_ACTIVE"
        } catch (_: Throwable) {
            "ALL_34_RULES_ACTIVE"
        }
    }

    suspend fun generateSmartChatReply(context: Context, senderName: String, messageHistory: String): String = withContext(Dispatchers.IO) {
        val key = getApiKey(context)
        if (key.isEmpty() || !isOnline(context)) return@withContext ""
        try {
            val prompt = "You are replying on WhatsApp/Instagram on behalf of the user. Sender: '$senderName'. Recent messages: '$messageHistory'. Write a natural, friendly, short human-like reply in the exact same language/tone (Hindi/Hinglish/English). Output ONLY the reply text."
            callGemini(key, prompt)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun callGemini(apiKey: String, prompt: String): String {
        val url = "https://googleapis.com"
        val jsonBody = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().apply {
                    put("text", prompt)
                }))
            }))
        }.toString()

        val req = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return ""
            val bodyStr = res.body?.string() ?: return ""
            val root = JSONObject(bodyStr)
            return root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .trim()
        }
    }
}
