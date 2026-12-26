import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { MsEdgeTTS, OUTPUT_FORMAT } from "msedge-tts";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const OUT_DIR = process.argv[2]
  ? path.resolve(process.argv[2])
  : path.resolve(__dirname, "..", "app", "src", "main", "res", "raw");

fs.mkdirSync(OUT_DIR, { recursive: true });

const VOICE_PREMWADEE = "Microsoft Server Speech Text to Speech Voice (th-TH, PremwadeeNeural)";
const VOICE_NIWAT = "Microsoft Server Speech Text to Speech Voice (th-TH, NiwatNeural)";

// Every spoken phrase uses "รูป" instead of "ภาพ" so Thai Neural TTS never softens "-พ" into "ผ้า".
const COMMON_PHRASES = {
  no_face: "ไม่พบใบหน้า ลองหันกล้องเข้าหาใบหน้าช้าๆ",
  too_close: "ถอยกล้องออกไปเล็กน้อย",
  too_far: "ขยับกล้องเข้ามาใกล้ขึ้น",
  move_left: "ขยับกล้องไปทางซ้าย",
  move_right: "ขยับกล้องไปทางขวา",
  move_up: "ยกกล้องขึ้น",
  move_down: "ลดกล้องลง",
  move_left_up: "ขยับกล้องไปทางซ้าย และยกกล้องขึ้น",
  move_left_down: "ขยับกล้องไปทางซ้าย และลดกล้องลง",
  move_right_up: "ขยับกล้องไปทางขวา และยกกล้องขึ้น",
  move_right_down: "ขยับกล้องไปทางขวา และลดกล้องลง",
  turn_face_straight: "หันหน้าให้ตรงกล้อง",
  straighten_camera: "ตั้งกล้องให้ตรง",
  aligned_holding: "ใบหน้าตรงแล้ว ถือกล้องนิ่งๆ",
  auto_capture_now: "ตรงแล้ว กำลังถ่ายรูป",
  // v3.0 Countdown, Lighting & Group
  count_3: "สาม",
  count_2: "สอง",
  count_1: "หนึ่ง",
  low_light: "แสงมืดเกินไป ลองหันเข้าหาแสงหรือเปิดแฟลช",
  group_2: "พบสองคน",
  group_3: "พบสามคน",
  group_4: "พบสี่คน",
  group_many: "พบหลายคน",
  group_step_back: "ถอยกล้องออกไปเล็กน้อย เพื่อให้ครบทุกคน",
  group_edge_left: "มีคนอยู่ชิดขอบซ้าย ขยับกล้องไปทางซ้าย",
  group_edge_right: "มีคนอยู่ชิดขอบขวา ขยับกล้องไปทางขวา",
  group_aligned_holding: "ครบทุกคนแล้ว ถือกล้องนิ่งๆ",
  // v4.2 Photo Quality & AI Editor Building Blocks
  q_no_face: "ไม่พบใบหน้าในรูปนี้",
  q_one_person: "พบหนึ่งคน",
  q_aligned_good: "ใบหน้าอยู่ตรงกลางสวยงาม",
  q_aligned_off: "ใบหน้าไม่อยู่กึ่งกลางเล็กน้อย",
  q_light_good: "แสงสว่างกำลังดี",
  q_light_dark: "แสงค่อนข้างมืด",
  q_light_bright: "แสงค่อนข้างจ้า",
  q_sharp_good: "รูปคมชัด",
  q_sharp_blur: "รูปนี้อาจเบลอเล็กน้อย",
  q_smiling: "รอยยิ้มสวยงาม",
  q_eyes_open: "ลืมตาชัดเจน",
  q_eyes_closed: "อาจมีคนหลับตาอยู่ในรูปนี้",
  ed_diag_backlit: "ใบหน้ามืดกว่าพื้นหลังเนื่องจากย้อนแสง",
  ed_diag_tilted: "รูปนี้เอียงเล็กน้อย",
  ed_diag_mask_ok: "แยกพื้นหลังชัดทำหน้าชัดหลังเบลอได้",
  ed_fix_backlit: "แก้ย้อนแสงโดยเพิ่มความสว่างเฉพาะใบหน้า",
  ed_fix_bright: "เพิ่มความสว่างให้รูปสดใสขึ้น",
  ed_fix_dim: "ลดแสงจ้าลงให้รายละเอียดชัดเจนขึ้น",
  ed_fix_light_bal: "ปรับสมดุลแสงให้พอดี",
  ed_fix_wb_warm: "ปรับโทนสีให้อบอุ่นเป็นธรรมชาติ",
  ed_fix_wb_cool: "ลดโทนเหลืองให้สีผิวเป็นธรรมชาติ",
  ed_fix_sharp: "เพิ่มความคมชัด",
  ed_fix_skin: "ปรับผิวหน้าให้เนียนเป็นธรรมชาติ",
  ed_fix_blur: "เบลอพื้นหลังเบาๆ ให้ใบหน้าโดดเด่น",
  ed_fix_straight: "ปรับองศาให้ตั้งตรง",
  // v5.0 Eye-Level / Anti-Low-Angle Guidance & Review
  tilt_low_angle: "กล้องเป็นมุมเสย ยกมือถือขึ้นระดับสายตา แล้วตั้งเครื่องให้ตรง",
  tilt_high_angle: "กล้องเป็นมุมกด ลดความเอียงเครื่องลงให้ตั้งตรง",
  head_chin_down: "ก้มหน้าลงเล็กน้อย",
  head_chin_up: "เงยหน้าขึ้นเล็กน้อย",
  q_angle_eye_level: "มุมกล้องระดับสายตาสวยงาม",
  q_angle_low: "มุมกล้องค่อนข้างเสย",
  q_angle_high: "มุมกล้องค่อนข้างกด",
  // v8.0 Horizon Roll Guard
  phone_tilt_left: "มือถือเอียงซ้าย ปรับเครื่องให้ตั้งตรง",
  phone_tilt_right: "มือถือเอียงขวา ปรับเครื่องให้ตั้งตรง",
};

