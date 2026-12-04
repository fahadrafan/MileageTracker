package com.example.mileagetracker.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

internal actual val FuelGarageFont = FontFamily(
    bundledFont("inter_regular", FontWeight.Normal),
    bundledFont("inter_medium", FontWeight.Medium),
    bundledFont("inter_semibold", FontWeight.SemiBold),
    bundledFont("inter_bold", FontWeight.Bold)
)

@OptIn(ExperimentalForeignApi::class)
private fun bundledFont(name: String, weight: FontWeight) = Font(
    identity = name,
    getData = {
        val path = checkNotNull(NSBundle.mainBundle.pathForResource(name, "ttf", "font"))
        val data = checkNotNull(NSData.dataWithContentsOfFile(path))
        ByteArray(data.length.toInt()).apply {
            usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        }
    },
    weight = weight
)
