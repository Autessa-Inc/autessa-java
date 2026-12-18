// Copyright 2026 Autessa, Inc. Licensed under the Apache License, Version 2.0.
//
// The Gradle plugin is its own Gradle build. It uses autessa-cdk from the Maven build:
// run `./mvnw install` in the repository root first, then `./gradlew build` here.

plugins {
    `java-gradle-plugin`
    `maven-publish`
    // Publishes to the Gradle Plugin Portal: ./gradlew publishPlugins (key and secret in ~/.gradle/gradle.properties).
    id("com.gradle.plugin-publish") version "2.2.1"
}

// One version for the whole repository: the Maven parent's, read from ../pom.xml.
val autessaVersion: String = Regex("""<artifactId>autessa-java-parent</artifactId>\s*<version>([^<]+)</version>""")
    .find(rootDir.resolve("../pom.xml").readText())
    ?.groupValues?.get(1)
    ?: error("Could not read the version from ../pom.xml")

group = "com.autessa"
version = autessaVersion

repositories {
    mavenLocal()
    mavenCentral()
}

dependencies {
    implementation("com.autessa:autessa-cdk:$autessaVersion")
    testImplementation("com.autessa:autessa-core:$autessaVersion:tests")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addBooleanOption("Xdoclint:none", true)
}

tasks.jar {
    manifest {
        attributes("Automatic-Module-Name" to "com.autessa.cdk.gradle")
    }
}

tasks.test {
    useJUnitPlatform()
}

gradlePlugin {
    website = "https://docs.autessa.com"
    vcsUrl = "https://github.com/Autessa-Inc/autessa-java"
    plugins {
        create("autessaCdk") {
            id = "com.autessa.cdk"
            displayName = "Autessa CDK"
            description = "The Autessa CDK for Gradle: autessaInit, autessaBuild, autessaDiff, autessaDeploy, autessaPull, " +
                "autessaRollback, autessaDeployments, autessaPublish, autessaTest, autessaDev and autessaChat."
            implementationClass = "com.autessa.gradle.AutessaPlugin"
            tags = listOf("autessa", "cdk", "deploy", "ai-agents")
        }
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name = "Autessa CDK Gradle Plugin"
            description = "The Autessa CDK for Gradle: build, diff and deploy Autessa projects defined in Java."
            url = "https://github.com/Autessa-Inc/autessa-java"
            licenses {
                license {
                    name = "Apache-2.0"
                    url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                    distribution = "repo"
                }
            }
            developers {
                developer {
                    name = "Autessa, Inc."
                    email = "support@autessa.com"
                    organization = "Autessa, Inc."
                    organizationUrl = "https://autessa.com"
                }
            }
            scm {
                connection = "scm:git:https://github.com/Autessa-Inc/autessa-java.git"
                developerConnection = "scm:git:https://github.com/Autessa-Inc/autessa-java.git"
                url = "https://github.com/Autessa-Inc/autessa-java"
            }
        }
    }
    repositories {
        // GitHub Packages, for internal builds. Public releases go to the Gradle Plugin Portal (publishPlugins).
        maven {
            name = "github"
            url = uri("https://maven.pkg.github.com/Autessa-Inc/autessa-java")
        }
    }
}
