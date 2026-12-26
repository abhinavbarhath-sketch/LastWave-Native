plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "nl.neerdael.projectm.core"
    compileSdk = 37

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        minSdk = (project.findProperty("minSdk") as? String)?.toIntOrNull() ?: 29
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "RENDERING_POLICY", "\"native\"")
        buildConfigField("boolean", "SUPPORTS_NATIVE_RENDERING", "true")
        (project.findProperty("targetAbis") as? String)?.let { prop ->
            ndk {
                abiFilters.addAll(prop.split(",").map { it.trim() }.filter { it.isNotEmpty() })
            }
        } ?: ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))
        }
        externalNativeBuild {
            cmake {
                arguments("-DPROJECTMTV_RENDERING_POLICY=native")
                cppFlags("-std=c++17")
            }
        }
    }

    buildTypes {
        getByName("debug")
        getByName("release")
        create("rawRelease") {
            initWith(getByName("release"))
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}