const FEMALE_PHRASES = {
  welcome: "แอปนี้ พัฒนาโดย ก้องกี้ วัฒนา พร้อมนำทางถ่ายรูปแล้วค่ะ",
  voice_selected: "เลือกเสียงผู้หญิง เปรมวดี แล้วค่ะ",
  aligned_manual_ready: "ใบหน้าตรงแล้ว กดปุ่มถ่ายรูปได้เลยค่ะ",
  capture_success: "ถ่ายรูปสำเร็จ บันทึกลงแกลเลอรีแล้วค่ะ",
  capture_error: "ไม่สามารถบันทึกรูปได้ กรุณาลองใหม่อีกครั้งค่ะ",
  mode_auto: "เปลี่ยนเป็นโหมดถ่ายอัตโนมัติ เมื่อใบหน้าตรงแล้วจะถ่ายให้ทันทีค่ะ",
  mode_manual: "เปลี่ยนเป็นโหมดกดถ่ายเอง เมื่อใบหน้าตรงแล้วกดปุ่มถ่ายรูปได้เลยค่ะ",
  camera_front: "สลับเป็นกล้องหน้าแล้วค่ะ",
  camera_back: "สลับเป็นกล้องหลังแล้วค่ะ",
  guidance_paused: "หยุดระบบนำทางชั่วคราวค่ะ",
  guidance_resumed: "เริ่มระบบนำทางด้วยเสียงแล้วค่ะ",
  settings_open: "เปิดหน้าตั้งค่าแล้วค่ะ",
  settings_saved: "บันทึกการตั้งค่าแล้ว กลับสู่หน้ากล้องค่ะ",
  shortcuts_open: "เปิดรายการปุ่มลัดคีย์บอร์ดค่ะ",
  shortcuts_closed: "ปิดหน้าต่างปุ่มลัดแล้วค่ะ",
  test_stereo: "ทดสอบเสียงแยกซ้าย กลาง ขวา ค่ะ",
  permission_denied: "ไม่ได้รับอนุญาตใช้กล้อง กรุณากดปุ่มอนุญาตใช้กล้องค่ะ",
  detecting_wait: "กำลังตรวจจับใบหน้า กรุณารอสักครู่ค่ะ",
  flash_auto: "ตั้งแฟลชอัตโนมัติแล้วค่ะ",
  flash_on: "เปิดแฟลชแล้วค่ะ",
  flash_off: "ปิดแฟลชแล้วค่ะ",
  group_aligned_manual: "ครบทุกคนแล้ว กดปุ่มถ่ายรูปได้เลยค่ะ",
  open_eyes: "กำลังหลับตาอยู่ ลืมตาก่อนนะคะ",
  smile_prompt: "ใบหน้าตรงแล้ว ยิ้มได้เลยค่ะ",
  review_open: "เปิดหน้าดูรูปล่าสุดแล้วค่ะ",
  review_empty: "ยังไม่มีรูปที่ถ่ายไว้ค่ะ",
  review_deleted: "ลบรูปเรียบร้อยแล้วค่ะ",
  review_share: "เปิดหน้าต่างแชร์รูปค่ะ",
  editor_open: "เปิดหน้าแต่งรูปเอไอแล้ว กำลังวิเคราะห์รูปค่ะ",
  editor_ai_start: "กำลังแต่งรูปอัตโนมัติด้วยเอไอ กรุณารอสักครู่ค่ะ",
  editor_ai_done: "แต่งรูปอัตโนมัติเรียบร้อยแล้วค่ะ",
  editor_saved: "บันทึกรูปที่แต่งเป็นไฟล์ใหม่เรียบร้อยแล้ว สามารถกดแชร์ได้ทันทีค่ะ",
  editor_save_error: "ไม่สามารถบันทึกรูปที่แต่งได้ กรุณาลองใหม่อีกครั้งค่ะ",
  editor_undo: "ย้อนกลับขั้นตอนก่อนหน้าแล้วค่ะ",
  editor_reset: "คืนค่าเป็นรูปต้นฉบับแล้วค่ะ",
  editor_before: "กำลังแสดงรูปต้นฉบับก่อนแต่งค่ะ",
  editor_after: "กำลังแสดงรูปหลังแต่งค่ะ",
  editor_crop_square: "ครอปรูปสี่เหลี่ยมจัตุรัสสำหรับรูปโปรไฟล์ โดยจัดใบหน้าให้อยู่กึ่งกลางแล้วค่ะ",
  editor_crop_portrait: "ครอปรูปแนวตั้งสามต่อสี่ โดยจัดใบหน้าให้อยู่กึ่งกลางแล้วค่ะ",
  editor_crop_original: "คืนสัดส่วนรูปเป็นขนาดเดิมแล้วค่ะ",
  q_generic_ok: "รูปนี้พร้อมแชร์หรือแต่งรูปได้เลยค่ะ",
  review_first: "อยู่รูปใหม่ล่าสุดแล้วค่ะ",
  review_last: "อยู่รูปสุดท้ายแล้วค่ะ",
  ed_diag_recommend: "แนะนำให้กดปุ่มเอไอแต่งรูปอัตโนมัติค่ะ",
  ed_rot_left: "หมุนรูปไปทางซ้ายเก้าสิบองศาแล้วค่ะ",
  ed_rot_right: "หมุนรูปไปทางขวาเก้าสิบองศาแล้วค่ะ",
  ed_preset_natural: "เลือกโทนธรรมชาติแล้วค่ะ",
  ed_preset_vivid: "เลือกโทนสดใสแล้วค่ะ",
  ed_preset_warm: "เลือกโทนอบอุ่นแล้วค่ะ",
  ed_preset_bw: "เลือกโทนขาวดำคลาสสิกแล้วค่ะ",
  ed_preset_bokeh: "เลือกโทนโปรไฟล์หน้าชัดหลังเบลอแล้วค่ะ",
  ed_preset_original: "เลือกรูปต้นฉบับแล้วค่ะ",
  eye_level_on: "เปิดระบบกันมุมเสยแล้วค่ะ",
  eye_level_off: "ปิดระบบกันมุมเสยแล้วค่ะ",
  blink_off: "ปิดระบบกันหลับตาแล้วค่ะ",
  blink_back: "เปิดกันหลับตาเฉพาะกล้องหลังแล้วค่ะ",
  blink_all: "เปิดกันหลับตาทั้งกล้องหน้าและกล้องหลังแล้วค่ะ",
  smile_on: "เปิดโหมดถ่ายเมื่อยิ้มแล้วค่ะ",
  smile_off: "ปิดโหมดถ่ายเมื่อยิ้มแล้วค่ะ",
  // v7.0 Adaptive AI Beauty Mode (Female — explicitly confirms edit is ALREADY applied & ready to save)
  beauty_off: "ปิดโหมดบิวตี้และคืนผิวหน้าเป็นแบบเดิมเรียบร้อยแล้วค่ะ",
  beauty_ai: "แต่งบิวตี้เอไอลงบนรูปนี้เรียบร้อยแล้วค่ะ ปรับผิวเนียนและลดเงาใต้ตาให้เหมาะกับหน้าคุณโดยเฉพาะ ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยค่ะ",
  beauty_natural: "แต่งบิวตี้ธรรมชาติลงบนรูปนี้เรียบร้อยแล้วค่ะ ผิวเนียนใสเว้นตาและคิ้วคมชัด ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยค่ะ",
  beauty_radiant: "แต่งบิวตี้สดใสลงบนรูปนี้เรียบร้อยแล้วค่ะ หน้ากระจ่างใสและลดรอยคล้ำใต้ตาแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยค่ะ",
  beauty_glam: "แต่งบิวตี้จัดเต็มลงบนรูปนี้เรียบร้อยแล้วค่ะ ผิวเนียน เก็บกรอบหน้าเบาๆ และเติมสีปากระเรื่อแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยค่ะ",
  editor_save_hint: "ถ้าพอใจแล้วกดปุ่มบันทึกเป็นไฟล์ใหม่ได้เลยค่ะ",
  // v8.0 Framing Presets (Female)
  framing_half_body: "ตั้งกรอบรูปครึ่งตัว เห็นใบหน้าและช่วงอกแล้วค่ะ",
  framing_close_up: "ตั้งกรอบรูประยะใกล้ เน้นใบหน้าชัดเจนแล้วค่ะ",
  // v9.0 Gallery Import & Dual-Engine Auto-Straighten (Female)
  gallery_pick_open: "เปิดแกลเลอรี เลือกรูปที่ต้องการนำมาแต่งได้เลยค่ะ",
  ed_diag_tilt_left: "รูปนี้เอียงซ้าย สามารถกดปุ่มปรับรูปให้ตรงได้ค่ะ",
  ed_diag_tilt_right: "รูปนี้เอียงขวา สามารถกดปุ่มปรับรูปให้ตรงได้ค่ะ",
  ed_straighten_done: "ปรับรูปให้ตั้งตรงเรียบร้อยแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยค่ะ",
  ed_straighten_already_ok: "รูปนี้ตั้งตรงดีอยู่แล้ว ไม่ต้องปรับองศาค่ะ",
  ed_straighten_reverted: "คืนองศารูปเป็นแบบเดิมเรียบร้อยแล้วค่ะ",
  // v10.0 Object/Food Mode & Landscape/Scenery Mode (Female)
  subject_portrait: "โหมดถ่ายบุคคล พร้อมนำทางจัดตำแหน่งใบหน้าแล้วค่ะ",
  subject_object_food: "โหมดถ่ายอาหารและสิ่งของ สลับเป็นกล้องหลังแล้ว หันกล้องไปที่วัตถุช้าๆ ค่ะ",
  subject_landscape: "โหมดถ่ายวิวและสถานที่ สลับเป็นกล้องหลังมุมกว้างแล้ว ถือเครื่องให้ตรงระดับสายตาค่ะ",
  food_angle_45: "เลือกมุมถ่ายอาหารเฉียงสี่สิบห้าองศาแล้วค่ะ",
  food_angle_90: "เลือกมุมถ่ายอาหารมุมท็อปเก้าสิบองศา วางมือถือขนานพื้นโต๊ะค่ะ",
  obj_no_object: "ไม่พบสิ่งของหรืออาหาร ลองเล็งกล้องไปที่วัตถุช้าๆ ค่ะ",
  obj_too_close: "อยู่ใกล้เกินไป ยกกล้องออกห่างอีกนิดเพื่อให้เห็นครบทั้งชิ้นค่ะ",
  obj_too_far: "วัตถุอยู่ไกลไป ขยับกล้องเข้าไปใกล้ขึ้นเล็กน้อยค่ะ",
  obj_tilt_down: "ก้มกล้องลงอีกนิดให้ได้มุมถ่ายอาหารสี่สิบห้าองศาค่ะ",
  obj_tilt_up: "เงยกล้องขึ้นเล็กน้อยให้ได้มุมเฉียงสี่สิบห้าองศาค่ะ",
  obj_flatten_90: "วางมือถือให้ขนานกับพื้นโต๊ะสำหรับมุมท็อปค่ะ",
  obj_aligned_manual: "จัดกรอบวัตถุตรงสวยงามแล้ว กดปุ่มถ่ายรูปได้เลยค่ะ",
  lens_blocked: "อาจมีสิ่งกีดขวางบังเลนส์หรือมืดเกินไป ลองขยับหามุมเปิดโล่งค่ะ",
  land_too_high: "กล้องเงยขึ้นฟ้ามากเกินไป ลดมุมกล้องลงระดับสายตาค่ะ",
  land_too_low: "กล้องก้มลงพื้นมากเกินไป ยกมุมกล้องขึ้นระดับสายตาค่ะ",
  land_hold_still: "ถือกล้องให้นิ่งสักครู่ กำลังวัดระดับน้ำและโฟกัสวิวค่ะ",
  land_aligned_manual: "ระดับน้ำตรงและวิวคมชัดแล้ว กดปุ่มถ่ายรูปได้เลยค่ะ",
  scene_sky_nature: "เห็นวิวท้องฟ้าและธรรมชาติค่ะ",
  scene_water: "เห็นวิวผืนน้ำหรือทะเลค่ะ",
  scene_building: "เห็นวิวอาคารและสถานที่ค่ะ",
  scene_indoor: "เห็นบรรยากาศภายในอาคารค่ะ",
  scene_food: "เห็นอาหารและเครื่องดื่มค่ะ",
  // v10.1 Subject-aware Photo Summary & AI Image Description (Female)
  q_subject_object: "รูปสิ่งของและวัตถุทั่วไปค่ะ",
  q_subject_landscape: "รูปวิวและสถานที่ค่ะ",
  q_framed_good: "จัดกรอบและองศาสวยงามค่ะ",
  ai_desc_sending: "กำลังส่งรูปให้เอไอช่วยอธิบาย กรุณารอสักครู่ค่ะ",
  ai_desc_share_ready: "คัดลอกคำสั่งอธิบายรูปไว้แล้ว เลือกแอปเอไอเพื่อส่งรูปได้เลยค่ะ",
  // v10.2 1000-class Electronics vs Everyday Object vs Food separation (Female)
  scene_electronics: "รูปอุปกรณ์อิเล็กทรอนิกส์ค่ะ",
  scene_everyday_object: "รูปสิ่งของและของใช้ทั่วไปค่ะ",
  // v10.3 Separate Food Mode vs Object Mode (Female)
  subject_food: "โหมดถ่ายอาหาร สลับเป็นกล้องหลังแล้ว หันกล้องไปที่จานอาหารหรือเครื่องดื่มช้าๆ ค่ะ",
  subject_object: "โหมดถ่ายสิ่งของ สลับเป็นกล้องหลังแล้ว หันกล้องไปที่สิ่งของตรงหน้าได้เลยค่ะ",
  obj_no_food: "ไม่พบจานอาหารหรือเครื่องดื่ม ลองเล็งกล้องไปที่อาหารช้าๆ ค่ะ",
  obj_no_item: "ไม่พบสิ่งของตรงหน้า ลองหันกล้องไปที่สิ่งของช้าๆ ค่ะ",
};

