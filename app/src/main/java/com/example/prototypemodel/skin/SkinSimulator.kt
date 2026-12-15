package com.example.prototypemodel.skin

import android.content.Context
import android.graphics.Bitmap
import com.example.prototypemodel.aging.AgingModelHandler
import com.example.prototypemodel.aging.FaceAligner
import com.example.prototypemodel.skin.feature.MoistureFeature
import com.example.prototypemodel.skin.feature.SkinFeature

/**
 * Handover skin pipeline (`ANDROID_HANDOVER.md` §1), split so that aging and the per-trouble layer
 * are separate steps. The flow is: capture → **age once** ([ageBase]) → branch into a trouble layer
 * ([applyTrouble]) vs. the un-troubled base. Both branches share the SAME aged face, so the only
 * difference between the result images is the skin trouble itself.
 *
 *   aligned → SAM(`+5` base) ──┬─ (no trouble) ──────────────────────────── base aged face
 *                              └─ applyTrouble:
 *                                   - aging family (wrinkle): SAM again with extra years
 *                                   - color/texture family: procedural Kotlin on the base aged face
 *
 * Years-ahead is fixed to the reference `base_delta = 5` (the UI only collects current age). All
 * returned bitmaps are in the SAME aligned-square space as [aligned256], ready for
 * [com.example.prototypemodel.aging.FaceAligner.pasteBack].
 */
object SkinSimulator {

    /** @return the base aged face (no trouble): `aligned → SAM(currentAge + 5)`. The "노화만" base
     *  shared by the left (trouble) and right (alleviated) slots. */
    fun ageBase(handler: AgingModelHandler, aligned256: Bitmap, currentAge: Float): Bitmap {
        val baseAge = (currentAge + SkinType.BASE_DELTA).coerceIn(0f, 100f)
        return if (handler.acceptsTargetAge) handler.ageAt(aligned256, baseAge) else handler.age(aligned256)
    }

    /**
     * Applies the procedural [MoistureFeature] (hydrated/dewy look) to an aged face. Used to build the
     * alleviated (완화) slot — `노화 + Moisture 알고리즘`, which CodeFormer then restores into the final
     * `노화 + Moisture + 완화모델`. Returns a NEW bitmap, except when the face/landmarks can't be
     * resolved, in which case [aged] is returned unchanged (caller compares identity before recycling).
     * [aged] is never mutated or recycled here.
     */
    fun moisturize(context: Context, aged: Bitmap): Bitmap = MoistureFeature.apply(context, aged)

    /**
     * Applies the selected [type] trouble on top of the [baseAged] face and returns a NEW bitmap.
     *  - **aging family** (wrinkle): re-runs the model further into the future (base + delta).
     *  - **color/texture family**: tone-matches the base to the original crop (so the feature tint
     *    survives paste-back), then applies the procedural feature.
     *
     * [baseAged] is neither mutated nor recycled — the caller still owns it (it also feeds the
     * un-troubled / alleviated branch).
     */
    fun applyTrouble(
        context: Context,
        handler: AgingModelHandler,
        baseAged: Bitmap,
        aligned256: Bitmap,
        currentAge: Float,
        type: SkinType,
    ): Bitmap {
        if (type.isAging) {
            val target = (currentAge + SkinType.BASE_DELTA + type.agingDelta!!).coerceIn(0f, 100f)
            return if (handler.acceptsTargetAge) handler.ageAt(aligned256, target) else handler.age(aligned256)
        }

        // Color/texture family: work on a tone-corrected COPY so the shared [baseAged] is untouched.
        val corrected = FaceAligner.toneMatch(baseAged, aligned256)
        val feature = SkinFeature.forType(type) ?: return corrected
        val out = feature.apply(context, corrected)
        if (out !== corrected) corrected.recycle()
        return out
    }
}
