package com.faceguidecamera.app.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

data class InstalledAiApp(
    val displayName: String,
    val packageName: String
)

data class AiDescriptionResult(
    val success: Boolean,
    val descriptionThai: String,
    val errorThai: String? = null
)

/**
 * Zero-developer-cost Hybrid AI Photo Describer for blind users:
 * 1. Method 1 (Default, 100% free for everyone): Copies a carefully crafted Thai accessibility
 *    prompt to clipboard and shares the photo directly to free AI apps installed on the phone
 *    (Gemini, Be My Eyes, ChatGPT, Lookout, Copilot, Claude, or any app via Android Chooser).
 * 2. Method 2 (Optional BYOK): If the user enters their own free Google AI Studio (Gemini) API key
 *    in Settings, calls Gemini directly and speaks the detailed Thai photo description inside the app!
 */
object AiImageDescriber {

    const val BLIND_FRIENDLY_PROMPT =
        "ช่วยอธิบายรูปนี้ให้คนตาบอดฟังอย่างละเอียดเป็นภาษาไทย บอกด้วยว่าในรูปมีอะไรบ้าง มุมกล้อง แสงสี สีหน้าหรือองค์ประกอบภาพดูดีไหม มีจุดไหนเอียงหรือควรปรับแก้ก่อนนำไปใช้งานจริงหรือไม่ ตอบเป็นภาษาพูดธรรมชาติเข้าใจง่ายไม่ต้องใส่เครื่องหมายดอกจัน"

    private val KNOWN_AI_APPS = listOf(
        InstalledAiApp("Google Gemini", "com.google.android.apps.bard"),
        InstalledAiApp("Be My Eyes (Be My AI)", "com.bemyeyes.bemyeyes"),
        InstalledAiApp("ChatGPT", "com.openai.chatgpt"),
        InstalledAiApp("Lookout by Google", "com.google.android.apps.accessibility.reveal"),
        InstalledAiApp("Microsoft Copilot", "com.microsoft.copilot"),
        InstalledAiApp("Claude", "com.anthropic.claude")
    )

