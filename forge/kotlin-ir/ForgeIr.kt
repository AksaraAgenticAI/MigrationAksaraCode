package forge.ir

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrFunctionAccessExpression
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

private val OUTPUT = CompilerConfigurationKey<String>("Forge IR evidence output")

@OptIn(ExperimentalCompilerApi::class)
class ForgeCommandLine : CommandLineProcessor {
    override val pluginId = "forge-ir"
    override val pluginOptions = listOf(CliOption("output", "path", "JSONL evidence path", required = true, allowMultipleOccurrences = false))
    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) {
        require(option.optionName == "output")
        configuration.put(OUTPUT, value)
    }
}

@OptIn(ExperimentalCompilerApi::class)
class ForgeRegistrar : CompilerPluginRegistrar() {
    override val pluginId = "forge-ir"
    override val supportsK2 = true
    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        val output = configuration.get(OUTPUT) ?: error("Forge IR output required")
        IrGenerationExtension.registerExtension(Capture(output))
    }
}

private fun q(value: String?): String = value?.let { s ->
    buildString {
        append('"')
        for (c in s) when {
            c == '"' || c == '\\' -> { append('\\'); append(c) }
            c.code < 32 || c.isSurrogate() -> append(String.format(java.util.Locale.ROOT, "\\u%04x", c.code))
            else -> append(c)
        }
        append('"')
    }
} ?: "null"

private class Capture(private val output: String) : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val path = Path.of(output).toAbsolutePath()
        Files.createDirectories(path.parent)
        var total = 0L
        var resolved = 0L
        Files.newBufferedWriter(path, Charsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { writer ->
            fun row(s: String) { writer.write(s); writer.newLine() }
            row("""{"schema":1,"scope":"compiler IR resolved call symbols before JVM lowering"}""")
            for (file in moduleFragment.files) {
                // Only source basename: avoid exposing checkout paths or raw source bodies.
                val source = file.fileEntry.name.replace('\\', '/').substringAfterLast('/')
                file.acceptChildrenVoid(object : IrVisitorVoid() {
                    override fun visitElement(element: IrElement) { element.acceptChildrenVoid(this) }
                    private fun record(expression: IrFunctionAccessExpression, kind: String) {
                        total++
                        val target: IrFunction? = if (expression.symbol.isBound) expression.symbol.owner else null
                        if (target != null) resolved++
                        val line = if (expression.startOffset >= 0) file.fileEntry.getLineNumber(expression.startOffset) + 1 else null
                        val fq = target?.fqNameWhenAvailable?.asString()
                        val parameters = target?.parameters?.filter { it.kind == IrParameterKind.Regular || it.kind == IrParameterKind.Context }?.joinToString(",", "[", "]") { q(it.type.classFqName?.asString()) } ?: "null"
                        row("""{"source":${q(source)},"offset":${expression.startOffset},"line":$line,"kind":${q(kind)},"symbolBound":${target != null},"target":${q(fq)},"targetName":${q(target?.name?.asString())},"parameterClassifiers":$parameters,"returnClassifier":${q(target?.returnType?.classFqName?.asString())},"expressionClassifier":${q(expression.type.classFqName?.asString())}}""")
                    }
                    override fun visitCall(expression: IrCall) { record(expression, "call"); expression.acceptChildrenVoid(this) }
                    override fun visitConstructorCall(expression: IrConstructorCall) { record(expression, "constructor"); expression.acceptChildrenVoid(this) }
                })
            }
            row("""{"end":true,"calls":$total,"boundSymbols":$resolved}""")
        }
    }
}
