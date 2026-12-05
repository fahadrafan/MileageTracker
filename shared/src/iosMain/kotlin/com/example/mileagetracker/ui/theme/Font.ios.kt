package com.example.mileagetracker.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSLog
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

internal actual val FuelGarageFont: FontFamily by lazy { loadFuelGarageFont() }

@OptIn(ExperimentalForeignApi::class)
private fun loadFuelGarageFont(): FontFamily {
    val weights = listOf(
        "inter_regular" to FontWeight.Normal,
        "inter_medium" to FontWeight.Medium,
        "inter_semibold" to FontWeight.SemiBold,
        "inter_bold" to FontWeight.Bold
    )
    val fonts = weights.map { (name, weight) ->
        val data = readBundledFont(name)
        if (data == null) {
            NSLog("Fuel Garage could not load $name.ttf. Using the system font.")
            return FontFamily.Default
        }
        Font(identity = name, getData = { data }, weight = weight)
    }
    return FontFamily(fonts)
}

@OptIn(ExperimentalForeignApi::class)
private fun readBundledFont(name: String): ByteArray? {
    val path = NSBundle.mainBundle.pathForResource(name, "ttf", "font") ?: return null
    val data = NSData.dataWithContentsOfFile(path) ?: return null
    val bytes = data.bytes ?: return null
    if (data.length == 0uL || data.length > Int.MAX_VALUE.toULong()) return null

    return ByteArray(data.length.toInt()).apply {
        usePinned { memcpy(it.addressOf(0), bytes, data.length) }
    }
}