const MALE_PHRASES = {
  welcome: "แอปนี้ พัฒนาโดย ก้องกี้ วัฒนา พร้อมนำทางถ่ายรูปแล้วครับ",
  voice_selected: "เลือกเสียงผู้ชาย นิวัฒน์ แล้วครับ",
  aligned_manual_ready: "ใบหน้าตรงแล้ว กดปุ่มถ่ายรูปได้เลยครับ",
  capture_success: "ถ่ายรูปสำเร็จ บันทึกลงแกลเลอรีแล้วครับ",
  capture_error: "ไม่สามารถบันทึกรูปได้ กรุณาลองใหม่อีกครั้งครับ",
  mode_auto: "เปลี่ยนเป็นโหมดถ่ายอัตโนมัติ เมื่อใบหน้าตรงแล้วจะถ่ายให้ทันทีครับ",
  mode_manual: "เปลี่ยนเป็นโหมดกดถ่ายเอง เมื่อใบหน้าตรงแล้วกดปุ่มถ่ายรูปได้เลยครับ",
  camera_front: "สลับเป็นกล้องหน้าแล้วครับ",
  camera_back: "สลับเป็นกล้องหลังแล้วครับ",
  guidance_paused: "หยุดระบบนำทางชั่วคราวครับ",
  guidance_resumed: "เริ่มระบบนำทางด้วยเสียงแล้วครับ",
  settings_open: "เปิดหน้าตั้งค่าแล้วครับ",
  settings_saved: "บันทึกการตั้งค่าแล้ว กลับสู่หน้ากล้องครับ",
  shortcuts_open: "เปิดรายการปุ่มลัดคีย์บอร์ดครับ",
  shortcuts_closed: "ปิดหน้าต่างปุ่มลัดแล้วครับ",
  test_stereo: "ทดสอบเสียงแยกซ้าย กลาง ขวา ครับ",
  permission_denied: "ไม่ได้รับอนุญาตใช้กล้อง กรุณากดปุ่มอนุญาตใช้กล้องครับ",
  detecting_wait: "กำลังตรวจจับใบหน้า กรุณารอสักครู่ครับ",
  flash_auto: "ตั้งแฟลชอัตโนมัติแล้วครับ",
  flash_on: "เปิดแฟลชแล้วครับ",
  flash_off: "ปิดแฟลชแล้วครับ",
  group_aligned_manual: "ครบทุกคนแล้ว กดปุ่มถ่ายรูปได้เลยครับ",
  open_eyes: "กำลังหลับตาอยู่ ลืมตาก่อนนะครับ",
  smile_prompt: "ใบหน้าตรงแล้ว ยิ้มได้เลยครับ",
  review_open: "เปิดหน้าดูรูปล่าสุดแล้วครับ",
  review_empty: "ยังไม่มีรูปที่ถ่ายไว้ครับ",
  review_deleted: "ลบรูปเรียบร้อยแล้วครับ",
  review_share: "เปิดหน้าต่างแชร์รูปครับ",
  editor_open: "เปิดหน้าแต่งรูปเอไอแล้ว กำลังวิเคราะห์รูปครับ",
  editor_ai_start: "กำลังแต่งรูปอัตโนมัติด้วยเอไอ กรุณารอสักครู่ครับ",
  editor_ai_done: "แต่งรูปอัตโนมัติเรียบร้อยแล้วครับ",
  editor_saved: "บันทึกรูปที่แต่งเป็นไฟล์ใหม่เรียบร้อยแล้ว สามารถกดแชร์ได้ทันทีครับ",
  editor_save_error: "ไม่สามารถบันทึกรูปที่แต่งได้ กรุณาลองใหม่อีกครั้งครับ",
  editor_undo: "ย้อนกลับขั้นตอนก่อนหน้าแล้วครับ",
  editor_reset: "คืนค่าเป็นรูปต้นฉบับแล้วครับ",
  editor_before: "กำลังแสดงรูปต้นฉบับก่อนแต่งครับ",
  editor_after: "กำลังแสดงรูปหลังแต่งครับ",
  editor_crop_square: "ครอปรูปสี่เหลี่ยมจัตุรัสสำหรับรูปโปรไฟล์ โดยจัดใบหน้าให้อยู่กึ่งกลางแล้วครับ",
  editor_crop_portrait: "ครอปรูปแนวตั้งสามต่อสี่ โดยจัดใบหน้าให้อยู่กึ่งกลางแล้วครับ",
  editor_crop_original: "คืนสัดส่วนรูปเป็นขนาดเดิมแล้วครับ",
  q_generic_ok: "รูปนี้พร้อมแชร์หรือแต่งรูปได้เลยครับ",
  review_first: "อยู่รูปใหม่ล่าสุดแล้วครับ",
  review_last: "อยู่รูปสุดท้ายแล้วครับ",
  ed_diag_recommend: "แนะนำให้กดปุ่มเอไอแต่งรูปอัตโนมัติครับ",
  ed_rot_left: "หมุนรูปไปทางซ้ายเก้าสิบองศาแล้วครับ",
  ed_rot_right: "หมุนรูปไปทางขวาเก้าสิบองศาแล้วครับ",
  ed_preset_natural: "เลือกโทนธรรมชาติแล้วครับ",
  ed_preset_vivid: "เลือกโทนสดใสแล้วครับ",
  ed_preset_warm: "เลือกโทนอบอุ่นแล้วครับ",
  ed_preset_bw: "เลือกโทนขาวดำคลาสสิกแล้วครับ",
  ed_preset_bokeh: "เลือกโทนโปรไฟล์หน้าชัดหลังเบลอแล้วครับ",
  ed_preset_original: "เลือกรูปต้นฉบับแล้วครับ",
  eye_level_on: "เปิดระบบกันมุมเสยแล้วครับ",
  eye_level_off: "ปิดระบบกันมุมเสยแล้วครับ",
  blink_off: "ปิดระบบกันหลับตาแล้วครับ",
  blink_back: "เปิดกันหลับตาเฉพาะกล้องหลังแล้วครับ",
  blink_all: "เปิดกันหลับตาทั้งกล้องหน้าและกล้องหลังแล้วครับ",
  smile_on: "เปิดโหมดถ่ายเมื่อยิ้มแล้วครับ",
  smile_off: "ปิดโหมดถ่ายเมื่อยิ้มแล้วครับ",
  // v7.0 Adaptive AI Beauty Mode (Male — explicitly confirms edit is ALREADY applied & ready to save)
  beauty_off: "ปิดโหมดบิวตี้และคืนผิวหน้าเป็นแบบเดิมเรียบร้อยแล้วครับ",
  beauty_ai: "แต่งบิวตี้เอไอลงบนรูปนี้เรียบร้อยแล้วครับ ปรับผิวเนียนและลดเงาใต้ตาให้เหมาะกับหน้าคุณโดยเฉพาะ ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยครับ",
  beauty_natural: "แต่งบิวตี้ธรรมชาติลงบนรูปนี้เรียบร้อยแล้วครับ ผิวเนียนใสเว้นตาและคิ้วคมชัด ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยครับ",
  beauty_radiant: "แต่งบิวตี้สดใสลงบนรูปนี้เรียบร้อยแล้วครับ หน้ากระจ่างใสและลดรอยคล้ำใต้ตาแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยครับ",
  beauty_glam: "แต่งบิวตี้จัดเต็มลงบนรูปนี้เรียบร้อยแล้วครับ ผิวเนียน เก็บกรอบหน้าเบาๆ และเติมสีปากระเรื่อแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยครับ",
  editor_save_hint: "ถ้าพอใจแล้วกดปุ่มบันทึกเป็นไฟล์ใหม่ได้เลยครับ",
  // v8.0 Framing Presets (Male)
  framing_half_body: "ตั้งกรอบรูปครึ่งตัว เห็นใบหน้าและช่วงอกแล้วครับ",
  framing_close_up: "ตั้งกรอบรูประยะใกล้ เน้นใบหน้าชัดเจนแล้วครับ",
  // v9.0 Gallery Import & Dual-Engine Auto-Straighten (Male)
  gallery_pick_open: "เปิดแกลเลอรี เลือกรูปที่ต้องการนำมาแต่งได้เลยครับ",
  ed_diag_tilt_left: "รูปนี้เอียงซ้าย สามารถกดปุ่มปรับรูปให้ตรงได้ครับ",
  ed_diag_tilt_right: "รูปนี้เอียงขวา สามารถกดปุ่มปรับรูปให้ตรงได้ครับ",
  ed_straighten_done: "ปรับรูปให้ตั้งตรงเรียบร้อยแล้ว ถ้าพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลยครับ",
  ed_straighten_already_ok: "รูปนี้ตั้งตรงดีอยู่แล้ว ไม่ต้องปรับองศาครับ",
  ed_straighten_reverted: "คืนองศารูปเป็นแบบเดิมเรียบร้อยแล้วครับ",
  // v10.0 Object/Food Mode & Landscape/Scenery Mode (Male)
  subject_portrait: "โหมดถ่ายบุคคล พร้อมนำทางจัดตำแหน่งใบหน้าแล้วครับ",
  subject_object_food: "โหมดถ่ายอาหารและสิ่งของ สลับเป็นกล้องหลังแล้ว หันกล้องไปที่วัตถุช้าๆ ครับ",
  subject_landscape: "โหมดถ่ายวิวและสถานที่ สลับเป็นกล้องหลังมุมกว้างแล้ว ถือเครื่องให้ตรงระดับสายตาครับ",
  food_angle_45: "เลือกมุมถ่ายอาหารเฉียงสี่สิบห้าองศาแล้วครับ",
  food_angle_90: "เลือกมุมถ่ายอาหารมุมท็อปเก้าสิบองศา วางมือถือขนานพื้นโต๊ะครับ",
  obj_no_object: "ไม่พบสิ่งของหรืออาหาร ลองเล็งกล้องไปที่วัตถุช้าๆ ครับ",
  obj_too_close: "อยู่ใกล้เกินไป ยกกล้องออกห่างอีกนิดเพื่อให้เห็นครบทั้งชิ้นครับ",
  obj_too_far: "วัตถุอยู่ไกลไป ขยับกล้องเข้าไปใกล้ขึ้นเล็กน้อยครับ",
  obj_tilt_down: "ก้มกล้องลงอีกนิดให้ได้มุมถ่ายอาหารสี่สิบห้าองศาครับ",
  obj_tilt_up: "เงยกล้องขึ้นเล็กน้อยให้ได้มุมเฉียงสี่สิบห้าองศาครับ",
  obj_flatten_90: "วางมือถือให้ขนานกับพื้นโต๊ะสำหรับมุมท็อปครับ",
  obj_aligned_manual: "จัดกรอบวัตถุตรงสวยงามแล้ว กดปุ่มถ่ายรูปได้เลยครับ",
  lens_blocked: "อาจมีสิ่งกีดขวางบังเลนส์หรือมืดเกินไป ลองขยับหามุมเปิดโล่งครับ",
  land_too_high: "กล้องเงยขึ้นฟ้ามากเกินไป ลดมุมกล้องลงระดับสายตาครับ",
  land_too_low: "กล้องก้มลงพื้นมากเกินไป ยกมุมกล้องขึ้นระดับสายตาครับ",
  land_hold_still: "ถือกล้องให้นิ่งสักครู่ กำลังวัดระดับน้ำและโฟกัสวิวครับ",
  land_aligned_manual: "ระดับน้ำตรงและวิวคมชัดแล้ว กดปุ่มถ่ายรูปได้เลยครับ",
  scene_sky_nature: "เห็นวิวท้องฟ้าและธรรมชาติครับ",
  scene_water: "เห็นวิวผืนน้ำหรือทะเลครับ",
  scene_building: "เห็นวิวอาคารและสถานที่ครับ",
  scene_indoor: "เห็นบรรยากาศภายในอาคารครับ",
  scene_food: "เห็นอาหารและเครื่องดื่มครับ",
  // v10.1 Subject-aware Photo Summary & AI Image Description (Male)
  q_subject_object: "รูปสิ่งของและวัตถุทั่วไปครับ",
  q_subject_landscape: "รูปวิวและสถานที่ครับ",
  q_framed_good: "จัดกรอบและองศาสวยงามครับ",
  ai_desc_sending: "กำลังส่งรูปให้เอไอช่วยอธิบาย กรุณารอสักครู่ครับ",
  ai_desc_share_ready: "คัดลอกคำสั่งอธิบายรูปไว้แล้ว เลือกแอปเอไอเพื่อส่งรูปได้เลยครับ",
  // v10.2 1000-class Electronics vs Everyday Object vs Food separation (Male)
  scene_electronics: "รูปอุปกรณ์อิเล็กทรอนิกส์ครับ",
  scene_everyday_object: "รูปสิ่งของและของใช้ทั่วไปครับ",
  // v10.3 Separate Food Mode vs Object Mode (Male)
  subject_food: "โหมดถ่ายอาหาร สลับเป็นกล้องหลังแล้ว หันกล้องไปที่จานอาหารหรือเครื่องดื่มช้าๆ ครับ",
  subject_object: "โหมดถ่ายสิ่งของ สลับเป็นกล้องหลังแล้ว หันกล้องไปที่สิ่งของตรงหน้าได้เลยครับ",
  obj_no_food: "ไม่พบจานอาหารหรือเครื่องดื่ม ลองเล็งกล้องไปที่อาหารช้าๆ ครับ",
  obj_no_item: "ไม่พบสิ่งของตรงหน้า ลองหันกล้องไปที่สิ่งของช้าๆ ครับ",
};

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function synthOnce(voiceName, job) {
  const tts = new MsEdgeTTS({ connectionTimeoutMs: 6000, synthesisTimeoutMs: 8000 });
  try {
    const buf = await Promise.race([
      (async () => {
        await tts.setMetadata(voiceName, OUTPUT_FORMAT.AUDIO_24KHZ_48KBITRATE_MONO_MP3, {
          voiceLocale: "th-TH",
        });
        const { audioStream } = tts.toStream(job.text, {
          rate: "+0%",
          volume: "+0%",
          pitch: "+0Hz",
        });
        const chunks = [];
        await new Promise((resolve, reject) => {
          audioStream.on("data", (chunk) => chunks.push(chunk));
          audioStream.on("end", resolve);
          audioStream.on("error", reject);
        });
        return Buffer.concat(chunks);
      })(),
      new Promise((_, reject) => setTimeout(() => reject(new Error("tts timeout")), 9000)),
    ]);
    if (buf.length <= 1000) {
      throw new Error(`Audio too small (${buf.length} bytes)`);
    }
    fs.writeFileSync(job.outPath, buf);
    console.log(`OK: ${path.basename(job.outPath)} (${buf.length} bytes)`);
    return true;
  } catch {
    return false;
  } finally {
    try { tts.close(); } catch {}
  }
}

