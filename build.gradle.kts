import java.io.File

plugins {
    id("java")
    id("maven-publish")
}

group = "me.crafter.mc"
version = "2.17"

// Minecraft/Pewpew 26.2 API level advertised in plugin.yml
val apiVersion = "26.2"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") //papermc
    maven("https://jitpack.io") //vault
    maven("https://maven.enginehub.org/repo/") //world guard
    maven("https://repo.dmulloy2.net/repository/public/" ) //protocol lib
    maven("https://maven.playpro.com") //core protect
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.2.build.123-stable")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7") {
        isTransitive = false
    }
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:7.1.0-SNAPSHOT") {
        isTransitive = false
    }
    compileOnly("com.comphenix.protocol:ProtocolLib:5.4.0-SNAPSHOT") {
        isTransitive = false
    }
    compileOnly("net.coreprotect:coreprotect:24.0") {
        isTransitive = false
    }
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
            groupId = project.group.toString()
            artifactId = rootProject.name.lowercase()
            version = project.version.toString()
        }
    }
    repositories {
        maven {
            name = "NyaaCatCILocal"
            //local maven repository
            url = uri(File(System.getenv("MAVEN_DIR") ?: layout.buildDirectory.dir("maven").get().asFile.absolutePath))
        }
    }
}

tasks {
    compileJava {
        options.compilerArgs.add("-Xlint:deprecation")
        options.encoding = "UTF-8"
        options.release.set(25)
    }

    processResources {
        filesMatching("**/plugin.yml") {
            expand("version" to project.version, "apiVersion" to apiVersion)
        }
    }


    register("publishToNyaaCatCILocal") {
        dependsOn("publishMavenJavaPublicationToNyaaCatCILocalRepository")
    }
}

