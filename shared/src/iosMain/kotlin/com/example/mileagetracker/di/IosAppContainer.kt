package com.example.mileagetracker.di

import com.example.mileagetracker.data.database.openFuelGarageDatabase

val iosAppContainer: AppContainer by lazy { AppContainer(openFuelGarageDatabase()) }
