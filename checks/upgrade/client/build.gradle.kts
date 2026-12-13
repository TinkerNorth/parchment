import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins { alias(libs.plugins.android.library) }

val apiLevel = providers.gradleProperty("parchmentApi").orElse("baseline").get()

android {
    namespace = "test.parchment.upgrade"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = 21 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    flavorDimensions += "surface"
    productFlavors {
        create("core") { dimension = "surface" }
        create("bridge") { dimension = "surface" }
    }
    sourceSets {
        if (apiLevel == "candidate") {
            getByName("main").java.directories.add("src/candidateMain/java")
            getByName("main").res.directories.add("src/candidateMain/res")
            getByName("core").java.directories.add("src/candidateCore/java")
            getByName("bridge").java.directories.add("src/candidateBridge/java")
            getByName("bridge").res.directories.add("src/candidateBridge/res")
        } else {
            getByName("main").java.directories.add("src/baseline/java")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    // -classfile: parchment ships with zero runtime deps; androidx.annotation is compileOnly.
    val lint = listOf("all", "-options", "-classfile")
    options.compilerArgs.addAll(listOf("-Xlint:" + lint.joinToString(","), "-Werror"))
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions { allWarningsAsErrors.set(true) }
}

apply(from = "artifacts.gradle.kts")
