import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.HostTestBuilder
import java.time.Duration
import mobi.parchment.layoutcompiler.GenerateLayoutFactoriesTask

plugins {
    alias(libs.plugins.android.application)
    id("mobi.parchment.layout-compiler")
}

val usbArtwork = providers.gradleProperty("parchmentUsbArtwork").map(String::toBooleanStrict).orElse(false)

val commitRevision = Regex("[0-9a-f]{40}")
val releaseTagRevision = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
val sourceRevision = providers.gradleProperty("parchmentSourceRevision").orNull
    ?: if (rootProject.file(".git").exists()) {
        runCatching {
            val head = providers.exec {
                workingDir = rootDir
                isIgnoreExitValue = true
                commandLine("git", "rev-parse", "--verify", "HEAD")
            }
            if (head.result.get().exitValue == 0) {
                head.standardOutput.asText.get().trim()
            } else {
                ""
            }
        }.getOrDefault("")
    } else {
        ""
    }
require(
    sourceRevision.isEmpty() ||
        commitRevision.matches(sourceRevision) ||
        releaseTagRevision.matches(sourceRevision)
) {
    "Use a 40-character commit ID or X.Y.Z release tag for parchmentSourceRevision, or leave it empty for local-only guides."
}

android {
    buildFeatures {
        buildConfig = true
    }

    sourceSets.getByName("main").res.directories.add("src/coastalTokens/res")

    if (usbArtwork.get()) {
        sourceSets.getByName("debug") {
            res.directories.add("src/usbArtwork/res")
        }
    }

    namespace = "mobi.parchment.sample"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "mobi.parchment.sample"
        buildConfigField("boolean", "USB_ARTWORK", "false")
        buildConfigField("String", "SOURCE_REVISION", "\"$sourceRevision\"")
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = providers.gradleProperty("VERSION_NAME").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "USB_ARTWORK", usbArtwork.get().toString())
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
    }
}

parchmentLayoutCompiler {
    packageName.set("mobi.parchment.generated")
    layout("recycling_card", "RecyclingCardFactory")
    layout("archive_print_row", "ArchivePrintRowFactory")
    layout("print_selection_tile", "PrintSelectionTileFactory")
    layout("dispatch_report", "DispatchReportFactory")
    layout("coastal_carousel_print", "CoastalCarouselPrintFactory")
    layout("coastal_shelf_print", "CoastalShelfPrintFactory")
    layout("list_item_horizontal_picture", "ListItemHorizontalPictureFactory")
    layout("list_item_vertical_picture", "ListItemVerticalPictureFactory")
    layout("list_item_gridview_picture", "ListItemGridViewPictureFactory")
    layout("list_item_gridpatternview_picture", "ListItemGridPatternViewPictureFactory")
    layout("spatial_gallery_card", "SpatialGalleryCardFactory")
    layout("editorial_chapter_header", "EditorialChapterHeaderFactory")
    layout("editorial_article_row", "EditorialArticleRowFactory")
    layout("editorial_survey_row", "EditorialSurveyRowFactory")
    layout("cinema_clip_row", "CinemaClipRowFactory")
}

extensions.configure<ApplicationAndroidComponentsExtension> {
    onVariants(selector().withBuildType("debug")) { variant ->
        if (usbArtwork.get()) {
            variant.sources.manifests.addStaticManifestFile("src/usbArtwork/AndroidManifest.xml")
        }
        val unitTest = variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE] ?: return@onVariants
        val fixtureLayoutDir = layout.projectDirectory.dir("src/debug/res/layout")
        val fixtureTask =
            tasks.register<GenerateLayoutFactoriesTask>(
                "generateDebugUnitTestParchmentGrammarFactories",
            ) {
                outputPackage.set("mobi.parchment.generated.test")
                rPackage.set("mobi.parchment.sample")
                layouts.set(
                    mapOf(
                        "compiler_grammar_widgets" to "CompilerGrammarWidgetsFactory",
                        "compiler_grammar_theme_attrs" to "CompilerGrammarThemeAttrsFactory",
                        "compiler_grammar_include_host" to "CompilerGrammarIncludeHostFactory",
                        "compiler_grammar_text_rounding" to "CompilerGrammarTextRoundingFactory",
                        "compiler_grammar_neg_line_spacing" to "CompilerGrammarNegLineSpacingFactory",
                        "compiler_grammar_zero_ta" to "CompilerGrammarZeroTaFactory",
                    ),
                )
                fallbackToLayoutInflater.set(false)
                layoutFiles.from(
                    fixtureLayoutDir.file("compiler_grammar_widgets.xml"),
                    fixtureLayoutDir.file("compiler_grammar_theme_attrs.xml"),
                    fixtureLayoutDir.file("compiler_grammar_include_host.xml"),
                    fixtureLayoutDir.file("compiler_grammar_text_rounding.xml"),
                    fixtureLayoutDir.file("compiler_grammar_neg_line_spacing.xml"),
                    fixtureLayoutDir.file("compiler_grammar_zero_ta.xml"),
                )
                includedLayoutFiles.from(
                    fileTree(fixtureLayoutDir) { include("*.xml") },
                )
            }
        unitTest.sources.java?.addGeneratedSourceDirectory(
            fixtureTask,
            GenerateLayoutFactoriesTask::getOutputDirectory,
        )
    }
}

dependencies {
    implementation(project(":recyclerview"))
    implementation(project(":adpf"))
    compileOnly(libs.androidx.annotation)
    implementation(platform(libs.kotlin.bom))
    implementation(libs.glide)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.assertj.core)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.assertj.core)
}

tasks.withType<JavaCompile>().configureEach {
    // -options: AGP's bootclasspath is not a system-modules path. -this-escape: View constructors
    // must call the overridable AttributeSet hook. -classfile: Robolectric's jar references an
    // android.annotation type that is not on the unit-test classpath.
    val lint = mutableListOf("all", "-options", "-this-escape")
    if (name.contains("UnitTest")) lint += "-classfile"
    options.compilerArgs.addAll(listOf("-Xlint:" + lint.joinToString(","), "-Werror"))
}

tasks.withType<Test>().configureEach {
    timeout = Duration.ofMinutes(10)
    testLogging { events("skipped", "failed") }
    // A run stopped by the timeout writes no XML, so the previous run's would look current.
    val junitXml = reports.junitXml.outputLocation
    doFirst { junitXml.get().asFile.deleteRecursively() }
    maxHeapSize = "1g"
    jvmArgs("-XX:+ExitOnOutOfMemoryError")
    // Robolectric reaches into these JDK internals and the module system refuses it otherwise.
    jvmArgs(
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.net=ALL-UNNAMED",
        "--add-opens=java.base/java.security=ALL-UNNAMED",
        "--add-opens=java.base/java.text=ALL-UNNAMED",
        "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
        "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
    )
    // Robolectric URL-encodes the android-all jar path, so a home directory with a space breaks
    // its native runtime; the gitignored .robolectric/ stands in for ~ on those machines.
    val home = System.getProperty("user.home")
    if (home.contains(' ')) {
        val robolectricHome = rootProject.layout.projectDirectory.dir(".robolectric").asFile
        systemProperty("user.home", robolectricHome.absolutePath)
        doFirst { robolectricHome.mkdirs() }
    }
}
