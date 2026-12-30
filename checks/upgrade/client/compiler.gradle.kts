import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import java.security.MessageDigest
import java.util.HexFormat

val version = providers.gradleProperty("parchmentVersion").get()
val expectedSha = providers.gradleProperty("compilerSha256").get()
val compiler = configurations.create("layoutCompiler")

dependencies {
    add(compiler.name, "mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin:$version")
}

val compileProbe =
    tasks.register<JavaCompile>("compileFactoryClient") {
        source("src/compiler/java")
        classpath = compiler
        destinationDirectory.set(layout.buildDirectory.dir("compiler/classes"))
        options.release.set(17)
        inputs.property("compilerSha256", expectedSha)
        doFirst {
            val artifacts = compiler.incoming.artifacts
            val jar = artifacts.artifacts.single()
            val module = jar.id.componentIdentifier as ModuleComponentIdentifier
            val coordinate = "${module.group}:${module.module}:${module.version}"
            check(coordinate == "mobi.parchment:parchment-layout-compiler:$version") { "Unexpected input $coordinate" }
            val digest = MessageDigest.getInstance("SHA-256").digest(jar.file.readBytes())
            check(HexFormat.of().formatHex(digest) == expectedSha) { "Unexpected layout compiler JAR: ${jar.file}" }
        }
    }

val generateRow =
    tasks.register<JavaExec>("generateCompiledRow") {
        classpath(compileProbe, compiler)
        mainClass.set("test.parchment.compiler.CompileRow")
        val xml = file("src/v31Core/res/layout/compiled_row.xml")
        val factory = layout.buildDirectory.file("compiler/generated/CompiledRowFactory.java")
        inputs.file(xml)
        outputs.file(factory)
        args(xml, factory.get().asFile)
    }

tasks.named("preBuild") { dependsOn(generateRow) }