async function runPool(voiceName, jobs, concurrency = 2) {
  let cursor = 0;
  async function worker() {
    while (cursor < jobs.length) {
      const idx = cursor++;
      const job = jobs[idx];
      if (fs.existsSync(job.outPath) && fs.statSync(job.outPath).size > 1000) {
        continue;
      }
      for (let attempt = 1; attempt <= 2; attempt++) {
        const ok = await synthOnce(voiceName, job);
        if (ok) break;
        await sleep(350);
      }
    }
  }
  await Promise.all(Array.from({ length: concurrency }, () => worker()));
}

async function main() {
  const femaleJobs = Object.entries({ ...COMMON_PHRASES, ...FEMALE_PHRASES }).map(([key, text]) => ({
    text,
    outPath: path.join(OUT_DIR, `voice_f_${key}.mp3`),
  }));
  const maleJobs = Object.entries({ ...COMMON_PHRASES, ...MALE_PHRASES }).map(([key, text]) => ({
    text,
    outPath: path.join(OUT_DIR, `voice_m_${key}.mp3`),
  }));
  const allJobs = [...femaleJobs, ...maleJobs];

  for (let round = 1; round <= 60; round++) {
    const fRem = femaleJobs.filter((j) => !(fs.existsSync(j.outPath) && fs.statSync(j.outPath).size > 1000));
    const mRem = maleJobs.filter((j) => !(fs.existsSync(j.outPath) && fs.statSync(j.outPath).size > 1000));
    if (fRem.length === 0 && mRem.length === 0) break;
    console.log(`--- Round ${round}: Premwadee=${fRem.length}, Niwat=${mRem.length} remaining ---`);
    if (mRem.length > 0) await runPool(VOICE_NIWAT, mRem, 4);
    if (fRem.length > 0) await runPool(VOICE_PREMWADEE, fRem, 6);
    await sleep(200);
  }

  const ready = allJobs.filter((j) => fs.existsSync(j.outPath) && fs.statSync(j.outPath).size > 1000);
  const totalKb = ready.reduce((sum, j) => sum + fs.statSync(j.outPath).size, 0) / 1024;
  console.log(`\nDONE: ${ready.length}/${allJobs.length} Premwadee & Niwat neural clips ready! Total: ${totalKb.toFixed(1)} KB`);
  if (ready.length < allJobs.length) {
    process.exit(1);
  }
  process.exit(0);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
