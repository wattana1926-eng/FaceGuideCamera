package com.faceguidecamera.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.PlaybackParams
import com.faceguidecamera.app.R
import com.faceguidecamera.app.settings.VoiceProfile
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.abs

enum class VoiceClip(
    val femaleResId: Int,
    val maleResId: Int,
    val fallbackText: String
) {
    WELCOME(R.raw.voice_f_welcome, R.raw.voice_m_welcome, "แอปนี้ พัฒนาโดย ก้องกี้ วัฒนา พร้อมนำทางถ่ายภาพแล้ว"),
    VOICE_SELECTED(R.raw.voice_f_voice_selected, R.raw.voice_m_voice_selected, "เปลี่ยนเสียงพูดเรียบร้อยแล้ว"),
    NO_FACE(R.raw.voice_f_no_face, R.raw.voice_m_no_face, "ไม่พบใบหน้า ลองหันกล้องเข้าหาใบหน้าช้าๆ"),
    TOO_CLOSE(R.raw.voice_f_too_close, R.raw.voice_m_too_close, "ถอยกล้องออกไปเล็กน้อย"),
    TOO_FAR(R.raw.voice_f_too_far, R.raw.voice_m_too_far, "ขยับกล้องเข้ามาใกล้ขึ้น"),
    MOVE_LEFT(R.raw.voice_f_move_left, R.raw.voice_m_move_left, "ขยับกล้องไปทางซ้าย"),
    MOVE_RIGHT(R.raw.voice_f_move_right, R.raw.voice_m_move_right, "ขยับกล้องไปทางขวา"),
    MOVE_UP(R.raw.voice_f_move_up, R.raw.voice_m_move_up, "ยกกล้องขึ้น"),
    MOVE_DOWN(R.raw.voice_f_move_down, R.raw.voice_m_move_down, "ลดกล้องลง"),
    MOVE_LEFT_UP(R.raw.voice_f_move_left_up, R.raw.voice_m_move_left_up, "ขยับกล้องไปทางซ้าย และยกกล้องขึ้น"),
    MOVE_LEFT_DOWN(R.raw.voice_f_move_left_down, R.raw.voice_m_move_left_down, "ขยับกล้องไปทางซ้าย และลดกล้องลง"),
    MOVE_RIGHT_UP(R.raw.voice_f_move_right_up, R.raw.voice_m_move_right_up, "ขยับกล้องไปทางขวา และยกกล้องขึ้น"),
    MOVE_RIGHT_DOWN(R.raw.voice_f_move_right_down, R.raw.voice_m_move_right_down, "ขยับกล้องไปทางขวา และลดกล้องลง"),
    TURN_FACE_STRAIGHT(R.raw.voice_f_turn_face_straight, R.raw.voice_m_turn_face_straight, "หันหน้าให้ตรงกล้อง"),
    STRAIGHTEN_CAMERA(R.raw.voice_f_straighten_camera, R.raw.voice_m_straighten_camera, "ตั้งกล้องให้ตรง"),
    ALIGNED_HOLDING(R.raw.voice_f_aligned_holding, R.raw.voice_m_aligned_holding, "ใบหน้าตรงแล้ว ถือกล้องนิ่งๆ"),
    ALIGNED_MANUAL_READY(R.raw.voice_f_aligned_manual_ready, R.raw.voice_m_aligned_manual_ready, "ใบหน้าตรงแล้ว กดปุ่มถ่ายรูปได้เลย"),
    AUTO_CAPTURE_NOW(R.raw.voice_f_auto_capture_now, R.raw.voice_m_auto_capture_now, "ตรงแล้ว กำลังถ่ายภาพ"),
    CAPTURE_SUCCESS(R.raw.voice_f_capture_success, R.raw.voice_m_capture_success, "ถ่ายภาพสำเร็จ บันทึกลงแกลเลอรีแล้ว"),
    CAPTURE_ERROR(R.raw.voice_f_capture_error, R.raw.voice_m_capture_error, "ไม่สามารถบันทึกภาพได้ กรุณาลองใหม่อีกครั้ง"),
    MODE_AUTO(R.raw.voice_f_mode_auto, R.raw.voice_m_mode_auto, "เปลี่ยนเป็นโหมดถ่ายอัตโนมัติ เมื่อใบหน้าตรงแล้วจะถ่ายให้ทันที"),
    MODE_MANUAL(R.raw.voice_f_mode_manual, R.raw.voice_m_mode_manual, "เปลี่ยนเป็นโหมดกดถ่ายเอง เมื่อใบหน้าตรงแล้วกดปุ่มถ่ายรูปได้เลย"),
    CAMERA_FRONT(R.raw.voice_f_camera_front, R.raw.voice_m_camera_front, "สลับเป็นกล้องหน้าแล้ว"),
    CAMERA_BACK(R.raw.voice_f_camera_back, R.raw.voice_m_camera_back, "สลับเป็นกล้องหลังแล้ว"),
    GUIDANCE_PAUSED(R.raw.voice_f_guidance_paused, R.raw.voice_m_guidance_paused, "หยุดระบบนำทางชั่วคราว"),
    GUIDANCE_RESUMED(R.raw.voice_f_guidance_resumed, R.raw.voice_m_guidance_resumed, "เริ่มระบบนำทางด้วยเสียงแล้ว"),
    SETTINGS_OPEN(R.raw.voice_f_settings_open, R.raw.voice_m_settings_open, "เปิดหน้าตั้งค่าแล้ว"),
    SETTINGS_SAVED(R.raw.voice_f_settings_saved, R.raw.voice_m_settings_saved, "บันทึกการตั้งค่าแล้ว กลับสู่หน้ากล้อง"),
    SHORTCUTS_OPEN(R.raw.voice_f_shortcuts_open, R.raw.voice_m_shortcuts_open, "เปิดรายการปุ่มลัดคีย์บอร์ด กดเอสเคปเพื่อปิดหน้าต่าง"),
    SHORTCUTS_CLOSED(R.raw.voice_f_shortcuts_closed, R.raw.voice_m_shortcuts_closed, "ปิดหน้าต่างปุ่มลัดแล้ว"),
    TEST_STEREO(R.raw.voice_f_test_stereo, R.raw.voice_m_test_stereo, "ทดสอบเสียงแยกซ้าย กลาง ขวา"),
    PERMISSION_DENIED(R.raw.voice_f_permission_denied, R.raw.voice_m_permission_denied, "ไม่ได้รับอนุญาตใช้กล้อง กรุณากดปุ่มอนุญาตใช้กล้อง"),
    DETECTING_WAIT(R.raw.voice_f_detecting_wait, R.raw.voice_m_detecting_wait, "กำลังตรวจจับใบหน้า กรุณารอสักครู่"),
    // v3.0 clips
    COUNT_3(R.raw.voice_f_count_3, R.raw.voice_m_count_3, "สาม"),
    COUNT_2(R.raw.voice_f_count_2, R.raw.voice_m_count_2, "สอง"),
    COUNT_1(R.raw.voice_f_count_1, R.raw.voice_m_count_1, "หนึ่ง"),
    LOW_LIGHT(R.raw.voice_f_low_light, R.raw.voice_m_low_light, "แสงมืดเกินไป ลองหันเข้าหาแสงหรือเปิดแฟลช"),
    FLASH_AUTO(R.raw.voice_f_flash_auto, R.raw.voice_m_flash_auto, "ตั้งแฟลชอัตโนมัติแล้ว"),
    FLASH_ON(R.raw.voice_f_flash_on, R.raw.voice_m_flash_on, "เปิดแฟลชแล้ว"),
    FLASH_OFF(R.raw.voice_f_flash_off, R.raw.voice_m_flash_off, "ปิดแฟลชแล้ว"),
    GROUP_2(R.raw.voice_f_group_2, R.raw.voice_m_group_2, "พบสองคน"),
    GROUP_3(R.raw.voice_f_group_3, R.raw.voice_m_group_3, "พบสามคน"),
    GROUP_4(R.raw.voice_f_group_4, R.raw.voice_m_group_4, "พบสี่คน"),
    GROUP_MANY(R.raw.voice_f_group_many, R.raw.voice_m_group_many, "พบหลายคน"),
    GROUP_STEP_BACK(R.raw.voice_f_group_step_back, R.raw.voice_m_group_step_back, "ถอยกล้องออกไปเล็กน้อย เพื่อให้ครบทุกคน"),
    GROUP_EDGE_LEFT(R.raw.voice_f_group_edge_left, R.raw.voice_m_group_edge_left, "มีคนอยู่ชิดขอบซ้าย ขยับกล้องไปทางซ้าย"),
    GROUP_EDGE_RIGHT(R.raw.voice_f_group_edge_right, R.raw.voice_m_group_edge_right, "มีคนอยู่ชิดขอบขวา ขยับกล้องไปทางขวา"),
    GROUP_ALIGNED_HOLDING(R.raw.voice_f_group_aligned_holding, R.raw.voice_m_group_aligned_holding, "ครบทุกคนแล้ว ถือกล้องนิ่งๆ"),
    GROUP_ALIGNED_MANUAL(R.raw.voice_f_group_aligned_manual, R.raw.voice_m_group_aligned_manual, "ครบทุกคนแล้ว กดปุ่มถ่ายรูปได้เลย"),
    OPEN_EYES(R.raw.voice_f_open_eyes, R.raw.voice_m_open_eyes, "กำลังหลับตาอยู่ ลืมตาก่อนนะ"),
    SMILE_PROMPT(R.raw.voice_f_smile_prompt, R.raw.voice_m_smile_prompt, "ใบหน้าตรงแล้ว ยิ้มได้เลย"),
    REVIEW_OPEN(R.raw.voice_f_review_open, R.raw.voice_m_review_open, "เปิดหน้าดูรูปล่าสุดแล้ว"),
    REVIEW_EMPTY(R.raw.voice_f_review_empty, R.raw.voice_m_review_empty, "ยังไม่มีรูปภาพที่ถ่ายไว้"),
    REVIEW_DELETED(R.raw.voice_f_review_deleted, R.raw.voice_m_review_deleted, "ลบรูปภาพเรียบร้อยแล้ว"),
    REVIEW_SHARE(R.raw.voice_f_review_share, R.raw.voice_m_review_share, "เปิดหน้าต่างแชร์รูปภาพ"),
    // v4.0 AI Photo Editor clips
    EDITOR_OPEN(R.raw.voice_f_editor_open, R.raw.voice_m_editor_open, "เปิดหน้าแต่งรูปเอไอแล้ว กำลังวิเคราะห์ภาพ"),
    EDITOR_AI_START(R.raw.voice_f_editor_ai_start, R.raw.voice_m_editor_ai_start, "กำลังแต่งภาพอัตโนมัติด้วยเอไอ กรุณารอสักครู่"),
    EDITOR_AI_DONE(R.raw.voice_f_editor_ai_done, R.raw.voice_m_editor_ai_done, "แต่งภาพอัตโนมัติเรียบร้อยแล้ว"),
    EDITOR_SAVED(R.raw.voice_f_editor_saved, R.raw.voice_m_editor_saved, "บันทึกรูปที่แต่งเป็นไฟล์ใหม่เรียบร้อยแล้ว สามารถกดแชร์ได้ทันที"),
    EDITOR_SAVE_ERROR(R.raw.voice_f_editor_save_error, R.raw.voice_m_editor_save_error, "ไม่สามารถบันทึกรูปที่แต่งได้ กรุณาลองใหม่อีกครั้ง"),
    EDITOR_UNDO(R.raw.voice_f_editor_undo, R.raw.voice_m_editor_undo, "ย้อนกลับขั้นตอนก่อนหน้าแล้ว"),
    EDITOR_RESET(R.raw.voice_f_editor_reset, R.raw.voice_m_editor_reset, "คืนค่าเป็นภาพต้นฉบับแล้ว"),
    EDITOR_BEFORE(R.raw.voice_f_editor_before, R.raw.voice_m_editor_before, "กำลังแสดงภาพต้นฉบับก่อนแต่ง"),
    EDITOR_AFTER(R.raw.voice_f_editor_after, R.raw.voice_m_editor_after, "กำลังแสดงภาพหลังแต่ง"),
    EDITOR_CROP_SQUARE(R.raw.voice_f_editor_crop_square, R.raw.voice_m_editor_crop_square, "ครอปภาพสี่เหลี่ยมจัตุรัสสำหรับรูปโปรไฟล์ โดยจัดใบหน้าให้อยู่กึ่งกลางแล้ว"),
    EDITOR_CROP_PORTRAIT(R.raw.voice_f_editor_crop_portrait, R.raw.voice_m_editor_crop_portrait, "ครอปภาพแนวตั้งสามต่อสี่ โดยจัดใบหน้าให้อยู่กึ่งกลางแล้ว"),
    EDITOR_CROP_ORIGINAL(R.raw.voice_f_editor_crop_original, R.raw.voice_m_editor_crop_original, "คืนสัดส่วนภาพเป็นขนาดเดิมแล้ว"),
    // v4.2 Photo Quality & AI Editor Neural Building Blocks
    Q_NO_FACE(R.raw.voice_f_q_no_face, R.raw.voice_m_q_no_face, "ไม่พบใบหน้าในรูปนี้"),
    Q_ONE_PERSON(R.raw.voice_f_q_one_person, R.raw.voice_m_q_one_person, "พบหนึ่งคน"),
    Q_ALIGNED_GOOD(R.raw.voice_f_q_aligned_good, R.raw.voice_m_q_aligned_good, "ใบหน้าอยู่ตรงกลางสวยงาม"),
    Q_ALIGNED_OFF(R.raw.voice_f_q_aligned_off, R.raw.voice_m_q_aligned_off, "ใบหน้าไม่อยู่กึ่งกลางเล็กน้อย"),
    Q_LIGHT_GOOD(R.raw.voice_f_q_light_good, R.raw.voice_m_q_light_good, "แสงสว่างกำลังดี"),
    Q_LIGHT_DARK(R.raw.voice_f_q_light_dark, R.raw.voice_m_q_light_dark, "แสงค่อนข้างมืด"),
    Q_LIGHT_BRIGHT(R.raw.voice_f_q_light_bright, R.raw.voice_m_q_light_bright, "แสงค่อนข้างจ้า"),
    Q_SHARP_GOOD(R.raw.voice_f_q_sharp_good, R.raw.voice_m_q_sharp_good, "รูปคมชัด"),
    Q_SHARP_BLUR(R.raw.voice_f_q_sharp_blur, R.raw.voice_m_q_sharp_blur, "รูปนี้อาจเบลอเล็กน้อย"),
    Q_SMILING(R.raw.voice_f_q_smiling, R.raw.voice_m_q_smiling, "รอยยิ้มสวยงาม"),
    Q_EYES_OPEN(R.raw.voice_f_q_eyes_open, R.raw.voice_m_q_eyes_open, "ลืมตาชัดเจน"),
    Q_EYES_CLOSED(R.raw.voice_f_q_eyes_closed, R.raw.voice_m_q_eyes_closed, "อาจมีคนหลับตาอยู่ในรูปนี้"),
    Q_GENERIC_OK(R.raw.voice_f_q_generic_ok, R.raw.voice_m_q_generic_ok, "รูปนี้พร้อมแชร์หรือแต่งรูปได้เลย"),
    REVIEW_FIRST(R.raw.voice_f_review_first, R.raw.voice_m_review_first, "อยู่รูปใหม่ล่าสุดแล้ว"),
    REVIEW_LAST(R.raw.voice_f_review_last, R.raw.voice_m_review_last, "อยู่รูปสุดท้ายแล้ว"),
    ED_DIAG_BACKLIT(R.raw.voice_f_ed_diag_backlit, R.raw.voice_m_ed_diag_backlit, "ใบหน้ามืดกว่าพื้นหลังเนื่องจากย้อนแสง"),
    ED_DIAG_TILTED(R.raw.voice_f_ed_diag_tilted, R.raw.voice_m_ed_diag_tilted, "รูปนี้เอียงเล็กน้อย"),
    ED_DIAG_MASK_OK(R.raw.voice_f_ed_diag_mask_ok, R.raw.voice_m_ed_diag_mask_ok, "แยกพื้นหลังชัดทำหน้าชัดหลังเบลอได้"),
    ED_DIAG_RECOMMEND(R.raw.voice_f_ed_diag_recommend, R.raw.voice_m_ed_diag_recommend, "แนะนำให้กดปุ่มเอไอแต่งภาพอัตโนมัติ"),
    ED_FIX_BACKLIT(R.raw.voice_f_ed_fix_backlit, R.raw.voice_m_ed_fix_backlit, "แก้ย้อนแสงโดยเพิ่มความสว่างเฉพาะใบหน้า"),
    ED_FIX_BRIGHT(R.raw.voice_f_ed_fix_bright, R.raw.voice_m_ed_fix_bright, "เพิ่มความสว่างให้รูปสดใสขึ้น"),
    ED_FIX_DIM(R.raw.voice_f_ed_fix_dim, R.raw.voice_m_ed_fix_dim, "ลดแสงจ้าลงให้รายละเอียดชัดเจนขึ้น"),
    ED_FIX_LIGHT_BAL(R.raw.voice_f_ed_fix_light_bal, R.raw.voice_m_ed_fix_light_bal, "ปรับสมดุลแสงให้พอดี"),
    ED_FIX_WB_WARM(R.raw.voice_f_ed_fix_wb_warm, R.raw.voice_m_ed_fix_wb_warm, "ปรับโทนสีให้อบอุ่นเป็นธรรมชาติ"),
    ED_FIX_WB_COOL(R.raw.voice_f_ed_fix_wb_cool, R.raw.voice_m_ed_fix_wb_cool, "ลดโทนเหลืองให้สีผิวเป็นธรรมชาติ"),
    ED_FIX_SHARP(R.raw.voice_f_ed_fix_sharp, R.raw.voice_m_ed_fix_sharp, "เพิ่มความคมชัด"),
    ED_FIX_SKIN(R.raw.voice_f_ed_fix_skin, R.raw.voice_m_ed_fix_skin, "ปรับผิวหน้าให้เนียนเป็นธรรมชาติ"),
    ED_FIX_BLUR(R.raw.voice_f_ed_fix_blur, R.raw.voice_m_ed_fix_blur, "เบลอพื้นหลังเบาๆ ให้ใบหน้าโดดเด่น"),
    ED_FIX_STRAIGHT(R.raw.voice_f_ed_fix_straight, R.raw.voice_m_ed_fix_straight, "ปรับองศาให้ตั้งตรง"),
    ED_ROT_LEFT(R.raw.voice_f_ed_rot_left, R.raw.voice_m_ed_rot_left, "หมุนภาพไปทางซ้ายเก้าสิบองศาแล้ว"),
    ED_ROT_RIGHT(R.raw.voice_f_ed_rot_right, R.raw.voice_m_ed_rot_right, "หมุนภาพไปทางขวาเก้าสิบองศาแล้ว"),
    ED_PRESET_NATURAL(R.raw.voice_f_ed_preset_natural, R.raw.voice_m_ed_preset_natural, "เลือกโทนภาพธรรมชาติแล้ว"),
    ED_PRESET_VIVID(R.raw.voice_f_ed_preset_vivid, R.raw.voice_m_ed_preset_vivid, "เลือกโทนภาพสดใสแล้ว"),
    ED_PRESET_WARM(R.raw.voice_f_ed_preset_warm, R.raw.voice_m_ed_preset_warm, "เลือกโทนภาพอบอุ่นแล้ว"),
    ED_PRESET_BW(R.raw.voice_f_ed_preset_bw, R.raw.voice_m_ed_preset_bw, "เลือกโทนภาพขาวดำคลาสสิกแล้ว"),
    ED_PRESET_BOKEH(R.raw.voice_f_ed_preset_bokeh, R.raw.voice_m_ed_preset_bokeh, "เลือกโทนโปรไฟล์หน้าชัดหลังเบลอแล้ว"),
    ED_PRESET_ORIGINAL(R.raw.voice_f_ed_preset_original, R.raw.voice_m_ed_preset_original, "เลือกภาพต้นฉบับแล้ว"),
    // v5.0 Eye-Level / Anti-Low-Angle Guidance & Review clips
    TILT_LOW_ANGLE(R.raw.voice_f_tilt_low_angle, R.raw.voice_m_tilt_low_angle, "กล้องเป็นมุมเสย ยกมือถือขึ้นระดับสายตา แล้วตั้งเครื่องให้ตรง"),
    TILT_HIGH_ANGLE(R.raw.voice_f_tilt_high_angle, R.raw.voice_m_tilt_high_angle, "กล้องเป็นมุมกด ลดความเอียงเครื่องลงให้ตั้งตรง"),
    HEAD_CHIN_DOWN(R.raw.voice_f_head_chin_down, R.raw.voice_m_head_chin_down, "ก้มหน้าลงเล็กน้อย"),
    HEAD_CHIN_UP(R.raw.voice_f_head_chin_up, R.raw.voice_m_head_chin_up, "เงยหน้าขึ้นเล็กน้อย"),
    Q_ANGLE_EYE_LEVEL(R.raw.voice_f_q_angle_eye_level, R.raw.voice_m_q_angle_eye_level, "มุมกล้องระดับสายตาสวยงาม"),
    Q_ANGLE_LOW(R.raw.voice_f_q_angle_low, R.raw.voice_m_q_angle_low, "มุมกล้องค่อนข้างเสย"),
    Q_ANGLE_HIGH(R.raw.voice_f_q_angle_high, R.raw.voice_m_q_angle_high, "มุมกล้องค่อนข้างกด"),
    // v6.0 Main Screen Showcase AI Toggles
    EYE_LEVEL_ON(R.raw.voice_f_eye_level_on, R.raw.voice_m_eye_level_on, "เปิดระบบกันมุมเสยแล้ว"),
    EYE_LEVEL_OFF(R.raw.voice_f_eye_level_off, R.raw.voice_m_eye_level_off, "ปิดระบบกันมุมเสยแล้ว"),
    BLINK_OFF(R.raw.voice_f_blink_off, R.raw.voice_m_blink_off, "ปิดระบบกันหลับตาแล้ว"),
    BLINK_BACK(R.raw.voice_f_blink_back, R.raw.voice_m_blink_back, "เปิดกันหลับตาเฉพาะกล้องหลังแล้ว"),
    BLINK_ALL(R.raw.voice_f_blink_all, R.raw.voice_m_blink_all, "เปิดกันหลับตาทั้งกล้องหน้าและกล้องหลังแล้ว"),
    SMILE_ON(R.raw.voice_f_smile_on, R.raw.voice_m_smile_on, "เปิดโหมดถ่ายเมื่อยิ้มแล้ว"),
    SMILE_OFF(R.raw.voice_f_smile_off, R.raw.voice_m_smile_off, "ปิดโหมดถ่ายเมื่อยิ้มแล้ว"),
    // v7.0 Adaptive AI Beauty Mode
    BEAUTY_OFF(R.raw.voice_f_beauty_off, R.raw.voice_m_beauty_off, "ปิดโหมดบิวตี้และคืนผิวหน้าเป็นแบบเดิมเรียบร้อยแล้ว"),
    BEAUTY_AI(R.raw.voice_f_beauty_ai, R.raw.voice_m_beauty_ai, "แต่งบิวตี้เอไอลงบนรูปนี้เรียบร้อยแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลย"),
    BEAUTY_NATURAL(R.raw.voice_f_beauty_natural, R.raw.voice_m_beauty_natural, "แต่งบิวตี้ธรรมชาติลงบนรูปนี้เรียบร้อยแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลย"),
    BEAUTY_RADIANT(R.raw.voice_f_beauty_radiant, R.raw.voice_m_beauty_radiant, "แต่งบิวตี้สดใสลงบนรูปนี้เรียบร้อยแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลย"),
    BEAUTY_GLAM(R.raw.voice_f_beauty_glam, R.raw.voice_m_beauty_glam, "แต่งบิวตี้จัดเต็มลงบนรูปนี้เรียบร้อยแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลย"),
    EDITOR_SAVE_HINT(R.raw.voice_f_editor_save_hint, R.raw.voice_m_editor_save_hint, "ถ้าพอใจแล้วกดปุ่มบันทึกเป็นไฟล์ใหม่ได้เลย"),
    // v8.0 Horizon Roll Guard & Framing Presets
    PHONE_TILT_LEFT(R.raw.voice_f_phone_tilt_left, R.raw.voice_m_phone_tilt_left, "มือถือเอียงซ้าย ปรับเครื่องให้ตั้งตรง"),
    PHONE_TILT_RIGHT(R.raw.voice_f_phone_tilt_right, R.raw.voice_m_phone_tilt_right, "มือถือเอียงขวา ปรับเครื่องให้ตั้งตรง"),
    FRAMING_HALF_BODY(R.raw.voice_f_framing_half_body, R.raw.voice_m_framing_half_body, "ตั้งกรอบรูปครึ่งตัว เห็นใบหน้าและช่วงอกแล้ว"),
    FRAMING_CLOSE_UP(R.raw.voice_f_framing_close_up, R.raw.voice_m_framing_close_up, "ตั้งกรอบรูประยะใกล้ เน้นใบหน้าชัดเจนแล้ว"),
    // v9.0 Gallery Import & Dual-Engine Auto-Straighten
    GALLERY_PICK_OPEN(R.raw.voice_f_gallery_pick_open, R.raw.voice_m_gallery_pick_open, "เปิดแกลเลอรี เลือกรูปที่ต้องการนำมาแต่งได้เลย"),
    ED_DIAG_TILT_LEFT(R.raw.voice_f_ed_diag_tilt_left, R.raw.voice_m_ed_diag_tilt_left, "รูปนี้เอียงซ้าย สามารถกดปุ่มปรับรูปให้ตรงได้"),
    ED_DIAG_TILT_RIGHT(R.raw.voice_f_ed_diag_tilt_right, R.raw.voice_m_ed_diag_tilt_right, "รูปนี้เอียงขวา สามารถกดปุ่มปรับรูปให้ตรงได้"),
    ED_STRAIGHTEN_DONE(R.raw.voice_f_ed_straighten_done, R.raw.voice_m_ed_straighten_done, "ปรับรูปให้ตั้งตรงเรียบร้อยแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลย"),
    ED_STRAIGHTEN_ALREADY_OK(R.raw.voice_f_ed_straighten_already_ok, R.raw.voice_m_ed_straighten_already_ok, "รูปนี้ตั้งตรงดีอยู่แล้ว ไม่ต้องปรับองศา"),
    ED_STRAIGHTEN_REVERTED(R.raw.voice_f_ed_straighten_reverted, R.raw.voice_m_ed_straighten_reverted, "คืนองศารูปเป็นแบบเดิมเรียบร้อยแล้ว"),
    // v10.0 Object/Food Mode & Landscape/Scenery Mode
    SUBJECT_PORTRAIT(R.raw.voice_f_subject_portrait, R.raw.voice_m_subject_portrait, "โหมดถ่ายบุคคล พร้อมนำทางจัดตำแหน่งใบหน้าแล้ว"),
    SUBJECT_OBJECT_FOOD(R.raw.voice_f_subject_object_food, R.raw.voice_m_subject_object_food, "โหมดถ่ายอาหารและสิ่งของ สลับเป็นกล้องหลังแล้ว หันกล้องไปที่วัตถุช้าๆ"),
    SUBJECT_LANDSCAPE(R.raw.voice_f_subject_landscape, R.raw.voice_m_subject_landscape, "โหมดถ่ายวิวและสถานที่ สลับเป็นกล้องหลังมุมกว้างแล้ว ถือเครื่องให้ตรงระดับสายตา"),
    FOOD_ANGLE_45(R.raw.voice_f_food_angle_45, R.raw.voice_m_food_angle_45, "เลือกมุมถ่ายอาหารเฉียงสี่สิบห้าองศาแล้ว"),
    FOOD_ANGLE_90(R.raw.voice_f_food_angle_90, R.raw.voice_m_food_angle_90, "เลือกมุมถ่ายอาหารมุมท็อปเก้าสิบองศา วางมือถือขนานพื้นโต๊ะ"),
    OBJ_NO_OBJECT(R.raw.voice_f_obj_no_object, R.raw.voice_m_obj_no_object, "ไม่พบสิ่งของหรืออาหาร ลองเล็งกล้องไปที่วัตถุช้าๆ"),
    OBJ_TOO_CLOSE(R.raw.voice_f_obj_too_close, R.raw.voice_m_obj_too_close, "อยู่ใกล้เกินไป ยกกล้องออกห่างอีกนิดเพื่อให้เห็นครบทั้งชิ้น"),
    OBJ_TOO_FAR(R.raw.voice_f_obj_too_far, R.raw.voice_m_obj_too_far, "วัตถุอยู่ไกลไป ขยับกล้องเข้าไปใกล้ขึ้นเล็กน้อย"),
    OBJ_TILT_DOWN(R.raw.voice_f_obj_tilt_down, R.raw.voice_m_obj_tilt_down, "ก้มกล้องลงอีกนิดให้ได้มุมถ่ายอาหารสี่สิบห้าองศา"),
    OBJ_TILT_UP(R.raw.voice_f_obj_tilt_up, R.raw.voice_m_obj_tilt_up, "เงยกล้องขึ้นเล็กน้อยให้ได้มุมเฉียงสี่สิบห้าองศา"),
    OBJ_FLATTEN_90(R.raw.voice_f_obj_flatten_90, R.raw.voice_m_obj_flatten_90, "วางมือถือให้ขนานกับพื้นโต๊ะสำหรับมุมท็อป"),
    OBJ_ALIGNED_MANUAL(R.raw.voice_f_obj_aligned_manual, R.raw.voice_m_obj_aligned_manual, "จัดกรอบวัตถุตรงสวยงามแล้ว กดปุ่มถ่ายรูปได้เลย"),
    LENS_BLOCKED(R.raw.voice_f_lens_blocked, R.raw.voice_m_lens_blocked, "อาจมีสิ่งกีดขวางบังเลนส์หรือมืดเกินไป ลองขยับหามุมเปิดโล่ง"),
    LAND_TOO_HIGH(R.raw.voice_f_land_too_high, R.raw.voice_m_land_too_high, "กล้องเงยขึ้นฟ้ามากเกินไป ลดมุมกล้องลงระดับสายตา"),
    LAND_TOO_LOW(R.raw.voice_f_land_too_low, R.raw.voice_m_land_too_low, "กล้องก้มลงพื้นมากเกินไป ยกมุมกล้องขึ้นระดับสายตา"),
    LAND_HOLD_STILL(R.raw.voice_f_land_hold_still, R.raw.voice_m_land_hold_still, "ถือกล้องให้นิ่งสักครู่ กำลังวัดระดับน้ำและโฟกัสวิว"),
    LAND_ALIGNED_MANUAL(R.raw.voice_f_land_aligned_manual, R.raw.voice_m_land_aligned_manual, "ระดับน้ำตรงและวิวคมชัดแล้ว กดปุ่มถ่ายรูปได้เลย"),
    SCENE_SKY_NATURE(R.raw.voice_f_scene_sky_nature, R.raw.voice_m_scene_sky_nature, "เห็นวิวท้องฟ้าและธรรมชาติ"),
    SCENE_WATER(R.raw.voice_f_scene_water, R.raw.voice_m_scene_water, "เห็นวิวผืนน้ำหรือทะเล"),
    SCENE_BUILDING(R.raw.voice_f_scene_building, R.raw.voice_m_scene_building, "เห็นวิวอาคารและสถานที่"),
    SCENE_INDOOR(R.raw.voice_f_scene_indoor, R.raw.voice_m_scene_indoor, "เห็นบรรยากาศภายในอาคาร"),
    SCENE_FOOD(R.raw.voice_f_scene_food, R.raw.voice_m_scene_food, "เห็นอาหารและเครื่องดื่ม"),
    // v10.1 Subject-aware Photo Summary & AI Image Description
    Q_SUBJECT_OBJECT(R.raw.voice_f_q_subject_object, R.raw.voice_m_q_subject_object, "รูปสิ่งของและวัตถุทั่วไป"),
    Q_SUBJECT_LANDSCAPE(R.raw.voice_f_q_subject_landscape, R.raw.voice_m_q_subject_landscape, "รูปวิวและสถานที่"),
    Q_FRAMED_GOOD(R.raw.voice_f_q_framed_good, R.raw.voice_m_q_framed_good, "จัดกรอบและองศาสวยงาม"),
    AI_DESC_SENDING(R.raw.voice_f_ai_desc_sending, R.raw.voice_m_ai_desc_sending, "กำลังส่งรูปให้เอไอช่วยอธิบาย กรุณารอสักครู่"),
    AI_DESC_SHARE_READY(R.raw.voice_f_ai_desc_share_ready, R.raw.voice_m_ai_desc_share_ready, "คัดลอกคำสั่งอธิบายรูปไว้แล้ว เลือกแอปเอไอเพื่อส่งรูปได้เลย"),
    // v10.2 1,000-class Electronics vs Everyday Object separation
    SCENE_ELECTRONICS(R.raw.voice_f_scene_electronics, R.raw.voice_m_scene_electronics, "รูปอุปกรณ์อิเล็กทรอนิกส์"),
    SCENE_EVERYDAY_OBJECT(R.raw.voice_f_scene_everyday_object, R.raw.voice_m_scene_everyday_object, "รูปสิ่งของและของใช้ทั่วไป"),
    // v10.3 Separate Food Mode vs Object Mode
    SUBJECT_FOOD(R.raw.voice_f_subject_food, R.raw.voice_m_subject_food, "โหมดถ่ายอาหาร สลับเป็นกล้องหลังแล้ว หันกล้องไปที่จานอาหารหรือเครื่องดื่มช้าๆ"),
    SUBJECT_OBJECT(R.raw.voice_f_subject_object, R.raw.voice_m_subject_object, "โหมดถ่ายสิ่งของ สลับเป็นกล้องหลังแล้ว หันกล้องไปที่สิ่งของตรงหน้าได้เลย"),
    OBJ_NO_FOOD(R.raw.voice_f_obj_no_food, R.raw.voice_m_obj_no_food, "ไม่พบจานอาหารหรือเครื่องดื่ม ลองเล็งกล้องไปที่อาหารช้าๆ"),
    OBJ_NO_ITEM(R.raw.voice_f_obj_no_item, R.raw.voice_m_obj_no_item, "ไม่พบสิ่งของตรงหน้า ลองหันกล้องไปที่สิ่งของช้าๆ");

    fun rawResFor(profile: VoiceProfile): Int? = when (profile) {
        VoiceProfile.PREMWADEE_NEURAL -> femaleResId
        VoiceProfile.NIWAT_NEURAL -> maleResId
        VoiceProfile.ANDROID_SYSTEM -> null
    }
}

