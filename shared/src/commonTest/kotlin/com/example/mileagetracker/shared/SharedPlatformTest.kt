package com.example.mileagetracker.shared

import kotlin.test.Test
import kotlin.test.assertTrue

class SharedPlatformTest {

    @Test
    fun getGreeting_containsSharedInfo() {
        val greeting = SharedInfo.getGreeting()
        assertTrue(greeting.contains("Hello from Fuel Garage Shared Module"))
    }
}