    fun copyPromptToClipboard(context: Context) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText("คำสั่งให้ AI อธิบายรูป", BLIND_FRIENDLY_PROMPT))
        } catch (_: Throwable) {
        }
    }

    fun findInstalledAiApps(context: Context): List<InstalledAiApp> {
        val pm = context.packageManager
        return KNOWN_AI_APPS.filter { app ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(app.packageName, 0)
                }
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun buildShareToAiIntent(
        context: Context,
        photoUri: Uri,
        targetPackage: String? = null
    ): Intent {
        copyPromptToClipboard(context)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, photoUri)
            putExtra(Intent.EXTRA_TEXT, BLIND_FRIENDLY_PROMPT)
            clipData = ClipData.newRawUri("photo", photoUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
        }
        return if (!targetPackage.isNullOrBlank()) {
            sendIntent
        } else {
            Intent.createChooser(sendIntent, "เลือกแอป AI เพื่ออธิบายรูปนี้ (คัดลอกคำสั่งไว้แล้ว)")
        }
    }

    /**
     * Calls Google Gemini API using the user's OWN free Google AI Studio API key (never developer tokens!).
     */
    suspend fun describeWithUserGeminiKey(
        context: Context,
        photoUri: Uri,
        apiKey: String
    ): AiDescriptionResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext AiDescriptionResult(
                success = false,
                descriptionThai = "",
                errorThai = "ยังไม่ได้ใส่คีย์ Gemini API ในหน้าตั้งค่า"
            )
        }

        val jpegBase64 = encodeResizedJpegBase64(context, photoUri, maxDim = 1024)
            ?: return@withContext AiDescriptionResult(
                success = false,
                descriptionThai = "",
                errorThai = "ไม่สามารถอ่านไฟล์รูปนี้ได้"
            )

        val modelsToTry = listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash")
        var lastError = "ไม่สามารถเชื่อมต่อ Gemini AI ได้ กรุณาตรวจสอบอินเทอร์เน็ต"

        for (model in modelsToTry) {
            val result = callGeminiModel(model, cleanKey, jpegBase64)
            if (result.success) {
                return@withContext result
            }
            val err = result.errorThai.orEmpty()
            lastError = err
            // If invalid API key or quota reached, don't retry other models
            if (err.contains("คีย์ไม่ถูกต้อง") || err.contains("เกินโควตา")) {
                return@withContext result
            }
        }

        AiDescriptionResult(success = false, descriptionThai = "", errorThai = lastError)
    }

    private fun callGeminiModel(
        modelName: String,
        apiKey: String,
        jpegBase64: String
    ): AiDescriptionResult {
        var conn: HttpURLConnection? = null
        return try {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey"
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", BLIND_FRIENDLY_PROMPT))
                                .put(
                                    JSONObject().put(
                                        "inline_data",
                                        JSONObject()
                                            .put("mime_type", "image/jpeg")
                                            .put("data", jpegBase64)
                                    )
                                )
                        )
                    )
                )
            }

            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code in 200..299) {
                val cleanText = extractPlainThaiText(body)
                if (cleanText.isNotEmpty()) {
                    AiDescriptionResult(success = true, descriptionThai = cleanText)
                } else {
                    AiDescriptionResult(false, "", "AI ไม่ได้ส่งคำอธิบายกลับมา ลองส่งไปถามแอป AI อื่นแทนได้ครับ")
                }
            } else {
                val friendlyError = when (code) {
                    400, 401, 403 -> "คีย์ไม่ถูกต้องหรือยังไม่ได้เปิดใช้งาน กรุณาตรวจสอบคีย์ในหน้าตั้งค่า หรือใช้ปุ่มส่งให้แอป AI ฟรีแทนได้ครับ"
                    429 -> "ใช้งานเกินโควตาฟรีชั่วคราว กรุณารอสักครู่ หรือใช้ปุ่มส่งให้แอป AI อื่นแทนได้ครับ"
                    else -> "ระบบ AI ไม่พร้อมใช้งานชั่วคราว (รหัส $code)"
                }
                AiDescriptionResult(false, "", friendlyError)
            }
        } catch (_: Throwable) {
            AiDescriptionResult(
                success = false,
                descriptionThai = "",
                errorThai = "ไม่สามารถเชื่อมต่ออินเทอร์เน็ตได้ กรุณาตรวจสอบการเชื่อมต่อแล้วลองใหม่"
            )
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Parses Gemini JSON response and strips markdown formatting symbols so TalkBack & TTS read smoothly.
     */
    fun extractPlainThaiText(responseJson: String): String {
        return try {
            val root = JSONObject(responseJson)
            val candidates = root.optJSONArray("candidates") ?: return ""
            if (candidates.length() == 0) return ""
            val content = candidates.getJSONObject(0).optJSONObject("content") ?: return ""
            val parts = content.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val text = parts.getJSONObject(i).optString("text", "")
                if (text.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(text)
                }
            }
            sanitizeForSpeech(sb.toString())
        } catch (_: Throwable) {
            ""
        }
    }

    fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("[*#`_]+"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private fun encodeResizedJpegBase64(context: Context, uri: Uri, maxDim: Int): String? {
        var bmp: Bitmap? = null
        return try {
            bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = max(info.size.width, info.size.height)
                    if (longest > maxDim && longest > 0) {
                        val scale = maxDim.toFloat() / longest
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                var sample = 1
                while (max(opts.outWidth / sample, opts.outHeight / sample) > maxDim) sample *= 2
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
            } ?: return null

            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        } catch (_: Throwable) {
            null
        } finally {
            if (bmp != null && !bmp.isRecycled) bmp.recycle()
        }
    }
}
