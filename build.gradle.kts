plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
}

// AGP 9 compiles Kotlin itself; this only picks the Kotlin version (it must be the Compose compiler's).
buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}
