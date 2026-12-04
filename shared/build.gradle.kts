plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    jvmToolchain(11)

    android {
        namespace = "com.example.mileagetracker.shared"
        compileSdk = 36
        minSdk = 29
        withHostTest { }
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    listOf(
        iosX64(),
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "shared"
            isStatic = true
        }
        iosTarget.binaries.all { linkerOpts("-lsqlite3") }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.foundation)
            implementation(libs.kotlinx.serialization.json)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            api("androidx.room:room-runtime:2.7.1")
            implementation("androidx.sqlite:sqlite-framework:2.5.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        androidMain.dependencies {
            implementation("androidx.datastore:datastore-preferences:1.1.1")
        }
        val persistenceTests = "src/persistenceTest/kotlin"
        named("androidDeviceTest") {
            kotlin.srcDir(persistenceTests)
            dependencies {
                implementation(kotlin("test-junit"))
                implementation(libs.androidx.junit)
                implementation("androidx.test:runner:1.5.2")
            }
        }
        iosTest {
            kotlin.srcDir(persistenceTests)
        }
    }
}

dependencies {
    listOf("kspAndroid", "kspIosX64", "kspIosArm64", "kspIosSimulatorArm64").forEach {
        add(it, "androidx.room:room-compiler:2.7.1")
    }
}
