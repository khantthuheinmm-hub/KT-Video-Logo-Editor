import java.io.File
import java.net.URL
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.nio.file.Files
import org.gradle.api.file.RelativePath
import org.gradle.api.tasks.Copy
import org.jetbrains.compose.desktop.application.tasks.AbstractJvmToolOperationTask

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

val appVersion = "1.0.1"
val suppliedFfmpegArchive = providers.gradleProperty("ffmpegArchive").orNull?.let(::File)
val ffmpegArchive = layout.file(providers.provider {
    suppliedFfmpegArchive ?: layout.buildDirectory.file("ffmpeg/ffmpeg-9.1-essentials_build.zip").get().asFile
})
val bundledFfmpegResources = layout.buildDirectory.dir("generated/ffmpeg-classpath-resources")
val ffmpegArchiveUrl =
    "https://www.gyan.dev/ffmpeg/builds/packages/ffmpeg-9.1-essentials_build.zip"
val ffmpegArchiveSha256 = "b9bbbb3acece000cbeec994f856649354e52c773807841e78908374b24d658fd"

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(file.toPath()).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val downloadBundledFfmpeg by tasks.registering {
    doLast {
        val destination = ffmpegArchive.get().asFile
        if (suppliedFfmpegArchive != null) {
            check(destination.isFile && sha256(destination) == ffmpegArchiveSha256) {
                "The supplied FFmpeg archive is missing or has an unexpected checksum."
            }
            return@doLast
        }
        if (!destination.isFile || sha256(destination) != ffmpegArchiveSha256) {
            destination.parentFile.mkdirs()
            val partial = File(destination.parentFile, "${destination.name}.part")
            partial.delete()
            val connection = URL(ffmpegArchiveUrl).openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 120_000
            }
            connection.getInputStream().use { input ->
                partial.outputStream().use { output -> input.copyTo(output) }
            }
            val actualHash = sha256(partial)
            if (actualHash != ffmpegArchiveSha256) {
                partial.delete()
                error("FFmpeg archive checksum mismatch: $actualHash")
            }
            Files.move(
                partial.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }
}

val prepareBundledFfmpeg by tasks.registering(Copy::class) {
    dependsOn(downloadBundledFfmpeg)
    from({ zipTree(ffmpegArchive.get().asFile) }) {
        include(
            "ffmpeg-9.1-essentials_build/bin/ffmpeg.exe",
            "ffmpeg-9.1-essentials_build/bin/ffprobe.exe",
            "ffmpeg-9.1-essentials_build/LICENSE",
            "ffmpeg-9.1-essentials_build/README.txt"
        )
        eachFile {
            val relativeSegments = relativePath.segments.drop(1)
            relativePath = if (relativeSegments.firstOrNull() == "bin") {
                RelativePath(true, "ffmpeg", *relativeSegments.toTypedArray())
            } else {
                RelativePath(true, "ffmpeg", relativeSegments.last())
            }
        }
        includeEmptyDirs = false
    }
    from(layout.projectDirectory.file("third_party/ffmpeg/ffmpeg-9.1.tar.xz")) {
        into("ffmpeg/source")
    }
    from(layout.projectDirectory.file("third_party/ffmpeg/version.txt")) {
        into("ffmpeg")
    }
    into(bundledFfmpegResources)
}

val writeBundledFfmpegManifest by tasks.registering {
    val ffmpegExecutable = bundledFfmpegResources.map { it.file("ffmpeg/bin/ffmpeg.exe") }
    val ffprobeExecutable = bundledFfmpegResources.map { it.file("ffmpeg/bin/ffprobe.exe") }
    val versionFile = bundledFfmpegResources.map { it.file("ffmpeg/version.txt") }
    val manifestFile = bundledFfmpegResources.map { it.file("ffmpeg/manifest.properties") }

    dependsOn(prepareBundledFfmpeg)
    inputs.files(ffmpegExecutable, ffprobeExecutable, versionFile)
    outputs.file(manifestFile)
    doLast {
        val ffmpeg = ffmpegExecutable.get().asFile
        val ffprobe = ffprobeExecutable.get().asFile
        val version = versionFile.get().asFile.readText().trim()
        check(version.isNotEmpty()) { "Bundled FFmpeg version is missing." }
        manifestFile.get().asFile.apply {
            parentFile.mkdirs()
            writeText(
                "version=$version\n" +
                    "ffmpeg.sha256=${sha256(ffmpeg)}\n" +
                    "ffprobe.sha256=${sha256(ffprobe)}\n"
            )
        }
    }
}

val copyWindowsInstaller by tasks.registering {
    val installer = layout.buildDirectory.file(
        "compose/binaries/main/exe/KT Video Logo Editor-$appVersion.exe"
    )
    val easyToFindInstaller = rootProject.layout.projectDirectory.file(
        "KT Video Logo Editor Installer (Updated).exe"
    )
    inputs.file(installer)
    outputs.file(easyToFindInstaller)
    doLast {
        val source = installer.get().asFile
        check(source.isFile) { "Windows installer was not created: ${source.absolutePath}" }
        Files.copy(
            source.toPath(),
            easyToFindInstaller.asFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING
        )
    }
}

sourceSets.main {
    resources.srcDir(bundledFfmpegResources)
}

tasks.named("processResources") {
    dependsOn(writeBundledFfmpegManifest)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")

    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.12.2")
}

tasks.test {
    useJUnitPlatform()
}

compose.desktop {
    application {
        mainClass = "com.khantthuhein.ktvideo.MainKt"

        nativeDistributions {
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Exe,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi
            )
            packageName = "KT Video Logo Editor"
            packageVersion = appVersion
            description = "Batch video logo and watermark editor"
            vendor = "Khant Thu Hein"
            windows {
                menuGroup = "KT Video Tools"
                upgradeUuid = "5e51d9e8-c5be-46a5-9f48-08f09d9dce1b"
                shortcut = true
                menu = true
                dirChooser = true
            }
        }
    }
}

tasks.withType<AbstractJvmToolOperationTask>().configureEach {
    if (name == "packageExe" || name == "packageMsi") {
        freeArgs.add("--win-shortcut-prompt")
    }
}

tasks.configureEach {
    if (name == "packageExe") {
        finalizedBy(copyWindowsInstaller)
    }
    if (name == "prepareAppResources" ||
        name == "createDistributable" ||
        name == "packageExe" ||
        name == "packageMsi"
    ) {
    dependsOn(writeBundledFfmpegManifest)
    }
}
