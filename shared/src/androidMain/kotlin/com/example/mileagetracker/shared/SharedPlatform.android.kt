package com.example.mileagetracker.shared

actual fun getPlatformName(): String = "Android ${android.os.Build.VERSION.RELEASE}"
