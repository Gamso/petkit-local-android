import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.petkitlocal.buildlogic.apply
import org.petkitlocal.buildlogic.lib
import org.petkitlocal.buildlogic.libs
import org.petkitlocal.buildlogic.version

class AndroidHiltConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply(libs, "ksp", "hilt")
        dependencies {
            add("implementation", libs.lib("hilt-android"))
            add("ksp", libs.lib("hilt-compiler"))
        }
        // Hilt reads our classes' Kotlin metadata with the kotlin-metadata-jvm it depends on
        // (2.3.21 in Hilt 2.61), which refuses metadata newer than the next Kotlin version
        // ("maximum supported version is 2.4.0"). Dagger's advice (google/dagger#5415): use the
        // reader of the Kotlin we compile with, so a Kotlin upgrade never waits for Dagger's.
        val metadataReader = "org.jetbrains.kotlin:kotlin-metadata-jvm:${libs.version("kotlin")}"
        configurations.configureEach { resolutionStrategy.force(metadataReader) }
    }
}
