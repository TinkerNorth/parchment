import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("parchment.compose-library")
}

val lockedScopes =
    listOf(
        "debugRuntimeClasspath",
        "releaseRuntimeClasspath",
        "debugAndroidTestRuntimeClasspath",
        "debugUnitTestRuntimeClasspath",
    )
dependencyLocking { lockMode = LockMode.STRICT }
configurations.configureEach {
    if (name in lockedScopes) resolutionStrategy.activateDependencyLocking()
}

@CacheableTask
abstract class SyncCoastalAssetsTask : DefaultTask() {
    @get:Inject
    abstract val fs: FileSystemOperations

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val drawableFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fontFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun syncAssets() {
        val target = outputDir.get().asFile
        fs.sync {
            into(target)
            into("drawable-nodpi") {
                from(drawableFiles)
            }
            into("font") {
                from(fontFiles)
            }
        }
    }
}

android {
    namespace = "mobi.parchment.showcase"
    defaultConfig {
        applicationId = "mobi.parchment.showcase"
        minSdk = 24
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
    }
    sourceSets {
        getByName("main").res.directories.add("../../../sample/src/coastalTokens/res")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    lint {
        lintConfig = rootProject.file("../../library/lint.xml")
    }
}

val sampleResDir = rootProject.layout.projectDirectory.dir("../../sample/src/main/res")
val syncCoastalAssets =
    tasks.register<SyncCoastalAssetsTask>("syncCoastalAssets") {
        drawableFiles.from(
            sampleResDir.file("drawable-nodpi/atlas_light.webp"),
            sampleResDir.file("drawable-nodpi/atlas_arch.webp"),
            sampleResDir.file("drawable-nodpi/atlas_spruce.webp"),
            sampleResDir.file("drawable-nodpi/atlas_wharf.webp"),
            sampleResDir.file("drawable-nodpi/atlas_stacks.webp"),
            sampleResDir.file("drawable-nodpi/atlas_pool.webp"),
        )
        fontFiles.from(
            sampleResDir.file("font/inter_regular.ttf"),
            sampleResDir.file("font/inter_semibold.ttf"),
            sampleResDir.file("font/roboto_mono_semibold.ttf"),
        )
    }

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(
            syncCoastalAssets,
            SyncCoastalAssetsTask::outputDir,
        )
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(
        rootProject.layout.projectDirectory.file("../../compose-native/compose-stability.conf"),
    )
}

dependencies {
    implementation(project(":parchment-compose-native"))
    implementation(project(":parchment-compose"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.saveable)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
