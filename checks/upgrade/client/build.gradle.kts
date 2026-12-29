import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins { alias(libs.plugins.android.library) }

val apiLevel = providers.gradleProperty("parchmentApi").orElse("2.4.0").get()

val withAdpf = apiLevel == "3.1.0" || apiLevel == "candidate"
if (withAdpf) {
    apply(from = "compiler.gradle.kts")
}

android {
    namespace = "test.parchment.upgrade"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()
    defaultConfig { minSdk = 21 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    flavorDimensions += "surface"
    productFlavors {
        create("core") { dimension = "surface" }
        create("bridge") { dimension = "surface" }
        if (withAdpf) {
            create("adpf") { dimension = "surface" }
        }
    }
    sourceSets {
        when (apiLevel) {
            "2.4.0", "baseline" -> {
                getByName("main").java.directories.add("src/baseline/java")
            }
            "3.0.0", "3.1.0", "candidate" -> {
                getByName("main").java.directories.add("src/candidateMain/java")
                getByName("main").res.directories.add("src/candidateMain/res")
                getByName("core").java.directories.add("src/candidateCore/java")
                getByName("bridge").java.directories.add("src/candidateBridge/java")
                getByName("bridge").res.directories.add("src/candidateBridge/res")
            }
            else -> throw GradleException("Unsupported parchmentApi: $apiLevel")
        }
        if (withAdpf) {
            getByName("core").kotlin.directories.add("src/v31Core/kotlin")
            getByName("core").java.directories.add("src/v31Core/java")
            getByName("core").java.directories.add("build/compiler/generated")
            getByName("core").res.directories.add("src/v31Core/res")
            getByName("adpf").java.directories.add("src/candidateCore/java")
            getByName("bridge").kotlin.directories.add("src/v31Bridge/kotlin")
        } else {
            getByName("main").kotlin.directories.add("src/pre31/kotlin")
        }
        if (apiLevel == "candidate") {
            getByName("main").java.directories.add("src/candidateOnly/java")
            getByName("bridge").java.directories.add("src/rebuiltBridge/java")
        } else if (apiLevel == "3.0.0" || apiLevel == "3.1.0") {
            getByName("bridge").java.directories.add("src/publishedBridge/java")
            getByName("main").java.directories.add("src/preCandidate/java")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    // -classfile: parchment ships with zero runtime deps; androidx.annotation is compileOnly.
    val lint = listOf("all", "-options", "-classfile")
    options.compilerArgs.addAll(listOf("-Xlint:" + lint.joinToString(","), "-Werror"))
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        allWarningsAsErrors.set(true)
        freeCompilerArgs.add("-Xrender-internal-diagnostic-names")
    }
}

apply(from = "artifacts.gradle.kts")
