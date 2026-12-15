plugins {
    java
}

group = "dev.nochatreports"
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

    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("io.papermc.paper:paper-api:26.3.build.273-stable")
    testImplementation(files("../server/versions/26.3/paper-26.3.jar"))
    testImplementation(fileTree("../server/libraries") { include("**/*.jar") })
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.test {
    useJUnitPlatform()
}
