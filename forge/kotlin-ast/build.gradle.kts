plugins { application }
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
dependencies {
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.1.21")
}
application { mainClass.set("forge.KotlinAst") }
tasks.named<JavaExec>("run") {
    val root = providers.gradleProperty("forgeRoot").orElse(rootProject.projectDir.resolve("../..").canonicalPath)
    val report = providers.gradleProperty("forgeReport").orElse(layout.buildDirectory.file("ast.jsonl").map { it.asFile.absolutePath })
    args(root.get(), report.get())
}

val compilerClasspathFile = layout.buildDirectory.file("compiler-classpath.txt")
tasks.register("writeCompilerClasspath") {
    inputs.files(configurations.runtimeClasspath)
    outputs.file(compilerClasspathFile)
    doLast {
        val output = compilerClasspathFile.get().asFile
        output.parentFile.mkdirs()
        output.writeText(configurations.runtimeClasspath.get().asPath)
    }
}
