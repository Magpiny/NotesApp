plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.serialization) apply false
    alias(libs.plugins.kotlinCompose) apply false
    alias(libs.plugins.androidJunit5) apply false
    alias(libs.plugins.roborazziPlugin) apply false
    alias(libs.plugins.androidxRoom) apply false
    id("idea")
}

