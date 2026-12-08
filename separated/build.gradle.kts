plugins {
    java
    `maven-publish`
}

group = project(":").group
version = project(":").version

java {
    withJavadocJar()
    withSourcesJar()
    targetCompatibility = JavaVersion.VERSION_1_8
    sourceCompatibility = JavaVersion.VERSION_1_8
}

repositories {
    mavenCentral()
}

// Older ForgeGradle resolves separated:main-SNAPSHOT before launching the merger.
// Keep that publication, but package the same implementation used by the main JAR.
val forgeGradleJar = rootProject.tasks.named<Jar>("jar")

dependencies {
    compileOnly(files(forgeGradleJar))
    implementation("com.google.guava:guava:23.0")
}

tasks.jar {
    dependsOn(forgeGradleJar)
    from(forgeGradleJar.flatMap { it.archiveFile }.map { zipTree(it.asFile) }) {
        include("net/minecraftforge/gradle/tasks/LegacyJarMerger*.class")
        include("net/minecraftforge/gradle/internal/mergeasm/**")
        include("cpw/mods/fml/relauncher/Side*.class", "net/minecraftforge/fml/relauncher/Side*.class")
        include("META-INF/forge112/LICENSE-ASM-5.2")
    }
    from(rootProject.file("LICENSE"))
}

tasks.named<Jar>("sourcesJar") {
    from(rootProject.file("src/main/java")) {
        include("net/minecraftforge/gradle/tasks/LegacyJarMerger.java")
        include("cpw/mods/fml/relauncher/Side*.java", "net/minecraftforge/fml/relauncher/Side*.java")
    }
    from(rootProject.file("LICENSE"))
}

publishing {
    publications {
        val bintray by this.creating(MavenPublication::class) {
            from(components["java"])
            artifactId = base.archivesName.get()

            pom {
                name.set(project.base.archivesName.get())
                description.set("Gradle plugin for Forge, a separated part because of dependencies")
                url.set("https://github.com/anatawa12/ForgeGradle-1.2")

                scm {
                    url.set("https://github.com/anatawa12/ForgeGradle-1.2")
                    connection.set("scm:git:git://github.com/anatawa12/ForgeGradle-1.2.git")
                    developerConnection.set("scm:git:git@github.com:anatawa12/ForgeGradle-1.2.git")
                }

                issueManagement {
                    system.set("github")
                    url.set("https://github.com/anatawa12/ForgeGradle-1.2/issues")
                }

                licenses {
                    license {
                        name.set("Lesser GNU Public License, Version 2.1")
                        url.set("https://www.gnu.org/licenses/lgpl-2.1.html")
                        distribution.set("repo")
                    }
                }

                developers {
                    developer {
                        id.set("AbrarSyed")
                        name.set("Abrar Syed")
                        roles.set(setOf("developer"))
                    }

                    developer {
                        id.set("LexManos")
                        name.set("Lex Manos")
                        roles.set(setOf("developer"))
                    }

                    developer {
                        id.set("anatawa12")
                        name.set("anatawa12")
                        roles.set(setOf("developer"))
                    }
                }
            }
        }
    }
}
