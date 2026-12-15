plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
}

group = "dev.authenticator"
version = "1.0.0"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.273-stable")
    compileOnly(files("../server/versions/26.3/paper-26.3.jar"))
    compileOnly(fileTree("../server/libraries/io/netty") { include("**/*.jar") })
    compileOnly(fileTree("../server/libraries/com/mojang") { include("**/*.jar") })
    compileOnly("org.xerial:sqlite-jdbc:3.49.1.0")
    compileOnly("org.apache.logging.log4j:log4j-core:2.24.3")

    implementation("com.password4j:password4j:1.8.4") {
        exclude(group = "org.slf4j")
    }

    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.xerial:sqlite-jdbc:3.49.1.0")
    testImplementation("io.papermc.paper:paper-api:26.3.build.273-stable")
    testImplementation(files("../server/versions/26.3/paper-26.3.jar"))
    testImplementation(fileTree("../server/libraries") { include("**/*.jar") })
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.shadowJar {
    archiveClassifier.set("")
    relocate("com.password4j", "dev.authenticator.libs.password4j")
    mergeServiceFiles()
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

tasks.test {
    useJUnitPlatform()
}
