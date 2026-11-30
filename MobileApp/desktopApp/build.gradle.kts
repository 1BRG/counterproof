import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

dependencies {
    implementation(projects.shared)
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutinesSwing)
}

compose.desktop {
    application {
        mainClass = "dev.counterproof.app.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "dev.counterproof.app"
            packageVersion = "1.0.0"

            // Obsidian & Gold · Mismatch Slice, rendered from the Figma master with the mark centred on the tile.
            windows { iconFile.set(project.file("packaging/counterproof_icon.ico")) }
            macOS { iconFile.set(project.file("packaging/counterproof_icon.icns")) }
            linux { iconFile.set(project.file("packaging/counterproof_icon.png")) }
        }
    }
}
