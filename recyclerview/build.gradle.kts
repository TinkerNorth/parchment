plugins {
    id("parchment.android-library")
    id("parchment.maven-publish")
}

android {
    sourceSets.getByName("test").java.srcDir("src/pagingFixture/java")
    namespace = "mobi.parchment.recyclerview"
    lint {
        lintConfig = project(":library").file("lint.xml")
    }
}

dependencies {
    api(project(":library"))
    api(libs.recyclerview)
    implementation(libs.pooling.container)
    lintPublish(libs.parchment.lint)
    testImplementation(libs.paging.runtime)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.assertj.core)
    testImplementation(libs.androidx.test.core)
}

mavenPublishing {
    coordinates(artifactId = "parchment-recyclerview")
    pom {
        name.set("Parchment RecyclerView")
        description.set("Finite Parchment patterns and group snapping for AndroidX RecyclerView")
    }
}
