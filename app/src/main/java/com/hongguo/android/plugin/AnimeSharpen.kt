// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.ConvolutionFunction1D
import androidx.media3.effect.SeparableConvolution
import kotlin.math.abs

/**
 * 播放器 Phase 2 · 动漫超清锐化（Anime4K Restore / Clamp 风格的轻量实现，可在设置 → 播放里开关，默认关）。
 *
 * 实现取舍（如实说明）：
 *  - 完整的 Anime4K 是带 CNN 权重、多 pass 的 GLSL 管线（Restore/Upscale 等），体积与 GPU 开销对手机播放器过重，
 *    而且中低端机在 1080p/60fps 上容易掉帧、发热，不符合「绝不拖垮帧率」的约束；
 *  - 这里用 Media3 官方 `SeparableConvolution`（Apache-2.0）做一层 3×3 可分离锐化卷积（横向 + 纵向各一次）：
 *    核为 [-a, 1 + 2a, -a]（a = 0.22），总权重和为 1，中心增强、邻域负权做反锐化掩模（Unsharp Mask），
 *    边缘对比更强、线条更干净，类似 Anime4K 的 Restore 边缘增强 + Clamp 过冲收敛效果；
 *  - 只跑 2 个 pass、每 pass 3 tap，不引入任何外部模型 / 资源文件，GL 纹理只在开关打开时由 ExoPlayer 创建；
 *    开关关闭时 ExoPlayer 完全不启用视频后期（零开销、零风险）。
 *  - 核函数自写（无第三方权重/代码），许可证兼容 GPL-3.0 + Apache-2.0。
 */
@OptIn(UnstableApi::class)
internal class AnimeSharpenEffect(private val amount: Float = DefaultAmount) : SeparableConvolution() {

    companion object {
        /** 默认锐化强度：0.22（轻度，避免动画平涂色块出现明显白边 / 噪点）。 */
        const val DefaultAmount = 0.22f
    }

    /** 3-tap 可分离锐化核：域 [-1.5, 1.5] 个源像素，采样偏移 -1 / 0 / +1 处权重为 [-a, 1+2a, -a]。 */
    override fun getConvolution(usageTimeUs: Long): ConvolutionFunction1D = object : ConvolutionFunction1D {
        override fun domainStart(): Float = -1.5f
        override fun domainEnd(): Float = 1.5f
        override fun value(x: Float): Float {
            val d = abs(x)
            return when {
                d < 0.5f -> 1f + 2f * amount
                d <= 1.5f -> -amount
                else -> 0f
            }
        }
    }

    override fun equals(other: Any?): Boolean = other is AnimeSharpenEffect && other.amount == amount
    override fun hashCode(): Int = amount.hashCode()
}
