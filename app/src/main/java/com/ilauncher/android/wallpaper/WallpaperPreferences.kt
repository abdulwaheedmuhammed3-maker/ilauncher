package com.ilauncher.android.wallpaper

import android.content.Context

/**
 * Small synchronous settings store shared by the launcher and WallpaperService.
 * The selected image is copied into app-private storage, so the live wallpaper
 * does not depend on an expiring photo-picker URI permission.
 */
class WallpaperPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("liquid_wallpaper", Context.MODE_PRIVATE)

    var imagePath: String?
        get() = prefs.getString(KEY_IMAGE_PATH, null)
        set(value) { prefs.edit().putString(KEY_IMAGE_PATH, value).apply() }

    var depthPath: String?
        get() = prefs.getString(KEY_DEPTH_PATH, null)
        set(value) { prefs.edit().putString(KEY_DEPTH_PATH, value).apply() }

    var strength: Float
        get() = prefs.getFloat(KEY_STRENGTH, DEFAULT_STRENGTH)
        set(value) { prefs.edit().putFloat(KEY_STRENGTH, value.coerceIn(0.01f, 0.12f)).apply() }

    var targetFps: Int
        get() = prefs.getInt(KEY_FPS, 30).coerceIn(24, 60)
        set(value) { prefs.edit().putInt(KEY_FPS, value.coerceIn(24, 60)).apply() }

    companion object {
        const val DEFAULT_STRENGTH = 0.045f
        private const val KEY_IMAGE_PATH = "image_path"
        private const val KEY_DEPTH_PATH = "depth_path"
        private const val KEY_STRENGTH = "parallax_strength"
        private const val KEY_FPS = "target_fps"
    }
}
