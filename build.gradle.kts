plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.ktor) apply false
}

// the one place of the version: every module and the installers take it from here, the pipeline overrides it through the environment
val appVersionName: String = System.getenv("APP_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "2.1.0"

// stores take only a growing integer: 1.4.12-rc2 packs into 1041202, the final 1.4.12 into 1041299
val appVersionCode: Int = System.getenv("APP_VERSION_CODE")?.trim()?.takeIf { it.isNotEmpty() }?.toInt() ?: run {
    val (major, minor, patch) = appVersionName.substringBefore('-').split('.').map { it.toInt() }
    val stage = when {
        appVersionName.matches(Regex("2[.]0[.]0-rc[0-9]+")) -> 10 + appVersionName.substringAfter("-rc").toInt()
        '-' in appVersionName -> appVersionName.takeLastWhile { it.isDigit() }.ifEmpty { "0" }.toInt()
        else -> 99
    }
    require(major in 1..255 && minor in 0..99 && patch in 0..99 && ('-' !in appVersionName || stage in 0..98)) {
        "Cannot derive a build number for $appVersionName. Set APP_VERSION_CODE explicitly."
    }
    ((major * 100 + minor) * 100 + patch) * 100 + stage
}
require(appVersionCode in 1_000_000..255_999_999) { "APP_VERSION_CODE must be in 1000000..255999999" }

extra["appVersionName"] = appVersionName
extra["appVersionCode"] = appVersionCode

tasks.register("syncIosVersion") {
    val config = layout.projectDirectory.file("app/iosApp/Configuration/Config.xcconfig").asFile
    val marketing = appVersionName.substringBefore('-')
    val build = appVersionCode
    inputs.property("version", "$marketing+$build")
    outputs.file(config)
    doLast {
        val updated = config.readLines().joinToString("\n") { line ->
            when {
                line.startsWith("MARKETING_VERSION=") -> "MARKETING_VERSION=$marketing"
                line.startsWith("CURRENT_PROJECT_VERSION=") -> "CURRENT_PROJECT_VERSION=$build"
                else -> line
            }
        }
        if (config.readText() != updated) config.writeText(updated)
    }
}
