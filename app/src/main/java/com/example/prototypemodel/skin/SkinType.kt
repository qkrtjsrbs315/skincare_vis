package com.example.prototypemodel.skin

/**
 * The 6 skin simulations from the handover pipeline.
 *
 * Two families (see `ANDROID_HANDOVER.md` §1):
 *  - **aging family** ([agingDelta] != null): re-run the SAM model with extra years on top of the
 *    `+5` base (moisture +15, wrinkle +30).
 *  - **color/texture family** ([agingDelta] == null): procedural Kotlin code applied to the base
 *    aged face (melanin, sebum, sensitivity, pore&acne).
 *
 * @property id    matches the Python `skin_type` string.
 * @property label short UI chip label (English, matching the reference mock).
 */
enum class SkinType(val id: String, val label: String, val agingDelta: Float?) {
    // Moisture is procedural (a hydrated/dewy look) rather than the handover's +15 aging, so the
    // result is visibly a moisture change and distinct from Wrinkle. See [MoistureFeature].
    MOISTURE_ELASTICITY("moisture_elasticity", "Moisture", null),
    WRINKLE("wrinkle", "Wrinkle", 10f),
    MELANIN("melanin", "Melanin", null),
    SEBUM("sebum", "Sebum", null),
    SENSITIVITY("sensitivity", "Sensitivity", null),
    PORE_ACNE("pore_acne", "Pore & Acne", null);

    val isAging: Boolean get() = agingDelta != null

    companion object {
        /**
         * 모든 스킨 타입 이전에 적용되는 기본 노화량(년). SAM 은 절대 나이 모델이라
         * target_age = currentAge + BASE_DELTA 로 추론한다. 0/작은 값이면 20대 입력이
         * 20대로 재합성돼 "노화가 안 보이는" 문제가 생긴다("Now vs Future" 무의미).
         * 뚜렷하면서 믿을 만한 대비를 위해 +30 사용(예: 25세 → 55세).
         */
        const val BASE_DELTA = 1f

        fun fromId(id: String?): SkinType? = entries.firstOrNull { it.id == id }
    }
}