class NeuralVoicePlayer(context: Context) {

    private val appContext = context.applicationContext
    private val lock = Any()
    private val sequenceExecutor = Executors.newSingleThreadExecutor()
    private var activePlayer: MediaPlayer? = null
    private var activeAudioTrack: AudioTrack? = null
    @Volatile
    private var isSequencePlaying = false
    private var released = false
    @Volatile
    private var sequenceToken = 0L

    fun play(
        clip: VoiceClip,
        profile: VoiceProfile,
        volume: Float,
        speechRate: Float
    ): Boolean = playSequence(listOf(clip), profile, volume, speechRate)

    fun playSequence(
        clips: List<VoiceClip>,
        profile: VoiceProfile,
        volume: Float,
        speechRate: Float
    ): Boolean {
        if (clips.isEmpty() || profile == VoiceProfile.ANDROID_SYSTEM) return false
        val clampedVol = volume.coerceIn(0f, 1f)
        if (clampedVol <= 0.01f) return true

        val resIds = clips.mapNotNull { it.rawResFor(profile) }
        if (resIds.isEmpty()) return false

        synchronized(lock) {
            if (released) return false
            stopLocked()
            val token = ++sequenceToken
            if (resIds.size == 1) {
                return playIndexLocked(resIds, 0, clampedVol, speechRate, token)
            }
            isSequencePlaying = true
            sequenceExecutor.execute {
                val playedGapless = playTrimmedGaplessSequence(resIds, clampedVol, speechRate, token)
                if (!playedGapless && !released && token == sequenceToken) {
                    synchronized(lock) {
                        if (!released && token == sequenceToken) {
                            isSequencePlaying = false
                            playIndexLocked(resIds, 0, clampedVol, speechRate, token)
                        }
                    }
                }
            }
            return true
        }
    }

