plugins {
    `java-gradle-plugin`
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get().toInt()))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(libs.versions.java.get().toInt())
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

dependencies {
    compileOnly(libs.android.gradle.api)
    testImplementation(libs.junit)
    testImplementation(libs.assertj.core)
    testImplementation(gradleTestKit())
}

dependencyLocking {
    lockMode.set(LockMode.STRICT)
}

configurations.named("compileClasspath") {
    resolutionStrategy.activateDependencyLocking()
}

configurations.named("runtimeClasspath") {
    resolutionStrategy.activateDependencyLocking()
}

gradlePlugin {
    plugins {
        register("parchmentLayoutCompiler") {
            id = "mobi.parchment.layout-compiler"
            implementationClass = "mobi.parchment.layoutcompiler.ParchmentLayoutCompilerPlugin"
        }
    }
}
