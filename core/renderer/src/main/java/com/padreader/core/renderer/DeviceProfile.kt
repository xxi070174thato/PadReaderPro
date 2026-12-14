package com.padreader.core.renderer

import android.os.Build

/**
 * Tablet brand adaptation for the mainstream Chinese Android tablets and
 * their styluses. All of these pens report through standard Android stylus
 * events (tool type, pressure, button state, eraser end); brand detection
 * is used for naming, default pen behaviour and layout tuning.
 */
enum class TabletBrand(val label: String, val penLabel: String) {
    XIAOMI("小米", "小米灵感触控笔"),
    HUAWEI("华为", "华为 M-Pencil"),
    HONOR("荣耀", "荣耀 Magic-Pencil"),
    OPPO("OPPO", "OPPO Pencil"),
    VIVO("vivo", "vivo Pencil"),
    ONEPLUS("一加", "一加 Stylo"),
    SAMSUNG("三星", "三星 S Pen"),
    LENOVO("联想", "联想手写笔"),
    OTHER("Android 平板", "触控笔")
}

data class DeviceProfile(
    val brand: TabletBrand,
    val model: String,
    val manufacturer: String
) {
    val displayName: String get() = "$manufacturer $model".trim()
    /** Huawei/Honor devices may lack Google services; bundled ML Kit is used. */
    val mayLackGms: Boolean get() = brand == TabletBrand.HUAWEI || brand == TabletBrand.HONOR

    companion object {
        fun current(): DeviceProfile {
            val manufacturer = (Build.MANUFACTURER ?: "").trim()
            val brandName = (Build.BRAND ?: "").trim()
            val haystack = "$manufacturer $brandName".lowercase()
            val brand = when {
                "xiaomi" in haystack || "redmi" in haystack -> TabletBrand.XIAOMI
                "huawei" in haystack -> TabletBrand.HUAWEI
                "honor" in haystack -> TabletBrand.HONOR
                "oppo" in haystack || "realme" in haystack -> TabletBrand.OPPO
                "vivo" in haystack || "iqoo" in haystack -> TabletBrand.VIVO
                "oneplus" in haystack -> TabletBrand.ONEPLUS
                "samsung" in haystack -> TabletBrand.SAMSUNG
                "lenovo" in haystack -> TabletBrand.LENOVO
                else -> TabletBrand.OTHER
            }
            return DeviceProfile(
                brand = brand,
                model = (Build.MODEL ?: "").trim(),
                manufacturer = manufacturer.ifBlank { brand.label }
            )
        }
    }
}
