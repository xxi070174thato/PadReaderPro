package com.padreader.core.renderer

import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
object PageColorShader {
    private const val AGSL = """
        uniform shader content;
        uniform int uMode;
        uniform float3 uBgColor;
        uniform float3 uTextColor;
        uniform int uImageCount;
        uniform float4 uImageRects[16];

        bool isInsideImage(float2 pos) {
            for (int i = 0; i < 16; i++) {
                if (i >= uImageCount) break;
                float4 r = uImageRects[i];
                if (pos.x >= r.x && pos.x <= r.z && pos.y >= r.y && pos.y <= r.w) return true;
            }
            return false;
        }

        half4 main(float2 fragCoord) {
            half4 c = content.eval(fragCoord);
            if (uMode == 0) return c;
            if (isInsideImage(fragCoord)) return (uMode == 2) ? half4(c.rgb * 0.85, c.a) : c;
            float luma = dot(float3(c.rgb), float3(0.299, 0.587, 0.114));
            if (uMode == 1) {
                float paperMask = smoothstep(0.75, 0.96, luma);
                float3 paper = mix(float3(c.rgb), uBgColor, paperMask);
                float inkMask = 1.0 - smoothstep(0.12, 0.45, luma);
                float3 result = mix(paper, uTextColor, inkMask * 0.88);
                return half4(half3(result), c.a);
            } else {
                float invLuma = 1.0 - luma;
                return half4(half3(mix(uBgColor, uTextColor, smoothstep(0.15, 0.90, invLuma))), c.a);
            }
        }
    """

    fun createRenderEffect(mode: Int, bgColor: Color, textColor: Color, imageRects: List<RectF> = emptyList()): RenderEffect {
        val shader = RuntimeShader(AGSL)
        shader.setIntUniform("uMode", mode)
        shader.setFloatUniform("uBgColor", bgColor.red, bgColor.green, bgColor.blue)
        shader.setFloatUniform("uTextColor", textColor.red, textColor.green, textColor.blue)
        val count = imageRects.size.coerceAtMost(16)
        shader.setIntUniform("uImageCount", count)
        val flat = FloatArray(16 * 4)
        for (i in 0 until count) {
            val r = imageRects[i]
            flat[i * 4] = r.left; flat[i * 4 + 1] = r.top; flat[i * 4 + 2] = r.right; flat[i * 4 + 3] = r.bottom
        }
        shader.setFloatUniform("uImageRects", flat)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }
}