    /**
     * Decodes multiple short Neural MP3 clips, trims dead leading/trailing Edge-TTS silence,
     * joins them with a crisp 95ms natural Thai clause pause, and plays seamlessly via one AudioTrack.
     */
    private fun playTrimmedGaplessSequence(
        resIds: List<Int>,
        volume: Float,
        speechRate: Float,
        token: Long
    ): Boolean {
        try {
            var targetSampleRate = 24000
            val decodedClips = ArrayList<ShortArray>(resIds.size)

            for (resId in resIds) {
                if (released || token != sequenceToken) return true
                val decoded = decodeMp3ToMonoPcm(resId) ?: return false
                targetSampleRate = decoded.sampleRate
                val trimmed = trimSilenceAndFade(decoded.samples, decoded.sampleRate)
                if (trimmed.isNotEmpty()) {
                    decodedClips.add(trimmed)
                }
            }
            if (decodedClips.isEmpty() || released || token != sequenceToken) return true

            // Natural crisp Thai clause pause: ~65ms between phrases
            val gapSamples = ((targetSampleRate * 65) / 1000).coerceAtLeast(1)
            val totalSamples = decodedClips.sumOf { it.size } + gapSamples * (decodedClips.size - 1)
            val stitched = ShortArray(totalSamples)
            var offset = 0
            for (i in decodedClips.indices) {
                val part = decodedClips[i]
                System.arraycopy(part, 0, stitched, offset, part.size)
                offset += part.size
                if (i < decodedClips.lastIndex) {
                    offset += gapSamples
                }
            }

            if (released || token != sequenceToken) return true

            val minBuf = AudioTrack.getMinBufferSize(
                targetSampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(targetSampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf * 2)
                .build()

            synchronized(lock) {
                if (released || token != sequenceToken) {
                    try { track.release() } catch (_: Throwable) {}
                    return true
                }
                activeAudioTrack = track
            }

            try {
                track.setVolume(volume)
                try {
                    track.playbackParams = PlaybackParams().setSpeed(speechRate.coerceIn(0.6f, 1.8f))
                } catch (_: Throwable) {
                }
                track.play()

                val chunkSize = 2048
                var cursor = 0
                while (cursor < stitched.size && !released && token == sequenceToken) {
                    val toWrite = minOf(chunkSize, stitched.size - cursor)
                    val written = track.write(stitched, cursor, toWrite)
                    if (written <= 0) break
                    cursor += written
                }

                // Wait briefly for remaining audio buffer to drain cleanly unless interrupted
                if (!released && token == sequenceToken) {
                    try {
                        Thread.sleep(160L)
                    } catch (_: InterruptedException) {
                    }
                }
            } finally {
                synchronized(lock) {
                    if (activeAudioTrack === track) {
                        activeAudioTrack = null
                    }
                    if (token == sequenceToken) {
                        isSequencePlaying = false
                    }
                }
                try { track.stop() } catch (_: Throwable) {}
                try { track.release() } catch (_: Throwable) {}
            }
            return true
        } catch (_: Throwable) {
            synchronized(lock) {
                if (token == sequenceToken) {
                    isSequencePlaying = false
                }
            }
            return false
        }
    }

    private data class DecodedPcm(val samples: ShortArray, val sampleRate: Int)

    private fun decodeMp3ToMonoPcm(resId: Int): DecodedPcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val afd = try {
            appContext.resources.openRawResourceFd(resId)
        } catch (_: Throwable) {
            null
        } ?: return null

        return try {
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                24000
            }
            var channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val pcmBytes = ByteArrayOutputStream(32768)
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var safetyLoops = 0

            while (!outputDone && safetyLoops++ < 4000) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            pcmBytes.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
            }

