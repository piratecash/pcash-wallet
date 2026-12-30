import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addStaticSourceDirectory("src/commonMain/composeResources")
    }
}

compose.resources {
    // The default generates Res only when the library version equals the plugin's.
    generateResClass = always
    packageOfResClass = "cash.p.terminal.resources"
    publicResClass = true
}

@CacheableTask
abstract class VerifyComposeStringsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val stringFiles: ConfigurableFileCollection

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun verify() {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
        }
        val validEscape = Regex("""\\(?:\\|n|t|u[0-9a-fA-F]{4})""")
        val invalidEscape = Regex("""\\.?""", RegexOption.DOT_MATCHES_ALL)
        val violations = mutableListOf<String>()

        stringFiles.files.sorted().forEach { file ->
            val doc = factory.newDocumentBuilder().parse(file)
            for (tag in listOf("string", "item")) {
                val nodes = doc.getElementsByTagName(tag)
                for (i in 0 until nodes.length) {
                    val element = nodes.item(i) as? Element ?: continue
                    val text = element.textContent ?: continue
                    val remainder = validEscape.replace(text, "")
                    val match = invalidEscape.find(remainder) ?: continue
                    val name = element.getAttribute("name").ifEmpty {
                        (element.parentNode as? Element)?.getAttribute("name").orEmpty()
                    }
                    violations += "${file.parentFile.name}/${file.name} [$name]: '${match.value}'"
                }
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Unsupported backslash escapes in Compose string resources " +
                    "(Compose Multiplatform only decodes \\\\, \\n, \\t, and \\uXXXX; use \\u0027 or ’ instead of \\', " +
                    "\\u0022 instead of \\\", and %% instead of \\%%):\n" +
                    violations.joinToString("\n") { "  - $it" }
            )
        }

        reportFile.get().asFile.apply {
            parentFile.mkdirs()
            writeText("OK\n")
        }
    }
}

val verifyComposeStrings = tasks.register<VerifyComposeStringsTask>("verifyComposeStrings") {
    stringFiles.from(fileTree("src/commonMain/composeResources") { include("values*/*.xml") })
    reportFile.set(layout.buildDirectory.file("reports/verifyComposeStrings.txt"))
}

tasks.matching { it.name == "convertXmlValueResourcesForCommonMain" }.configureEach {
    dependsOn(verifyComposeStrings)
}

tasks.named("check") {
    dependsOn(verifyComposeStrings)
}

kotlin {
    androidLibrary {
        namespace = "cash.p.terminal.resources"
        compileSdk = rootProject.ext.get("compile_sdk_version") as Int
        minSdk = rootProject.ext.get("min_sdk_version") as Int
        androidResources.enable = true

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    sourceSets {
        commonMain {
            dependencies {
                api(libs.compose.multiplatform.resources)
                implementation(libs.compose.multiplatform.runtime)
            }
        }
    }
}
