import asyncio
import sys
from pathlib import Path
import edge_tts

OUT_DIR = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res" / "raw"
OUT_DIR.mkdir(parents=True, exist_ok=True)

COMMON_PHRASES = {
    "no_face": "ไม่พบใบหน้า ลองหันกล้องเข้าหาใบหน้าช้าๆ",
    "too_close": "ถอยกล้องออกไปเล็กน้อย",
    "too_far": "ขยับกล้องเข้ามาใกล้ขึ้น",
    "move_left": "ขยับกล้องไปทางซ้าย",
    "move_right": "ขยับกล้องไปทางขวา",
    "move_up": "ยกกล้องขึ้น",
    "move_down": "ลดกล้องลง",
    "move_left_up": "ขยับกล้องไปทางซ้าย และยกกล้องขึ้น",
    "move_left_down": "ขยับกล้องไปทางซ้าย และลดกล้องลง",
    "move_right_up": "ขยับกล้องไปทางขวา และยกกล้องขึ้น",
    "move_right_down": "ขยับกล้องไปทางขวา และลดกล้องลง",
    "turn_face_straight": "หันหน้าให้ตรงกล้อง",
    "straighten_camera": "ตั้งกล้องให้ตรง",
    "aligned_holding": "ใบหน้าตรงแล้ว ถือกล้องนิ่งๆ",
    "auto_capture_now": "ตรงแล้ว กำลังถ่ายภาพ",
}

FEMALE_PHRASES = {
    "welcome": "แอปนี้ พัฒนาโดย ก้องกี้ วัฒนา พร้อมนำทางถ่ายภาพแล้วค่ะ",
    "voice_selected": "เลือกเสียงผู้หญิง เปรมวดี แล้วค่ะ",
    "aligned_manual_ready": "ใบหน้าตรงแล้ว กดปุ่มถ่ายรูปได้เลยค่ะ",
    "capture_success": "ถ่ายภาพสำเร็จ บันทึกลงแกลเลอรีแล้วค่ะ",
    "capture_error": "ไม่สามารถบันทึกภาพได้ กรุณาลองใหม่อีกครั้งค่ะ",
    "mode_auto": "เปลี่ยนเป็นโหมดถ่ายอัตโนมัติ เมื่อใบหน้าตรงแล้วจะถ่ายให้ทันทีค่ะ",
    "mode_manual": "เปลี่ยนเป็นโหมดกดถ่ายเอง เมื่อใบหน้าตรงแล้วกดปุ่มถ่ายรูปได้เลยค่ะ",
    "camera_front": "สลับเป็นกล้องหน้าแล้วค่ะ",
    "camera_back": "สลับเป็นกล้องหลังแล้วค่ะ",
    "guidance_paused": "หยุดระบบนำทางชั่วคราวค่ะ",
    "guidance_resumed": "เริ่มระบบนำทางด้วยเสียงแล้วค่ะ",
    "settings_open": "เปิดหน้าตั้งค่าแล้วค่ะ",
    "settings_saved": "บันทึกการตั้งค่าแล้ว กลับสู่หน้ากล้องค่ะ",
    "shortcuts_open": "เปิดรายการปุ่มลัดคีย์บอร์ด กดเอสเคปเพื่อปิดหน้าต่างค่ะ",
    "shortcuts_closed": "ปิดหน้าต่างปุ่มลัดแล้วค่ะ",
    "test_stereo": "ทดสอบเสียงแยกซ้าย กลาง ขวา ค่ะ",
    "permission_denied": "ไม่ได้รับอนุญาตใช้กล้อง กรุณากดปุ่มอนุญาตใช้กล้องค่ะ",
    "detecting_wait": "กำลังตรวจจับใบหน้า กรุณารอสักครู่ค่ะ",
}

