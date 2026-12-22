import java.util.zip.ZipFile

plugins {
    id("java")
}

group = "me.stellarletter"
version = "0.16.1"
base {
    archivesName = "MCAgent-Paper"
}

// JVM 25: Minecraft 26.4 class files are version 69 and Paper 26.4 requires Java 25.
val javaVersion = 25
val paperVersion = "26.4.1.build.81-alpha"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(javaVersion)
    }
}

repositories {
    mavenCentral()
    maven { url = uri("https://repo.papermc.io/repository/maven-public/") }
}

dependencies {
    // Paper provides the API, Adventure, Gson, slf4j and Guava at runtime.
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    // JCodec 0.2.5 is bundled unrelocated into the plugin jar (see tasks.jar):
    // Paper servers must not download it, and relocating it would break its
    // reflection-based codec lookups. Only used for video first-frame decoding.
    implementation("org.jcodec:jcodec:0.2.5")
    implementation("org.jcodec:jcodec-javase:0.2.5")

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = javaVersion
    options.compilerArgs.addAll(listOf("-Xlint:-classfile", "-Xlint:-processing", "-Xlint:-deprecation"))
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    // plugin.yml carries ${version}; the bundled mcagent/kb-defaults resources
    // are packaged byte-for-byte (never expanded).
    filesMatching("plugin.yml") {
        expand(props)
    }
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

// Bundle the unrelocated JCodec jars (classes + META-INF services) into the
// plugin jar so video first-frame decoding works on a fresh Paper server.
tasks.jar {
    from({
        configurations.runtimeClasspath.get().map { dependency ->
            if (dependency.isDirectory) dependency else zipTree(dependency)
        }
    }) {
        exclude("META-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// Build-time guard: the plugin jar must contain the Paper entry point, the
// Paper platform classes, the default knowledge base and JCodec.
val verifyPluginJar = tasks.register("verifyPluginJar") {
    group = "verification"
    description = "Verify that the Paper plugin jar contains its required entries"
    dependsOn(tasks.jar)
    val jarFile = tasks.jar.flatMap { it.archiveFile }
    doLast {
        val required = listOf(
            "plugin.yml",
            "me/stellarletter/mcagent/MCAgentPlugin.class",
            "me/stellarletter/mcagent/MCAgentServer.class",
            "me/stellarletter/mcagent/MCAgentCommands.class",
            "org/jcodec/api/FrameGrab.class",
            "org/jcodec/api/awt/AWTSequenceEncoder.class",
            "mcagent/kb-defaults/manifest.txt",
        )
        ZipFile(jarFile.get().asFile).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            val missing = required.filterNot { it in names }
            check(missing.isEmpty()) { "Plugin jar is missing required entries: $missing" }
        }
    }
}

tasks.check {
    dependsOn(verifyPluginJar)
}
