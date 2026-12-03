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
            // packageName is the installed product name: "Counterproof" in Add/Remove Programs and the
            // Start menu, and the macOS bundle Counterproof.app (README: xattr -cr /Applications/Counterproof.app).
            packageName = "Counterproof"
            packageVersion = "1.0.0"
            description = "Counterproof verification bench"
            vendor = "Counterproof"

            // jlink only bundles the 7 default modules. DataStore's shaded protobuf-lite needs
            // sun.misc.Unsafe (jdk.unsupported), and Ktor probes java.management at startup.
            modules("jdk.unsupported", "java.management")

            // Obsidian & Gold · Mismatch Slice, rendered from the Figma master with the mark centred on the tile.
            windows {
                iconFile.set(project.file("packaging/counterproof_icon.ico"))
                menu = true
                shortcut = true
                menuGroup = "Counterproof"
                // Fixed so future .msi versions upgrade this install in place instead of installing side by side.
                upgradeUuid = "dfe1880c-0673-4754-b642-045f4cada39f"
            }
            macOS {
                iconFile.set(project.file("packaging/counterproof_icon.icns"))
                bundleID = "dev.counterproof.app"
            }
            linux { iconFile.set(project.file("packaging/counterproof_icon.png")) }
        }
    }
}
