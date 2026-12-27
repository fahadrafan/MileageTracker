package com.example.mileagetracker.ui.fuel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.mileagetracker.domain.payment.PaymentAppLauncher

@Composable
internal actual fun rememberPaymentAppLauncher(): PaymentAppLauncher? = null

@Composable
internal actual fun PaymentAppIcon(packageName: String, modifier: Modifier) = Unit
