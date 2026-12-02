package com.example.mileagetracker.shared

expect fun getPlatformName(): String

object SharedInfo {
    fun getGreeting(): String = "Hello from Fuel Garage Shared Module on ${getPlatformName()}"
}
