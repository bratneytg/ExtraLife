plugins {
    java
    id("org.springframework.boot") version "3.4.5"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.extralife"
version = "0.10.0"

// Compila para Java 21 con cualquier JDK >= 21 (en este PC: JDK 23)
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.flywaydb:flyway-core")
    implementation("org.xerial:sqlite-jdbc:3.49.1.0")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.6")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.80")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.zxing:javase:3.5.3")
    implementation("com.microsoft.onnxruntime:onnxruntime:1.20.0")
    // Montaje de vídeo: ffmpeg/ffprobe empaquetados (compilación GPL con H.264), solo Windows x64
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11")
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11:windows-x86_64-gpl")
    implementation("org.bytedeco:javacpp:1.5.11:windows-x86_64")
    // IA opcional para el guion de los reels (Claude)
    implementation("com.anthropic:anthropic-java:3.24.0")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(21)
    options.compilerArgs.add("-parameters")
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("-Djava.awt.headless=true")
}

springBoot {
    mainClass.set("com.extralife.server.ExtraLifeServerApplication")
}

tasks.bootJar {
    archiveFileName.set("extralife-server.jar")
}

// Empaquetado Windows con jpackage (incluye su propio Java).
// Sin WiX Toolset se genera app-image; con WiX instalado: -PinstallerType=msi
tasks.register<Exec>("jpackage") {
    group = "distribution"
    description = "Genera la aplicación Windows con jpackage"
    dependsOn(tasks.bootJar)
    val type = (project.findProperty("installerType") as String?) ?: "app-image"
    val out = layout.buildDirectory.dir("jpackage").get().asFile
    doFirst { delete(out) }
    val args = mutableListOf(
        File(System.getProperty("java.home"), "bin/jpackage").absolutePath,
        "--type", type,
        "--name", "ExtraLife",
        "--app-version", project.version.toString(),
        "--vendor", "ExtraLife",
        "--description", "Archivo de fotos del móvil en tu PC",
        "--input", layout.buildDirectory.dir("libs").get().asFile.absolutePath,
        "--main-jar", "extralife-server.jar",
        "--dest", out.absolutePath,
        "--java-options", "-Xmx1g",
        "--java-options", "-Dfile.encoding=UTF-8",
        "--icon", file("src/main/packaging/ExtraLife.ico").absolutePath
    )
    if (type != "app-image") {
        args += listOf("--win-menu", "--win-shortcut", "--win-per-user-install", "--win-dir-chooser")
    }
    commandLine(args)
}
