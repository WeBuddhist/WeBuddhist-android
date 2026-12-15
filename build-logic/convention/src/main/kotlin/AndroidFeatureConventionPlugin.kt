import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.project

/**
 * A `:feature:<name>` module: Compose, Hilt, and the core modules every
 * screen uses. A feature never depends on another feature (checked by
 * `checkModuleGraph` in the root build); an upward link is a route or a slot.
 */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("wb.android.compose")
        pluginManager.apply("wb.hilt")

        dependencies {
            add("implementation", project(":core:common"))
            add("implementation", project(":core:theme"))
            add("implementation", project(":core:l10n"))
            add("implementation", project(":core:ui"))
            add("implementation", project(":core:navigation"))
            add("implementation", libs.lib("androidx-navigation-compose"))
            add("implementation", libs.lib("androidx-hilt-lifecycle-viewmodel-compose"))
        }
    }
}
