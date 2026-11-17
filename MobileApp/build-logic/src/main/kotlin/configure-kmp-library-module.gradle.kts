@file:OptIn(ExperimentalKotlinGradlePluginApi::class)

import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import extensions.kotlinMultiplatform
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

pluginManager.apply("org.jetbrains.kotlin.multiplatform")
pluginManager.apply("com.android.kotlin.multiplatform.library")

private val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
private val androidCompileSdk = libs.findVersion("android-compileSdk").get().requiredVersion.toInt()
private val androidMinSdk = libs.findVersion("android-minSdk").get().requiredVersion.toInt()


// Counterproof ships exactly two targets: Android and JVM desktop (decision D2).
kotlinMultiplatform {

    targets.withType(KotlinMultiplatformAndroidLibraryTarget::class.java).configureEach {
        compileSdk = androidCompileSdk
        minSdk = androidMinSdk
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
        androidResources { enable = true }
    }

    applyDefaultHierarchyTemplate {
        common {
            // `mobile` = Android, `nonMobile` = JVM desktop.
            group("mobile") {
                withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
            }

            group("nonMobile") {
                withJvm()
            }
        }
    }

    jvm()

    sourceSets {
        commonMain.dependencies { }
    }
}
