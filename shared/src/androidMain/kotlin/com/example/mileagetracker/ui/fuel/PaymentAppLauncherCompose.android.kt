package com.example.mileagetracker.ui.fuel

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.payment.AndroidPaymentAppLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberPaymentAppLauncher(): PaymentAppLauncher? {
    val context = LocalContext.current
    return remember(context) { AndroidPaymentAppLauncher(context) }
}

@Composable
internal actual fun PaymentAppIcon(packageName: String, modifier: Modifier) {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { 36.dp.roundToPx().coerceAtLeast(1) }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, context, packageName, sizePx) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(output)
                drawable.setBounds(0, 0, sizePx, sizePx)
                drawable.draw(canvas)
                output.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            modifier = modifier
        )
    }
}
