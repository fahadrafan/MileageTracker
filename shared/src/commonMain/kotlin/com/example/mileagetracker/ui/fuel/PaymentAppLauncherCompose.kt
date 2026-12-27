package com.example.mileagetracker.ui.fuel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.mileagetracker.domain.payment.PaymentAppLauncher

@Composable
internal expect fun rememberPaymentAppLauncher(): PaymentAppLauncher?

@Composable
internal expect fun PaymentAppIcon(packageName: String, modifier: Modifier = Modifier)
