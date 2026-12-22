plugins {
    id("net.fabricmc.fabric-loom") version "1.19-SNAPSHOT"
    id("java")
}

group = "me.stellarletter"
version = "0.14.1"
base {
    archivesName = "MCAgent"
}

fun prop(name: String): String =
    providers.gradleProperty(name).orNull
        ?: throw GradleException("gradle.properties is missing $name")

val minecraftVersion = prop("minecraft_version")
val loaderVersion = prop("loader_version")
val fabricVersion = prop("fabric_version")
// JVM 25: Minecraft 26.4 class files are version 69 and Loom 1.19 requires 25.
val javaVersion = prop("java_version")

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(javaVersion.toInt())
    }
}

repositories {
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    implementation("net.fabricmc:fabric-loader:$loaderVersion")
    implementation("net.fabricmc.fabric-api:fabric-api:$fabricVersion")
    implementation("org.jcodec:jcodec:0.2.5")
    implementation("org.jcodec:jcodec-javase:0.2.5")
    include("org.jcodec:jcodec:0.2.5")
    include("org.jcodec:jcodec-javase:0.2.5")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = javaVersion.toInt()
    options.compilerArgs.addAll(listOf("-Xlint:-classfile", "-Xlint:-processing", "-Xlint:-deprecation"))
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("fabric.mod.json") {
        expand(props)
    }
}

// Explicit deploy task so a plain `build` never touches a running server.
// Sends the jar to the shared local 26.4 test server. It does NOT restart it;
// coordinate with other sessions before restarting the server.
val serverModsDir = layout.projectDirectory.dir("../../server/26.4-fabric-localtest/mods")

tasks.register<Copy>("deployToTestServer") {
    group = "fabric"
    description = "Copy the built mod jar into the local 26.4 Fabric test server mods folder"
    dependsOn(tasks.named("jar"))
    from(tasks.named<Jar>("jar").flatMap { it.archiveFile })
    into(serverModsDir)
}
