import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/**
 * An Android library module with the app's SDK levels, Java level and test
 * setup, so they are set in one place. Each module only sets its namespace.
 *
 * Keep in step with `app/build.gradle.kts`: minSdk 23 like the Flutter app,
 * compileSdk 37.1 (Compose 1.13 needs it).
 */
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")

        extensions.configure<LibraryExtension> {
            compileSdk {
                version = release(37) { minorApiLevel = 1 }
            }
            defaultConfig {
                minSdk = 23
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
                isCoreLibraryDesugaringEnabled = true
            }
            // android.util.Log and friends return defaults in JVM unit tests instead of throwing.
            testOptions {
                unitTests.isReturnDefaultValues = true
            }
        }

        dependencies {
            add("coreLibraryDesugaring", libs.lib("desugar-jdk-libs"))
            add("implementation", libs.lib("kotlinx-coroutines-android"))
            add("testImplementation", libs.lib("junit"))
            add("testImplementation", libs.lib("kotlinx-coroutines-test"))
        }
    }
}