MALE_PHRASES = {
    "welcome": "แอปนี้ พัฒนาโดย ก้องกี้ วัฒนา พร้อมนำทางถ่ายภาพแล้วครับ",
    "voice_selected": "เลือกเสียงผู้ชาย นิวัฒน์ แล้วครับ",
    "aligned_manual_ready": "ใบหน้าตรงแล้ว กดปุ่มถ่ายรูปได้เลยครับ",
    "capture_success": "ถ่ายภาพสำเร็จ บันทึกลงแกลเลอรีแล้วครับ",
    "capture_error": "ไม่สามารถบันทึกภาพได้ กรุณาลองใหม่อีกครั้งครับ",
    "mode_auto": "เปลี่ยนเป็นโหมดถ่ายอัตโนมัติ เมื่อใบหน้าตรงแล้วจะถ่ายให้ทันทีครับ",
    "mode_manual": "เปลี่ยนเป็นโหมดกดถ่ายเอง เมื่อใบหน้าตรงแล้วกดปุ่มถ่ายรูปได้เลยครับ",
    "camera_front": "สลับเป็นกล้องหน้าแล้วครับ",
    "camera_back": "สลับเป็นกล้องหลังแล้วครับ",
    "guidance_paused": "หยุดระบบนำทางชั่วคราวครับ",
    "guidance_resumed": "เริ่มระบบนำทางด้วยเสียงแล้วครับ",
    "settings_open": "เปิดหน้าตั้งค่าแล้วครับ",
    "settings_saved": "บันทึกการตั้งค่าแล้ว กลับสู่หน้ากล้องครับ",
    "shortcuts_open": "เปิดรายการปุ่มลัดคีย์บอร์ด กดเอสเคปเพื่อปิดหน้าต่างครับ",
    "shortcuts_closed": "ปิดหน้าต่างปุ่มลัดแล้วครับ",
    "test_stereo": "ทดสอบเสียงแยกซ้าย กลาง ขวา ครับ",
    "permission_denied": "ไม่ได้รับอนุญาตใช้กล้อง กรุณากดปุ่มอนุญาตใช้กล้องครับ",
    "detecting_wait": "กำลังตรวจจับใบหน้า กรุณารอสักครู่ครับ",
}


async def synth_one(voice_name: str, text: str, out_path: Path) -> bool:
    if out_path.exists() and out_path.stat().st_size > 1000:
        return True
    for attempt in range(1, 7):
        try:
            comm = edge_tts.Communicate(text=text, voice=voice_name)
            await comm.save(str(out_path))
            size = out_path.stat().st_size
            assert size > 1000, f"Too small: {out_path.name} ({size} bytes)"
            print(f"OK: {out_path.name} ({size} bytes)", flush=True)
            return True
        except Exception as e:
            wait_s = min(10.0, 1.5 * attempt)
            print(f"RETRY {attempt}/6 {out_path.name} ({type(e).__name__}: {e})", flush=True)
            await asyncio.sleep(wait_s)
    print(f"DEFERRED: {out_path.name}", flush=True)
    return False


async def main():
    jobs = []
    for key, text in {**COMMON_PHRASES, **FEMALE_PHRASES}.items():
        jobs.append(("th-TH-PremwadeeNeural", text, OUT_DIR / f"voice_f_{key}.mp3"))
    for key, text in {**COMMON_PHRASES, **MALE_PHRASES}.items():
        jobs.append(("th-TH-NiwatNeural", text, OUT_DIR / f"voice_m_{key}.mp3"))

    for round_num in range(1, 4):
        remaining = [(v, t, p) for v, t, p in jobs if not (p.exists() and p.stat().st_size > 1000)]
        if not remaining:
            break
        print(f"--- Round {round_num}: {len(remaining)} clips remaining ---", flush=True)
        for v, t, p in remaining:
            ok = await synth_one(v, t, p)
            await asyncio.sleep(0.45 if ok else 2.5)

    mp3s = [p for _, _, p in jobs if p.exists() and p.stat().st_size > 1000]
    total_kb = sum(p.stat().st_size for p in mp3s) / 1024.0
    print(f"\nDONE: {len(mp3s)}/{len(jobs)} Premwadee & Niwat neural clips ready! Total: {total_kb:.1f} KB", flush=True)
    if len(mp3s) < len(jobs):
        sys.exit(1)


if __name__ == "__main__":
    asyncio.run(main())
