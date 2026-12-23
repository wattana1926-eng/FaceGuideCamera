package com.faceguidecamera.app.editor

enum class CropAspect(val displayNameThai: String, val ratioWidthOverHeight: Float?) {
    ORIGINAL("สัดส่วนเดิม", null),
    SQUARE_1_1("1:1 โปรไฟล์", 1.0f),
    PORTRAIT_3_4("3:4 แนวตั้ง", 0.75f);

    fun next(): CropAspect = when (this) {
        ORIGINAL -> SQUARE_1_1
        SQUARE_1_1 -> PORTRAIT_3_4
        PORTRAIT_3_4 -> ORIGINAL
    }
}

enum class PhotoPreset(
    val displayNameThai: String,
    val descriptionThai: String
) {
    ORIGINAL("ต้นฉบับ", "ภาพเดิมไม่ปรับแต่ง"),
    NATURAL("ธรรมชาติ", "ปรับแสงและสีผิวให้ดูสดใสเป็นธรรมชาติ"),
    VIVID("สดใส", "เพิ่มสีสันและความคมชัดให้ภาพโดดเด่น"),
    WARM("อบอุ่น", "โทนอุ่นนุ่มนวล เหมาะกับภาพพอร์ตเทรต"),
    BLACK_WHITE("ขาวดำคลาสสิก", "โทนขาวดำคมชัดสไตล์คลาสสิก"),
    PORTRAIT_BOKEH("โปรไฟล์หลังเบลอ", "หน้าสว่างคมชัด พื้นหลังละลายสวยงาม");

    fun next(): PhotoPreset {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    fun applyTo(base: PhotoEditParams): PhotoEditParams = when (this) {
        ORIGINAL -> PhotoEditParams()
        NATURAL -> base.copy(
            preset = this,
            brightness = 8,
            faceRelight = 12,
            contrast = 10,
            saturation = 8,
            warmth = 4,
            sharpness = 25,
            skinSmooth = 15,
            backgroundBlur = 0
        )
        VIVID -> base.copy(
            preset = this,
            brightness = 10,
            faceRelight = 10,
            contrast = 18,
            saturation = 26,
            warmth = 2,
            sharpness = 35,
            skinSmooth = 10,
            backgroundBlur = 0
        )
        WARM -> base.copy(
            preset = this,
            brightness = 6,
            faceRelight = 10,
            contrast = 8,
            saturation = 10,
            warmth = 18,
            sharpness = 20,
            skinSmooth = 20,
            backgroundBlur = 0
        )
        BLACK_WHITE -> base.copy(
            preset = this,
            brightness = 4,
            faceRelight = 12,
            contrast = 24,
            saturation = -100,
            warmth = 0,
            sharpness = 35,
            skinSmooth = 10,
            backgroundBlur = 0
        )
        PORTRAIT_BOKEH -> base.copy(
            preset = this,
            brightness = 6,
            faceRelight = 20,
            contrast = 12,
            saturation = 10,
            warmth = 5,
            sharpness = 30,
            skinSmooth = 25,
            backgroundBlur = 65
        )
    }
}

data class PhotoEditParams(
    val preset: PhotoPreset = PhotoPreset.ORIGINAL,
    val beautyMode: BeautyMode = BeautyMode.OFF,
    val brightness: Int = 0,          // -50 .. +50
    val faceRelight: Int = 0,         // 0 .. +50 (foreground person relighting)
    val contrast: Int = 0,            // -40 .. +40
    val saturation: Int = 0,          // -100 .. +100
    val warmth: Int = 0,              // -40 .. +40
    val sharpness: Int = 0,           // 0 .. 100
    val skinSmooth: Int = 0,          // 0 .. 100
    val backgroundBlur: Int = 0,      // 0 .. 100 (AI Portrait Bokeh)
    val rotationSteps90: Int = 0,     // 0..3 clockwise 90 deg steps
    val autoStraightenDegrees: Float = 0f, // -18..+18 degrees
    val cropAspect: CropAspect = CropAspect.ORIGINAL,
    val isAiAutoEnhanced: Boolean = false
) {
    fun isUnmodified(): Boolean =
        beautyMode == BeautyMode.OFF &&
            brightness == 0 &&
            faceRelight == 0 &&
            contrast == 0 &&
            saturation == 0 &&
            warmth == 0 &&
            sharpness == 0 &&
            skinSmooth == 0 &&
            backgroundBlur == 0 &&
            rotationSteps90 % 4 == 0 &&
            kotlin.math.abs(autoStraightenDegrees) < 0.5f &&
            cropAspect == CropAspect.ORIGINAL

    fun describeActiveEditsThai(): String {
        if (isUnmodified()) return "ยังไม่มีการปรับแต่ง เป็นภาพต้นฉบับเดิม"
        val items = mutableListOf<String>()
        if (isAiAutoEnhanced) items.add("แต่งรูปอัตโนมัติด้วยเอไอ")
        else if (preset != PhotoPreset.ORIGINAL) items.add("โทน${preset.displayNameThai}")
        if (beautyMode != BeautyMode.OFF) items.add("โหมดบิวตี้${beautyMode.displayNameThai}")

        if (faceRelight > 0) items.add("เพิ่มแสงเฉพาะใบหน้า $faceRelight เปอร์เซ็นต์")
        if (brightness != 0) {
            val dir = if (brightness > 0) "เพิ่ม" else "ลด"
            items.add("${dir}ความสว่าง ${kotlin.math.abs(brightness)} เปอร์เซ็นต์")
        }
        if (saturation == -100) items.add("ภาพขาวดำ")
        else if (saturation != 0) items.add("ปรับสีสัน $saturation")
        if (sharpness > 0) items.add("เพิ่มความคมชัด $sharpness เปอร์เซ็นต์")
        if (skinSmooth > 0) items.add("ปรับผิวเนียน $skinSmooth เปอร์เซ็นต์")
        if (backgroundBlur > 0) items.add("เบลอพื้นหลัง $backgroundBlur เปอร์เซ็นต์")
        if (kotlin.math.abs(autoStraightenDegrees) >= 1f) items.add("ปรับรูปให้ตั้งตรงแล้ว")
        if (rotationSteps90 % 4 != 0) items.add("หมุนรูป ${(rotationSteps90 % 4) * 90} องศา")
        if (cropAspect != CropAspect.ORIGINAL) items.add("ครอปแบบ${cropAspect.displayNameThai}")
        return items.joinToString(separator = " ")
    }
}
