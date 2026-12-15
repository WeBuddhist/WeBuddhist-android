plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

// The module rule: imports only go downward. A feature never depends on
// another feature (an upward link is a route or a slot), and core never
// depends on a feature. `check` runs it, so CI's build fails on a bad edge.
tasks.register("checkModuleGraph") {
    group = "verification"
    description = "Fails if a :feature module depends on another feature, or :core on a feature."
    val edges = provider {
        subprojects.flatMap { p ->
            p.configurations
                .filter { it.name in setOf("api", "implementation", "compileOnly", "runtimeOnly") }
                .flatMap { c -> c.dependencies.withType(ProjectDependency::class.java).map { p.path to it.path } }
        }
    }
    inputs.property("edges", edges.map { it.map { (from, to) -> "$from->$to" }.sorted() })
    doLast {
        val bad = edges.get().filter { (from, to) ->
            to.startsWith(":feature:") && (from.startsWith(":feature:") || from.startsWith(":core:"))
        }
        check(bad.isEmpty()) { "Module rule broken (features depend only on core):\n" + bad.joinToString("\n") { "  ${it.first} -> ${it.second}" } }
    }
}

subprojects {
    plugins.withId("com.android.base") {
        tasks.matching { it.name == "check" }.configureEach { dependsOn(rootProject.tasks.named("checkModuleGraph")) }
    }
}
