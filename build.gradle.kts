import com.lagradost.cloudstream3.gradle.CloudstreamExtension
import com.android.build.gradle.BaseExtension
import com.lagradost.cloudstream3.gradle.configuration.CloudstreamConfigurationProvider
import com.lagradost.cloudstream3.gradle.tasks.CompileDexTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

buildscript {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }

    dependencies {
        classpath("com.android.tools.build:gradle:8.2.2")
        classpath("com.github.recloudstream:gradle:81b1d424d2")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.0")
    }
}

allprojects {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

fun Project.cloudstream(configuration: CloudstreamExtension.() -> Unit) = extensions.getByName<CloudstreamExtension>("cloudstream").configuration()

fun Project.android(configuration: BaseExtension.() -> Unit) = extensions.getByName<BaseExtension>("android").configuration()

subprojects {
    // Hanya folder daun yang punya build.gradle.kts sendiri yang merupakan
    // modul CloudStream. Project grup seperti ":id" / ":en" (dibuat otomatis
    // oleh settings.gradle.kts) tidak diberi plugin apa pun.
    if (!projectDir.resolve("build.gradle.kts").isFile) return@subprojects

    apply(plugin = "com.android.library")
    apply(plugin = "kotlin-android")
    val isExtractorLibrary = path.startsWith(":lib:")
    if (isExtractorLibrary) {
        // Reuse the plugin's API download mechanism without registering release tasks.
        extensions.create("cloudstream", CloudstreamExtension::class.java, project)
        afterEvaluate {
            objects.newInstance(CloudstreamConfigurationProvider::class.java).provide(
                project, dependencies.create("com.lagradost:cloudstream3:pre-release")
            )
        }
    } else apply(plugin = "com.lagradost.cloudstream3.gradle")

    if (isExtractorLibrary) {
        configurations.named("testImplementation") {
            extendsFrom(configurations.getByName("compileOnly"))
        }
    }

    if (!isExtractorLibrary) cloudstream {
        setRepo(
            (System.getenv("GITHUB_REPOSITORY") ?: "HamzahSk/moviro-extension")
                .let { if (it.startsWith("http")) it else "https://github.com/$it" }
        )
        authors = listOf("ExtremeBoy")
    }

    android {
        namespace = "com.moviro"
        defaultConfig {
            minSdk = 21
            compileSdkVersion(33)
            targetSdk = 33
        }

        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }

        tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
                freeCompilerArgs.addAll(
                    "-Xno-call-assertions",
                    "-Xno-param-assertions",
                    "-Xno-receiver-assertions"
                )
            }
        }
    }

    dependencies {
        val implementation by configurations

        if (!isExtractorLibrary) add("cloudstream", "com.lagradost:cloudstream3:pre-release")

        implementation(kotlin("stdlib"))
        implementation("com.github.Blatzar:NiceHttp:0.4.11")
        implementation("org.jsoup:jsoup:1.17.2")
        implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.15.3")
        implementation("io.karn:khttp-android:0.1.2")
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.0")
        implementation("org.mozilla:rhino:1.7.14")
    }
}

task<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}

// CloudStream's compileDex task only includes the provider's own Kotlin output.
// Add the library dependency closure explicitly so published cs3 files are standalone.
gradle.projectsEvaluated {
    val libraries = subprojects.filter { it.path.startsWith(":lib:") && it.tasks.findByName("compileDebugKotlin") != null }
    val providers = subprojects.filter { !it.path.startsWith(":lib:") && it.tasks.findByName("make") != null }
    providers.forEach { provider ->
        val usedLibraries = linkedSetOf<Project>()
        fun collectLibraries(project: Project) {
            listOfNotNull(project.configurations.findByName("implementation"), project.configurations.findByName("api"))
                .flatMap { it.dependencies.withType<org.gradle.api.artifacts.ProjectDependency>() }.forEach { dependency ->
                    val library = dependency.dependencyProject
                    if (library.path.startsWith(":lib:") && usedLibraries.add(library)) collectLibraries(library)
                }
        }
        collectLibraries(provider)
        if (usedLibraries.any { it.name in setOf("hlsdash", "megaextractor", "m3u8server") }) {
            val runtimeJars = provider.configurations.getByName("debugRuntimeClasspath").incoming.artifactView {
                componentFilter { id ->
                    id is org.gradle.api.artifacts.component.ModuleComponentIdentifier &&
                        id.group == "com.github.komikku-app.nanohttpd"
                }
            }.files
            // The upstream dex task closes JARs before reading their class entries.
            // Feed directories instead, just as it does for Kotlin compiler output.
            val unpackRuntime = provider.tasks.register<Sync>("unpackExtractorRuntime") {
                from(provider.provider { runtimeJars.files.map { provider.zipTree(it) } }) {
                    include("**/*.class")
                }
                into(provider.layout.buildDirectory.dir("intermediates/extractorRuntime"))
            }
            provider.tasks.named<CompileDexTask>("compileDex").configure {
                dependsOn(unpackRuntime)
                input.from(unpackRuntime.map { it.destinationDir })
            }
            provider.tasks.named<Zip>("make").configure {
                from(provider.provider { runtimeJars.files.map { provider.zipTree(it) } }) {
                    include("META-INF/nanohttpd/**")
                }
            }
        }
        provider.tasks.named<CompileDexTask>("compileDex").configure {
            usedLibraries.forEach { library ->
                val compile = library.tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileDebugKotlin")
                dependsOn(compile)
                input.from(compile.flatMap { it.destinationDirectory })
            }
        }
        provider.tasks.named<Zip>("make").configure {
            usedLibraries.forEach { library -> from(library.layout.projectDirectory.dir("src/main/resources")) }
        }
    }
    tasks.register<Copy>("make") {
        dependsOn(libraries.map { it.tasks.named("compileDebugKotlin") })
        providers.forEach { provider -> from(provider.tasks.named("make")) }
        into(layout.buildDirectory)
    }
}
