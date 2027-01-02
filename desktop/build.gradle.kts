import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

val desktopVersion = "0.3.4"
val desktopTargetOs = providers.gradleProperty("desktopTargetOs").orElse("current").get()

val generateDesktopVersionProperties by tasks.registering {
    val outputDir = layout.buildDirectory.dir("generated/desktop-version")
    val versionValue = desktopVersion
    inputs.property("desktopVersion", versionValue)
    outputs.dir(outputDir)
    doLast {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        dir.resolve("offlineplayer-version.properties").writeText("version=$versionValue\n")
    }
}

sourceSets["main"].resources.srcDir(generateDesktopVersionProperties)

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:protocols"))

    implementation(compose.desktop.common)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    when (desktopTargetOs) {
        "windows" -> implementation(compose.desktop.windows_x64)
        "linux" -> implementation(compose.desktop.linux_x64)
        else -> implementation(compose.desktop.currentOs)
    }

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.slf4j.simple)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

compose.desktop {
    application {
        mainClass = "com.offlineplayer.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi)
            packageName = "OfflinePlayer"
            packageVersion = desktopVersion
            description = "Lightweight battery-first offline media sync and player"
            vendor = "OfflinePlayer"

            modules(
                "java.desktop",
                "java.logging",
                "java.management",
                "java.naming",
                "java.net.http",
                "java.prefs",
                "java.xml",
                "jdk.crypto.ec",
                "jdk.unsupported",
            )

            linux {
                iconFile.set(project.file("src/main/resources/offlineplayer.png"))
                menuGroup = "AudioVideo"
            }

            windows {
                menuGroup = "OfflinePlayer"
                shortcut = true
                dirChooser = true
            }
        }
    }
}

// Keep every dependency JAR separate (do not unpack signed BouncyCastle JARs into a fat JAR).
tasks.register<Sync>("prepareWindowsAppLibs") {
    dependsOn(tasks.named("jar"))
    from(tasks.named("jar"))
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("windows-portable/OfflinePlayer/app"))
}
