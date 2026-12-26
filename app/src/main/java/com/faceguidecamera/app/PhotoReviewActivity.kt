package com.faceguidecamera.app

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import com.faceguidecamera.app.audio.GuidanceAudioEngine
import com.faceguidecamera.app.audio.VoiceClip
import com.faceguidecamera.app.databinding.ActivityPhotoReviewBinding
import com.faceguidecamera.app.review.AiImageDescriber
import com.faceguidecamera.app.review.PhotoQualityStore
import com.faceguidecamera.app.settings.AppSettings
import kotlinx.coroutines.launch

data class CapturedPhotoItem(
    val uri: Uri,
    val displayName: String,
    val dateAddedSec: Long
)

class PhotoReviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoReviewBinding
    private lateinit var settings: AppSettings
    private lateinit var audioEngine: GuidanceAudioEngine
    private lateinit var qualityStore: PhotoQualityStore

    private val photos = mutableListOf<CapturedPhotoItem>()
    private var currentIndex = 0
    private var pendingDeleteItem: CapturedPhotoItem? = null
    private var confirmDialog: AlertDialog? = null

    private val deletePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pendingDeleteItem?.let { qualityStore.remove(it.displayName) }
            pendingDeleteItem = null
            audioEngine.announceClip(VoiceClip.REVIEW_DELETED, playTone = true)
            loadPhotos(announceFirst = false)
        } else {
            pendingDeleteItem = null
            audioEngine.announceAction("ยกเลิกการลบรูปภาพ", playTone = true)
        }
    }

    private var firstLoadDone = false

    private val pickGalleryPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            openEditorWithGalleryUri(uri)
        }
    }

    private val fallbackGalleryPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            openEditorWithGalleryUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = ""
        binding = ActivityPhotoReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setAccessibilityPaneTitle(window.decorView, "")

        settings = AppSettings(this)
        audioEngine = GuidanceAudioEngine(this, settings)
        qualityStore = PhotoQualityStore(this)

        setupControls()
        loadPhotos(announceFirst = true)
        firstLoadDone = true
    }

    override fun onResume() {
        super.onResume()
        if (firstLoadDone) {
            loadPhotos(announceFirst = false)
        }
    }

    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent?): Boolean {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return true
        }
        return super.dispatchPopulateAccessibilityEvent(event)
    }

    override fun onPause() {
        audioEngine.stopSpeechNow()
        super.onPause()
    }

    override fun onDestroy() {
        confirmDialog?.dismiss()
        audioEngine.release()
        super.onDestroy()
    }

    private fun setupControls() {
        binding.reviewControls.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onRequestSendAccessibilityEvent(
                host: ViewGroup,
                child: View,
                event: AccessibilityEvent
            ): Boolean {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED ||
                    event.eventType == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER
                ) {
                    audioEngine.stopSpeechNow()
                }
                return super.onRequestSendAccessibilityEvent(host, child, event)
            }
        }
        binding.btnPrevPhoto.setOnClickListener { showPreviousPhoto() }
        binding.btnNextPhoto.setOnClickListener { showNextPhoto() }
        binding.btnReadQuality.setOnClickListener { speakCurrentPhotoReport() }
        binding.btnEditPhoto.setOnClickListener { openEditorForCurrentPhoto() }
        binding.btnDescribeWithAi.setOnClickListener { triggerAiPhotoDescription() }
        binding.btnPickGallery.setOnClickListener { openGalleryPickerForEditor() }
        binding.btnSharePhoto.setOnClickListener { shareCurrentPhoto() }
        binding.btnDeletePhoto.setOnClickListener { confirmDeleteCurrentPhoto() }
        binding.btnReviewBack.setOnClickListener { finish() }
    }

    private fun loadPhotos(announceFirst: Boolean) {
        photos.clear()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED
        )
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("FaceGuide_%")
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        try {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: continue
                    val date = cursor.getLong(dateCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    photos.add(CapturedPhotoItem(uri, name, date))
                }
            }
        } catch (_: Throwable) {
        }

        if (photos.isEmpty()) {
            currentIndex = 0
            renderEmptyState(announceFirst)
        } else {
            currentIndex = currentIndex.coerceIn(0, photos.lastIndex)
            renderCurrentPhoto(announce = announceFirst)
        }
    }

    private fun renderEmptyState(announce: Boolean) {
        binding.ivPhotoPreview.setImageDrawable(null)
        binding.tvPhotoCounter.text = getString(R.string.review_empty_title)
        binding.tvQualitySummary.text = getString(R.string.review_empty_desc)
        binding.btnPrevPhoto.isEnabled = false
        binding.btnNextPhoto.isEnabled = false
        binding.btnReadQuality.isEnabled = false
        binding.btnEditPhoto.isEnabled = false
        binding.btnDescribeWithAi.isEnabled = false
        binding.btnSharePhoto.isEnabled = false
        binding.btnDeletePhoto.isEnabled = false
        binding.ivPhotoPreview.visibility = View.INVISIBLE
        if (announce) {
            audioEngine.announceClip(VoiceClip.REVIEW_EMPTY, playTone = true)
        }
    }

    private fun renderCurrentPhoto(announce: Boolean) {
        val item = photos.getOrNull(currentIndex) ?: return
        binding.ivPhotoPreview.visibility = View.VISIBLE
        binding.ivPhotoPreview.setImageURI(null)
        binding.ivPhotoPreview.setImageURI(item.uri)

        binding.tvPhotoCounter.text = "รูปที่ ${currentIndex + 1} จาก ${photos.size} (${item.displayName})"
        val summary = buildSummaryFor(item)
        binding.tvQualitySummary.text = summary

        binding.btnPrevPhoto.isEnabled = currentIndex > 0
        binding.btnNextPhoto.isEnabled = currentIndex < photos.lastIndex
        binding.btnReadQuality.isEnabled = true
        binding.btnEditPhoto.isEnabled = true
        binding.btnDescribeWithAi.isEnabled = true
        binding.btnSharePhoto.isEnabled = true
        binding.btnDeletePhoto.isEnabled = true

        if (announce) {
            speakCurrentPhotoReport()
        }
    }

    private fun buildSummaryFor(item: CapturedPhotoItem): String {
        val report = qualityStore.get(item.displayName)
        return report?.buildThaiSummary() ?: "รูปถ่ายจากแอป FaceGuideCamera พร้อมแชร์หรือลบได้"
    }

    private fun speakCurrentPhotoReport() {
        val item = photos.getOrNull(currentIndex)
        if (item == null) {
            audioEngine.announceClip(VoiceClip.REVIEW_EMPTY, playTone = true)
            return
        }
        val report = qualityStore.get(item.displayName)
        if (report != null) {
            val clips = report.buildVoiceClips()
            val fallback = "รูปที่ ${currentIndex + 1} จาก ${photos.size} ${report.buildThaiSummary()}"
            audioEngine.announceClipSequence(clips, fallback, playTone = true)
        } else {
            audioEngine.announceClip(VoiceClip.Q_GENERIC_OK, playTone = true)
        }
    }

    private fun showPreviousPhoto() {
        if (currentIndex > 0) {
            currentIndex--
            renderCurrentPhoto(announce = true)
        } else {
            audioEngine.announceClip(VoiceClip.REVIEW_FIRST, playTone = true)
        }
    }

    private fun showNextPhoto() {
        if (currentIndex < photos.lastIndex) {
            currentIndex++
            renderCurrentPhoto(announce = true)
        } else {
            audioEngine.announceClip(VoiceClip.REVIEW_LAST, playTone = true)
        }
    }

    private fun openEditorForCurrentPhoto() {
        val item = photos.getOrNull(currentIndex) ?: return
        audioEngine.stopSpeechNow()
        val intent = Intent(this, PhotoEditorActivity::class.java).apply {
            data = item.uri
            putExtra(PhotoEditorActivity.EXTRA_PHOTO_URI, item.uri.toString())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }

    private fun openGalleryPickerForEditor() {
        audioEngine.announceClip(VoiceClip.GALLERY_PICK_OPEN, playTone = true)
        try {
            pickGalleryPhotoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: Throwable) {
            fallbackGalleryPhotoLauncher.launch("image/*")
        }
    }

    private fun openEditorWithGalleryUri(uri: Uri) {
        audioEngine.stopSpeechNow()
        val intent = Intent(this, PhotoEditorActivity::class.java).apply {
            data = uri
            putExtra(PhotoEditorActivity.EXTRA_PHOTO_URI, uri.toString())
            putExtra(PhotoEditorActivity.EXTRA_FROM_GALLERY, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }

    private fun triggerAiPhotoDescription() {
        val item = photos.getOrNull(currentIndex) ?: return
        val userKey = settings.userGeminiApiKey
        if (userKey.isNotEmpty()) {
            describeInsideAppWithUserKey(item.uri, userKey)
        } else {
            showFreeAiAppShareChooser(item.uri)
        }
    }

    private fun describeInsideAppWithUserKey(photoUri: Uri, apiKey: String) {
        binding.btnDescribeWithAi.isEnabled = false
        binding.tvQualitySummary.text = "กำลังส่งรูปให้ Gemini AI อธิบาย (ใช้คีย์ฟรีของคุณ)..."
        audioEngine.announceClip(VoiceClip.AI_DESC_SENDING, playTone = true)

        lifecycleScope.launch {
            val result = AiImageDescriber.describeWithUserGeminiKey(this@PhotoReviewActivity, photoUri, apiKey)
            binding.btnDescribeWithAi.isEnabled = true
            if (result.success) {
                binding.tvQualitySummary.text = result.descriptionThai
                audioEngine.announceAction(result.descriptionThai, playTone = true)
                showAiDescriptionResultDialog(photoUri, result.descriptionThai)
            } else {
                val errMsg = result.errorThai ?: "ไม่สามารถเชื่อมต่อ AI ได้"
                binding.tvQualitySummary.text = errMsg
                audioEngine.announceError(errMsg)
                showFreeAiAppShareChooser(photoUri, errorNotice = errMsg)
            }
        }
    }

    private fun showAiDescriptionResultDialog(photoUri: Uri, descriptionText: String) {
        confirmDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle("คำอธิบายรูปจาก AI")
            .setMessage(descriptionText)
            .setPositiveButton("ฟังซ้ำ") { _, _ ->
                audioEngine.announceAction(descriptionText, playTone = true)
                showAiDescriptionResultDialog(photoUri, descriptionText)
            }
            .setNeutralButton("ส่งถามแอป AI อื่น") { _, _ ->
                showFreeAiAppShareChooser(photoUri)
            }
            .setNegativeButton("ปิด") { d, _ ->
                audioEngine.stopSpeechNow()
                d.dismiss()
            }
            .create()
        dialog.setOnKeyListener { d, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ESCAPE) {
                audioEngine.stopSpeechNow()
                d.dismiss()
                true
            } else {
                false
            }
        }
        confirmDialog = dialog
        dialog.show()
    }

    private fun showFreeAiAppShareChooser(photoUri: Uri, errorNotice: String? = null) {
        AiImageDescriber.copyPromptToClipboard(this)
        val installedAi = AiImageDescriber.findInstalledAiApps(this)
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        for (app in installedAi) {
            labels.add("ส่งตรงไปยัง ${app.displayName} (ฟรี)")
            actions.add {
                audioEngine.stopSpeechNow()
                try {
                    startActivity(AiImageDescriber.buildShareToAiIntent(this, photoUri, app.packageName))
                } catch (_: Throwable) {
                    startActivity(AiImageDescriber.buildShareToAiIntent(this, photoUri, null))
                }
            }
        }

        labels.add("เลือกแอป AI หรือแอปอื่นในเครื่อง...")
        actions.add {
            audioEngine.stopSpeechNow()
            startActivity(AiImageDescriber.buildShareToAiIntent(this, photoUri, null))
        }

        labels.add("ตั้งค่าคีย์ Gemini ฟรีของตัวเอง (อ่านจบในแอป)")
        actions.add {
            audioEngine.stopSpeechNow()
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        val titleText = if (errorNotice != null) {
            "ส่งให้แอป AI ฟรีในเครื่องแทน"
        } else {
            "ให้ AI อธิบายรูปนี้ฟรี (คัดลอกคำสั่งไว้แล้ว)"
        }

        confirmDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(titleText)
            .setItems(labels.toTypedArray()) { _, which ->
                actions.getOrNull(which)?.invoke()
            }
            .setNegativeButton("ยกเลิก") { d, _ -> d.dismiss() }
            .create()
        dialog.setOnKeyListener { d, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ESCAPE) {
                d.dismiss()
                true
            } else {
                false
            }
        }
        confirmDialog = dialog
        dialog.show()
        audioEngine.announceClip(VoiceClip.AI_DESC_SHARE_READY, playTone = true)
    }

    private fun shareCurrentPhoto() {
        val item = photos.getOrNull(currentIndex) ?: return
        audioEngine.announceClip(VoiceClip.REVIEW_SHARE, playTone = true)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.review_share_chooser)))
    }

    private fun confirmDeleteCurrentPhoto() {
        val item = photos.getOrNull(currentIndex) ?: return
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.review_delete_confirm_title)
            .setMessage("ต้องการลบรูป ${item.displayName} ออกจากเครื่องใช่หรือไม่")
            .setPositiveButton(R.string.review_delete_confirm_yes) { _, _ ->
                executeDelete(item)
            }
            .setNegativeButton(R.string.review_delete_confirm_no) { d, _ ->
                d.dismiss()
                audioEngine.announceAction("ยกเลิกการลบรูปภาพ", playTone = true)
            }
            .create()

        dialog.setOnKeyListener { d, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ESCAPE) {
                d.dismiss()
                true
            } else {
                false
            }
        }
        confirmDialog = dialog
        dialog.show()
        audioEngine.announceAction("ยืนยันการลบรูปภาพนี้หรือไม่", playTone = true)
    }

    private fun executeDelete(item: CapturedPhotoItem) {
        try {
            val rows = contentResolver.delete(item.uri, null, null)
            if (rows > 0) {
                qualityStore.remove(item.displayName)
                audioEngine.announceClip(VoiceClip.REVIEW_DELETED, playTone = true)
                loadPhotos(announceFirst = false)
                return
            }
        } catch (_: SecurityException) {
            // Fall through to Android 11+ MediaStore delete request
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                pendingDeleteItem = item
                val intentSender = MediaStore.createDeleteRequest(contentResolver, listOf(item.uri)).intentSender
                deletePermissionLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                return
            } catch (_: Throwable) {
                pendingDeleteItem = null
            }
        }
        audioEngine.announceError("ไม่สามารถลบรูปภาพนี้ได้")
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_P -> {
                showPreviousPhoto()
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_N -> {
                showNextPhoto()
                return true
            }
            KeyEvent.KEYCODE_R -> {
                speakCurrentPhotoReport()
                return true
            }
            KeyEvent.KEYCODE_E -> {
                openEditorForCurrentPhoto()
                return true
            }
            KeyEvent.KEYCODE_I -> {
                triggerAiPhotoDescription()
                return true
            }
            KeyEvent.KEYCODE_O -> {
                openGalleryPickerForEditor()
                return true
            }
            KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_SPACE -> {
                shareCurrentPhoto()
                return true
            }
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> {
                confirmDeleteCurrentPhoto()
                return true
            }
            KeyEvent.KEYCODE_ESCAPE -> {
                finish()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
