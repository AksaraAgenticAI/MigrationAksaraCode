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

tasks.register<JavaExec>("bytecodeGraphSelfTest") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("forge.BytecodeGraph")
    args("--self-test")
}
tasks.register<JavaExec>("bytecodeGraph") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("forge.BytecodeGraph")
    doFirst {
        args(providers.gradleProperty("forgeCommit").get(),
             providers.gradleProperty("forgeBytecodeReport").get(),
             providers.gradleProperty("forgeClassRoot").get())
    }
}

tasks.register<JavaExec>("typeGraphSelfTest") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("forge.TypeGraph")
    args("--self-test")
}
tasks.register<JavaExec>("typeGraph") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("forge.TypeGraph")
    doFirst {
        args(providers.gradleProperty("forgeCommit").get(),
             providers.gradleProperty("forgeTypeReport").get(),
             providers.gradleProperty("forgeClassRoot").get())
    }
}
