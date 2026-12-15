package com.example.prototypemodel.skin.feature

import android.content.Context
import android.graphics.Bitmap
import com.example.prototypemodel.aging.FaceAligner
import com.example.prototypemodel.skin.LandmarkMasks
import com.example.prototypemodel.skin.Planar
import com.example.prototypemodel.skin.SkinType

/**
 * A procedural (model-free) skin feature applied to an aligned, aged face bitmap. Each returns a
 * NEW bitmap, except when the face/landmarks can't be resolved, in which case it returns [input]
 * unchanged (caller compares identity before recycling).
 */
interface SkinFeature {
    fun apply(context: Context, input: Bitmap): Bitmap

    companion object {
        /** Dispatches a color/texture [SkinType] to its implementation. Aging types have no feature. */
        fun forType(type: SkinType): SkinFeature? = when (type) {
            SkinType.MOISTURE_ELASTICITY -> MoistureFeature
            SkinType.MELANIN -> MelaninFeature
            SkinType.SEBUM -> SebumFeature
            SkinType.SENSITIVITY -> SensitivityFeature
            SkinType.PORE_ACNE -> PoreAcneFeature
            else -> null
        }
    }
}

/** Shared per-feature setup: planar pixels + landmark-derived region masks for [input]. */
internal class FeatureContext(val planar: Planar, val masks: LandmarkMasks) {
    val w: Int get() = planar.w
    val h: Int get() = planar.h
    val n: Int get() = planar.n
}

internal fun prepare(context: Context, input: Bitmap): FeatureContext? {
    val lm = FaceAligner.detectLandmarksPx(context, input) ?: return null
    val planar = Planar.from(input)
    return FeatureContext(planar, LandmarkMasks.build(lm, input.width, input.height, planar))
}
