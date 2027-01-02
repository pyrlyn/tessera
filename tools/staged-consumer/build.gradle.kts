import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.ResolvedVariantResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import java.security.MessageDigest

plugins {
    kotlin("multiplatform") version "2.4.21" apply false
}

val releaseVersion = "0.1.0-rc.4"
val missingVersion = "0.0.0-unpublished-proof-94945fb5e5f1911e85e6d252b9220224ac84d358"
val artifactGroup = "io.github.pyrlyn"
val artifactVersion = providers.gradleProperty("tesseraVersion").orElse(releaseVersion).get()
require(artifactVersion == releaseVersion || artifactVersion == missingVersion) {
    "Only the exact release and explicit unpublished negative are allowed"
}
val hostTarget = providers.gradleProperty("proofTarget").get()
val nativeTargets = mapOf(
    "linuxX64" to "linux_x64",
    "linuxArm64" to "linux_arm64",
    "macosArm64" to "macos_arm64",
    "macosX64" to "macos_x64",
    "mingwX64" to "mingw_x64",
)
val nativeTargetName = nativeTargets.getValue(hostTarget)

fun ResolvedVariantResult.attributeValues(): Map<String, String> =
    attributes.keySet().associate { key -> key.name to attributes.getAttribute(key).toString() }.toSortedMap()

fun safeReportValue(value: String?): String = (value ?: "-").also {
    check(it.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) { "Unsafe resolved variant attribute" }
}

