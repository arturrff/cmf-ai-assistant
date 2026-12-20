package com.example.cmfaia

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("cmf_ai", MODE_PRIVATE) }
    private lateinit var transcript: TextView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var sendButton: Button
    private val history = mutableListOf<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadHistory()
        buildUi()
        renderHistory()
        if (prefs.getString("api_key", "").isNullOrBlank()) {
            status.text = "Добавь бесплатный Gemini API-ключ в настройках."
        }
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 14)
            setBackgroundColor(0xFF101318.toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "CMF AI"
            textSize = 25f
            setTextColor(0xFFFFFFFF.toInt())
        }
        val settings = Button(this).apply {
            text = "Ключ"
            setOnClickListener { keyDialog() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(settings)
        status = TextView(this).apply {
            text = "Готов к работе"
            textSize = 12f
            setTextColor(0xFF9AA7B5.toInt())
            setPadding(0, 6, 0, 10)
        }
        transcript = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFEAF0F6.toInt())
            setPadding(12, 12, 12, 12)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply {
            addView(transcript)
            setBackgroundColor(0xFF1A2028.toInt())
        }
        input = EditText(this).apply {
            hint = "Напиши вопрос…"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9AA7B5.toInt())
            setSingleLine(false)
            minLines = 2
            maxLines = 4
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val voice = Button(this).apply {
            text = "🎙"
            contentDescription = "Голосовой ввод"
            setOnClickListener { startVoiceInput() }
        }
        sendButton = Button(this).apply {
            text = "Отправить"
            setOnClickListener { sendMessage() }
        }
        val clear = Button(this).apply {
            text = "Очистить"
            setOnClickListener {
                history.clear()
                saveHistory()
                renderHistory()
            }
        }
        actions.addView(voice)
        actions.addView(sendButton, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(clear)
        page.addView(header)
        page.addView(status)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(input)
        page.addView(actions)
        setContentView(page)
    }

    private fun keyDialog() {
        val field = EditText(this).apply {
            hint = "AIza…"
            setText(prefs.getString("api_key", ""))
            inputType =  textInputTypePassword()
        }
        AlertDialog.Builder(this)
            .setTitle("Gemini API key")
            .setMessage("Ключ хранится локально на телефоне. Не публикуй его.")
            .setView(field)
            .setPositiveButton("Сохранить") { _, _ ->
                prefs.edit().putString("api_key", field.text.toString().trim()).apply()
                status.text = "Ключ сохранён на этом телефоне."
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun textInputTypePassword(): Int =
        android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Скажи свой вопрос")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, 42)
        } catch (_: Exception) {
            status.text = "На телефоне нет доступного распознавания речи."
        }
    }

    @Deprecated("Android speech recognition activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK) {
            val words = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            if (!words.isNullOrEmpty()) input.setText(words[0])
        }
    }

    private fun sendMessage() {
        val prompt = input.text.toString().trim()
        if (prompt.isEmpty()) return
        val key = prefs.getString("api_key", "").orEmpty()
        if (key.isBlank()) {
            status.text = "Сначала нажми «Ключ» и добавь API-ключ."
            return
        }
        history.add("Ты" to prompt)
        renderHistory()
        input.setText("")
        sendButton.isEnabled = false
        status.text = "Отправляю запрос…"

        thread {
            try {
                val answer = askGemini(key, prompt)
                runOnUiThread {
                    history.add("Gemini" to answer)
                    saveHistory()
                    renderHistory()
                    status.text = "Готово"
                    sendButton.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Ошибка: ${e.message ?: "не удалось получить ответ"}"
                    sendButton.isEnabled = true
                }
            }
        }
    }

    private fun askGemini(key: String, prompt: String): String {
        val model = "gemini-3.5-flash-lite"
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=" +
                URLEncoder.encode(key, "UTF-8")
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        val recent = history.takeLast(12)
        val contents = JSONArray()
        for ((who, text) in recent) {
            contents.put(JSONObject()
                .put("role", if (who == "Gemini") "model" else "user")
                .put("parts", JSONArray().put(JSONObject().put("text", text))))
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts",
                JSONArray().put(JSONObject().put("text", "Отвечай по-русски, ясно и дружелюбно. Ты голосовой помощник для умных часов."))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("maxOutputTokens", 700))
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val raw = stream.bufferedReader().use { it.readText() }
        conn.disconnect()
        if (code !in 200..299) {
            val message = try { JSONObject(raw).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
            throw IllegalStateException(message ?: "HTTP $code")
        }
        val json = JSONObject(raw)
        return json.getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    }

    private fun renderHistory() {
        transcript.text = if (history.isEmpty()) {
            "Привет! Я CMF AI Assistant.\n\nНапиши сообщение или нажми 🎙 для голосового ввода."
        } else history.joinToString("\n\n") { (who, text) -> "$who:\n$text" }
    }

    private fun saveHistory() {
        val array = JSONArray()
        history.takeLast(60).forEach { (who, text) ->
            array.put(JSONObject().put("who", who).put("text", text))
        }
        prefs.edit().putString("history", array.toString()).apply()
    }

    private fun loadHistory() {
        try {
            val array = JSONArray(prefs.getString("history", "[]"))
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                history.add(item.getString("who") to item.getString("text"))
            }
        } catch (_: Exception) { history.clear() }
    }
}
