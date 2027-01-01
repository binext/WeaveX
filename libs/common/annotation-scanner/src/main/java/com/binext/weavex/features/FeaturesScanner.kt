package com.binext.weavex.features

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.ksp.toClassName
import com.squareup.kotlinpoet.ksp.writeTo

private const val PACKAGE_NAME = "com.binext.weavex"
private const val HOOKS_CORE_PACKAGE = "$PACKAGE_NAME.features.core"
private const val BASE_HOOK_ITEM = "BaseFeature"

class FeaturesKspProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor {
        return FeaturesScanner(environment.codeGenerator, environment.logger)
    }
}

class FeaturesScanner(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
) : SymbolProcessor {

    // Guard against being called multiple times (KSP can call process() more than once)
    private var generated = false

    @OptIn(KspExperimental::class)
    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (generated) return emptyList()
        generated = true

        val symbols = resolver
            .getSymbolsWithAnnotation("$HOOKS_CORE_PACKAGE.Feature")
            .filterIsInstance<KSClassDeclaration>()
            .toList()

        // Validate: every annotated symbol must be an `object`
        symbols.forEach { symbol ->
            if (symbol.classKind != com.google.devtools.ksp.symbol.ClassKind.OBJECT) {
                logger.error(
                    "${symbol.qualifiedName?.asString()} is annotated with @Feature but is not an `object`. " +
                            "Only Kotlin objects are supported.",
                    symbol
                )
            }
        }

        val declarations = symbols.map { symbol ->
            val annotation = symbol.annotations.first { it.shortName.asString() == "Feature" }
            val name = annotation.arguments.first { it.name?.asString() == "name" }.value as String
            symbol.qualifiedName!!.asString() to name
        }
        val ordered = try {
            FeatureCatalog.resolve(declarations)
        } catch (error: IllegalArgumentException) {
            logger.error(error.message ?: "功能登记校验失败")
            return emptyList()
        }
        val byClass = symbols.associateBy { it.qualifiedName!!.asString() }

        val baseFeatureClass = ClassName(HOOKS_CORE_PACKAGE, BASE_HOOK_ITEM)
        val listType = ClassName("kotlin.collections", "List")
            .parameterizedBy(baseFeatureClass)

        // Build the list initializer as a CodeBlock
        val initializerBlock = CodeBlock.builder().apply {
            addStatement("listOf(")
            indent()
            for (entry in ordered) {
                val symbol = byClass.getValue(FeatureCatalog.qualifiedName(entry))
                val typeName = symbol.toClassName()

                // Extract annotation values safely using standard KSP API
                val annotation = symbol.annotations.first { it.shortName.asString() == "Feature" }
                val name = (annotation.arguments.find { it.name?.asString() == "name" } ?: annotation.arguments[0]).value as String
                val categories = (annotation.arguments.find { it.name?.asString() == "categories" } ?: annotation.arguments[1]).value as List<*>
                val description = (annotation.arguments.find { it.name?.asString() == "description" } ?: annotation.arguments.getOrNull(2))?.value as? String ?: ""

                // Inline apply {} so path/description are set on construction
                addStatement(
                    "%T.apply·{ technicalId·=·%S; name·=·%S; categories·=·listOf(%L); description·=·%S },",
                    typeName,
                    entry.id,
                    name,
                    categories.joinToString(", ") { "\"$it\"" },
                    description,
                )
            }
            unindent()
            add(")")
        }.build()

        // `val ALL_HOOK_ITEMS: List<BaseFeature> = listOf(...)`
        val property = PropertySpec.builder("ALL_HOOK_ITEMS", listType)
            .initializer(initializerBlock)
            .build()

        val objectSpec = TypeSpec.objectBuilder("FeaturesProvider")
            .addProperty(property)
            .addKdoc(
                "Auto-generated by [${PACKAGE_NAME}.features.FeaturesScanner]. Do not edit manually.\n" +
                        "Contains all classes annotated with [%T].\n",
                ClassName(HOOKS_CORE_PACKAGE, "Feature"),
            )
            .build()

        val dependencies = Dependencies(
            aggregating = true,
            *symbols.map { it.containingFile!! }.toTypedArray()
        )

        FileSpec.builder(HOOKS_CORE_PACKAGE, "FeaturesProvider")
            .addType(objectSpec)
            .build()
            .writeTo(codeGenerator, dependencies)

        return emptyList()
    }
}