            val raw = pcmBytes.toByteArray()
            if (raw.size < 4) return null
            val shortBuf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val totalShorts = shortBuf.remaining()
            val allShorts = ShortArray(totalShorts)
            shortBuf.get(allShorts)

            val mono = if (channelCount == 2) {
                ShortArray(totalShorts / 2) { i ->
                    ((allShorts[i * 2].toInt() + allShorts[i * 2 + 1].toInt()) / 2).toShort()
                }
            } else {
                allShorts
            }
            DecodedPcm(mono, sampleRate)
        } catch (_: Throwable) {
            null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
            try { afd.close() } catch (_: Throwable) {}
        }
    }

    private fun trimSilenceAndFade(samples: ShortArray, sampleRate: Int): ShortArray {
        if (samples.isEmpty()) return samples
        // Use a very gentle noise-floor threshold (~ -51 dBFS) and generous pads so quiet Thai
        // final stop consonants like "-พ" in "ภาพ" are NEVER clipped into "ผ้า".
        val threshold = 95
        var start = 0
        while (start < samples.size && abs(samples[start].toInt()) < threshold) {
            start++
        }
        var end = samples.size - 1
        while (end > start && abs(samples[end].toInt()) < threshold) {
            end--
        }
        if (start >= end) return ShortArray(0)

        val leadPad = (sampleRate * 35) / 1000  // 35ms lead-in preserves soft initial stops
        val tailPad = (sampleRate * 48) / 1000  // 48ms tail preserves soft final "-พ/-ต/-ก"
        val from = (start - leadPad).coerceAtLeast(0)
        val to = (end + tailPad).coerceAtMost(samples.size - 1)
        val trimmed = samples.copyOfRange(from, to + 1)

        // Only compress genuinely long dead pauses (> 220ms at < 80 amplitude) down to 115ms
        val out = compressLongInternalSilence(trimmed, sampleRate, threshold = 80)

        val fadeLen = minOf(80, out.size / 6)
        for (i in 0 until fadeLen) {
            val factor = i.toFloat() / fadeLen
            out[i] = (out[i] * factor).toInt().toShort()
            out[out.size - 1 - i] = (out[out.size - 1 - i] * factor).toInt().toShort()
        }
        return out
    }

    private fun compressLongInternalSilence(
        samples: ShortArray,
        sampleRate: Int,
        threshold: Int
    ): ShortArray {
        val maxKeepSilent = (sampleRate * 115) / 1000    // keep natural 115ms breath
        val triggerSilent = (sampleRate * 220) / 1000    // only compress long > 220ms silences
        val result = ShortArray(samples.size)
        var outPos = 0
        var i = 0
        while (i < samples.size) {
            if (abs(samples[i].toInt()) < threshold) {
                var j = i
                while (j < samples.size && abs(samples[j].toInt()) < threshold) {
                    j++
                }
                val runLen = j - i
                val copyLen = if (runLen > triggerSilent) maxKeepSilent else runLen
                System.arraycopy(samples, i, result, outPos, copyLen)
                outPos += copyLen
                i = j
            } else {
                result[outPos++] = samples[i++]
            }
        }
        return if (outPos == samples.size) result else result.copyOf(outPos)
    }

    private fun playIndexLocked(
        resIds: List<Int>,
        index: Int,
        volume: Float,
        speechRate: Float,
        token: Long
    ): Boolean {
        if (released || token != sequenceToken || index >= resIds.size) return false
        return try {
            val afd = appContext.resources.openRawResourceFd(resIds[index]) ?: return false
            val player = MediaPlayer()
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()

                player.prepare()
                player.setVolume(volume, volume)
                try {
                    val safeSpeed = speechRate.coerceIn(0.6f, 1.8f)
                    player.playbackParams = PlaybackParams().setSpeed(safeSpeed)
                } catch (_: Throwable) {
                }

                player.setOnCompletionListener { mp ->
                    synchronized(lock) {
                        if (activePlayer === mp) {
                            activePlayer = null
                        }
                        try {
                            mp.release()
                        } catch (_: Throwable) {
                        }
                        if (!released && token == sequenceToken && index + 1 < resIds.size) {
                            playIndexLocked(resIds, index + 1, volume, speechRate, token)
                        }
                    }
                }

                player.setOnErrorListener { mp, _, _ ->
                    synchronized(lock) {
                        if (activePlayer === mp) {
                            activePlayer = null
                        }
                        try {
                            mp.release()
                        } catch (_: Throwable) {
                        }
                    }
                    true
                }

                activePlayer = player
                player.start()
                true
            } catch (_: Throwable) {
                try {
                    afd.close()
                } catch (_: Throwable) {
                }
                try {
                    player.release()
                } catch (_: Throwable) {
                }
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun isPlaying(): Boolean = synchronized(lock) {
        if (isSequencePlaying) return true
        try {
            activePlayer?.isPlaying == true
        } catch (_: Throwable) {
            false
        }
    }

    fun stop() {
        synchronized(lock) {
            sequenceToken++
            stopLocked()
        }
    }

    fun release() {
        synchronized(lock) {
            released = true
            sequenceToken++
            stopLocked()
        }
        sequenceExecutor.shutdownNow()
    }

    private fun stopLocked() {
        isSequencePlaying = false
        val track = activeAudioTrack
        activeAudioTrack = null
        if (track != null) {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Throwable) {
            }
        }
        val current = activePlayer ?: return
        activePlayer = null
        try {
            if (current.isPlaying) {
                current.stop()
            }
        } catch (_: Throwable) {
        }
        try {
            current.release()
        } catch (_: Throwable) {
        }
    }
}