fun attributeDigest(attributes: Map<String, String>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for ((key, value) in attributes.toSortedMap()) {
        for (part in listOf(key, value)) {
            val bytes = part.toByteArray(Charsets.UTF_8)
            digest.update("${bytes.size}:".toByteArray(Charsets.UTF_8))
            digest.update(bytes)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun ResolvedVariantResult.variantChain(): List<ResolvedVariantResult> =
    generateSequence(this) { it.externalVariant.orElse(null) }.toList()

fun File.sha256(): String =
    inputStream().use { stream ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

subprojects {
    apply(plugin = "org.jetbrains.kotlin.multiplatform")
    val directModule = when (name) {
        "cli-consumer" -> "tessera-cli"
        "test-consumer" -> "tessera-test"
        else -> error("unknown consumer")
    }
    val expectedModules = if (directModule == "tessera-cli") {
        setOf("tessera-cli")
    } else {
        setOf("tessera-test", "tessera-snapshot", "tessera-ui", "tessera-terminal", "tessera-core")
    }

    val extension = extensions.getByType<KotlinMultiplatformExtension>()
    val target = with(extension) {
        val native = when (hostTarget) {
            "linuxX64" -> linuxX64()
            "linuxArm64" -> linuxArm64()
            "macosArm64" -> macosArm64()
            "macosX64" -> macosX64()
            "mingwX64" -> mingwX64()
            else -> error("unsupported target")
        }
        sourceSets.getByName("commonMain").dependencies {
            implementation("$artifactGroup:$directModule:$artifactVersion")
        }
        native.compilations.getByName("main").defaultSourceSet.kotlin.srcDir("src/proof/kotlin")
        native.binaries.executable {
            entryPoint = "main"
        }
        native
    }
    val nativeConfig = target.compilations.getByName("main").compileDependencyConfigurationName

    tasks.register("verifyResolvedTessera") {
        group = "verification"
        description = "Require exact external KMP components, native variants and artifacts"
        doLast {
            val config = configurations.getByName(nativeConfig)
            val graph = config.incoming.resolutionResult
            val unresolved = graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
            check(unresolved.isEmpty()) {
                unresolved.joinToString("\n") { dependency ->
                    "${dependency.attempted.displayName}: " +
                        generateSequence(dependency.failure) { it.cause }
                            .joinToString("\n") { it.message.orEmpty() }
                }
            }
            val edges = graph.allDependencies.filterIsInstance<ResolvedDependencyResult>()
            val family = mutableSetOf<String>()
            val report = mutableListOf("configuration=$nativeConfig target=$nativeTargetName version=$artifactVersion")

            edges.forEach { edge ->
                check(edge.selected.id !is ProjectComponentIdentifier) {
                    "Project substitution is forbidden: ${edge.requested} -> ${edge.selected.id}"
                }
                val request = edge.requested as? ModuleComponentSelector
                val selected = edge.selected.id as? ModuleComponentIdentifier
                if (request?.group == artifactGroup || selected?.group == artifactGroup) {
                    check(request != null && request.group == artifactGroup && request.version == artifactVersion)
                    check(selected != null && selected.group == artifactGroup && selected.version == artifactVersion)
                    val module = expectedModules.singleOrNull {
                        request.module == it || request.module == "$it-${hostTarget.lowercase()}"
                    } ?: error("Unexpected Pyrlyn dependency ${request.displayName}")
                    family += module
                    val chain = edge.resolvedVariant.variantChain()
                    chain.forEach { variant ->
                        val id = variant.owner as? ModuleComponentIdentifier
                            ?: error("non-module variant owner: ${variant.owner}")
                        check(id.group == artifactGroup && id.version == artifactVersion)
                        check(id.module == module || id.module == "$module-${hostTarget.lowercase()}") {
                            "Wrong module in variant chain: $id"
                        }
                        val attrs = variant.attributeValues()
                        report += "variant ${id.group}:${id.module}:${id.version} " +
                            "platform=${safeReportValue(attrs["org.jetbrains.kotlin.platform.type"])} " +
                            "target=${safeReportValue(attrs["org.jetbrains.kotlin.native.target"])} " +
                            "usage=${safeReportValue(attrs["org.gradle.usage"])} attributes_sha256=${attributeDigest(attrs)}"
                    }
                    check(chain.any { variant ->
                        val attrs = variant.attributeValues()
                        attrs["org.jetbrains.kotlin.platform.type"] == "native" &&
                            attrs["org.jetbrains.kotlin.native.target"] == nativeTargetName
                    }) { "Not the requested Kotlin/Native target: ${edge.requested} -> ${edge.resolvedVariant.displayName}" }
                    report += "selected ${request.group}:${request.module}:${request.version} -> ${selected.group}:${selected.module}:${selected.version}"
                }
            }
            check(family == expectedModules) { "Wrong external module closure: $family; expected $expectedModules" }

            val artifactFamilies = mutableSetOf<String>()
            val artifactRows = mutableSetOf<String>()
            config.incoming.artifacts.artifacts.forEach { artifact ->
                val id = artifact.id.componentIdentifier as? ModuleComponentIdentifier
                if (id?.group == artifactGroup) {
                    check(id.version == artifactVersion)
                    val module = expectedModules.singleOrNull {
                        id.module == it || id.module == "$it-${hostTarget.lowercase()}"
                    } ?: error("Unexpected artifact ${artifact.id}")
                    val file = artifact.file
                    check(file.isFile && file.extension == "klib") {
                        "Expected a downloaded native KLIB, not a source/project artifact: $file"
                    }
                    check(file.name.matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,254}")) && ".." !in file.name) {
                        "Unsafe resolved artifact basename"
                    }
                    check(artifactFamilies.add(module)) { "Duplicate native KLIB family" }
                    val row = "artifact ${id.group}:${id.module}:${id.version} ${file.name} sha256=${file.sha256()}"
                    check(artifactRows.add(row)) { "Duplicate native KLIB record" }
                    report += row
                }
            }
            check(artifactFamilies == expectedModules) {
                "Wrong KLIB artifact closure: $artifactFamilies; expected $expectedModules"
            }
            val output = layout.buildDirectory.file("proof/resolved.txt").get().asFile
            output.parentFile.mkdirs()
            output.writeText(report.distinct().sorted().joinToString("\n", postfix = "\n"))
            logger.lifecycle("EXTERNAL_TESSERA_OK $directModule $artifactVersion $nativeTargetName")
        }
    }
}
