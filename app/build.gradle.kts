// Modified for NReader by TheSkyC (2026); see NOTICE.
import com.android.build.api.artifact.ArtifactTransformationRequest
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import groovy.json.JsonSlurper
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Provider
import org.gradle.internal.extensions.stdlib.capitalized
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.io.OutputStream
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.Collections
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject

plugins {
    id("com.android.application")
}

val tagUnicodeIcu = configurations.create("tagUnicodeIcu") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
dependencies.add(tagUnicodeIcu.name, "com.ibm.icu:icu4j:77.1")

val prepareTagUnicodeIcu = tasks.register<PrepareTagUnicodeIcu>("prepareTagUnicodeIcu") {
    sourceFiles.from(tagUnicodeIcu)
    licenseFile.set(rootProject.layout.projectDirectory.file("third_party/icu/LICENSE"))
    outputFile.set(layout.buildDirectory.file("tag-unicode/icu4j.jar"))
}

val tagCatalogJson = rootProject.layout.projectDirectory.file("data/tags.json")
val generateTagSeed = tasks.register<GenerateTagSeed>("generateTagSeed") {
    catalogFile.set(tagCatalogJson)
    revisionFile.set(rootProject.layout.projectDirectory.file("data/tagsVersion"))
    outputDirectory.set(layout.buildDirectory.dir("generated/tag-seed"))
}

val keystorePropertiesFile: File = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
val externalSigningDirectory = providers.gradleProperty("nreaderSigningDir")
    .orNull?.let(::File)
val externalSigningKeystore = externalSigningDirectory?.resolve("nreader-release.jks")
val externalSigningStorePassword = externalSigningDirectory?.resolve("store-password.txt")
val externalSigningKeyPassword = externalSigningDirectory?.resolve("key-password.txt")
val hasExternalSigning = externalSigningKeystore?.isFile == true
    && externalSigningStorePassword?.isFile == true
    && externalSigningKeyPassword?.isFile == true

val nreaderApplicationId = "com.theskyc.nreader"
val updateEndpoint = providers.gradleProperty("nreaderUpdateEndpoint").orNull ?: ""
val updateEndpointConfig = updateEndpoint
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val configuredProxyTestEndpoint = providers.gradleProperty("nreaderProxyTestEndpoint").orNull
val configuredProxyTestStatus = providers.gradleProperty("nreaderProxyTestStatus").orNull
require((configuredProxyTestEndpoint == null) == (configuredProxyTestStatus == null)) {
    "nreaderProxyTestEndpoint and nreaderProxyTestStatus must be set together"
}
val proxyTestEndpoint = configuredProxyTestEndpoint ?: "https://cp.cloudflare.com/gen"
val proxyTestStatusText = configuredProxyTestStatus ?: "204"
require(proxyTestEndpoint.isEmpty() == proxyTestStatusText.isEmpty()) {
    "nreaderProxyTestEndpoint and nreaderProxyTestStatus must be set together"
}
if (proxyTestEndpoint.isNotEmpty()) {
    val endpoint = try { URI(proxyTestEndpoint) } catch (_: URISyntaxException) { null }
    require(endpoint != null && endpoint.scheme == "https" && !endpoint.host.isNullOrEmpty()
        && endpoint.userInfo == null && endpoint.fragment == null) {
        "nreaderProxyTestEndpoint must be an HTTPS URL without credentials or a fragment"
    }
}
val proxyTestStatus = if (proxyTestStatusText.isEmpty()) 0 else proxyTestStatusText.toIntOrNull()
    ?: error("nreaderProxyTestStatus must be a 2xx HTTP status")
require(proxyTestEndpoint.isEmpty() || proxyTestStatus in 200..299) {
    "nreaderProxyTestStatus must be a 2xx HTTP status"
}
val proxyTestEndpointConfig = proxyTestEndpoint.replace("\\", "\\\\").replace("\"", "\\\"")
val configuredTagCatalogManifestUrl = providers.gradleProperty("nreaderTagCatalogManifestUrl").orNull
val tagCatalogManifestUrl = configuredTagCatalogManifestUrl
    ?: "https://raw.githubusercontent.com/TheSkyC/NReader/main/feed/catalog/manifest.json"
val debugTagCatalogManifestUrl = configuredTagCatalogManifestUrl ?: tagCatalogManifestUrl
val officialTagTranslationManifestUrl = "https://raw.githubusercontent.com/TheSkyC/NReader/main/feed/translations/manifest.json"
val tagTranslationManifestUrl = providers.gradleProperty("nreaderTagTranslationManifestUrl").orNull
    ?: officialTagTranslationManifestUrl
val debugTagTranslationManifestUrl = tagTranslationManifestUrl
// Avoid the observed Windows Java 21 C2 crash in Robolectric test workers.
val useConservativeWindowsTestJit = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    && JavaVersion.current().majorVersion == "21"
val reuseUnitTestJvm = providers.gradleProperty("nreaderReuseUnitTestJvm")
    .map(String::toBooleanStrict)
    .orElse(false)
val tagCatalogManifestUrlConfig = tagCatalogManifestUrl
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val debugTagCatalogManifestUrlConfig = debugTagCatalogManifestUrl
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val tagTranslationManifestUrlConfig = tagTranslationManifestUrl
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val debugTagTranslationManifestUrlConfig = debugTagTranslationManifestUrl
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val nreaderVersion = providers.gradleProperty("nreaderVersion").orNull
    ?: error("nreaderVersion must be set in gradle.properties")
val versionPattern = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-(pre\d+|(?:alpha|beta|rc)\.\d+))?$""")
val versionMatch = versionPattern.matchEntire(nreaderVersion)
    ?: error("nreaderVersion must use SemVer, for example 1.0.0-beta.1")
val majorVersion = versionMatch.groupValues[1].toInt()
val minorVersion = versionMatch.groupValues[2].toInt()
val patchVersion = versionMatch.groupValues[3].toInt()
val prerelease = versionMatch.groupValues[4].ifEmpty { null }
val qualifierCode = when {
    prerelease == null -> 399
    prerelease.startsWith("pre") -> prerelease.removePrefix("pre").toInt()
    prerelease.startsWith("alpha.") -> 100 + prerelease.substringAfter('.').toInt()
    prerelease.startsWith("beta.") -> 200 + prerelease.substringAfter('.').toInt()
    prerelease.startsWith("rc.") -> 300 + prerelease.substringAfter('.').toInt()
    else -> error("Unsupported nreaderVersion qualifier: $prerelease")
}
require(qualifierCode in 1..399) {
    "nreaderVersion qualifier sequence must produce a version code between 1 and 399"
}
val computedVersionCode = majorVersion * 1_000_000 + minorVersion * 10_000 + patchVersion * 1_000 + qualifierCode

android {
    signingConfigs {
        if (hasExternalSigning) {
            create("release") {
                keyAlias = providers.gradleProperty("nreaderSigningKeyAlias").orNull ?: "nreader"
                keyPassword = externalSigningKeyPassword!!.readText().trim()
                storeFile = externalSigningKeystore
                storePassword = externalSigningStorePassword!!.readText().trim()
            }
        } else if (keystorePropertiesFile.isFile) {
            create("release") {
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
            }
        }
    }
    compileSdk = 36
    defaultConfig {
        applicationId = nreaderApplicationId
        testInstrumentationRunner = "com.theskyc.nreader.TagBenchmarkRunner"
        buildConfigField("String", "UPDATE_REPOSITORY", "\"TheSkyC/NReader\"")
        buildConfigField("String", "UPDATE_ENDPOINT", "\"\"")
        buildConfigField("String", "ISSUE_TRACKER_URL", "\"\"")
        buildConfigField("String", "PROXY_TEST_ENDPOINT", "\"$proxyTestEndpointConfig\"")
        buildConfigField("int", "PROXY_TEST_STATUS", "$proxyTestStatus")
        buildConfigField("String", "TAG_CATALOG_MANIFEST_URL", "\"$tagCatalogManifestUrlConfig\"")
        buildConfigField("String", "TAG_TRANSLATION_MANIFEST_URL", "\"$tagTranslationManifestUrlConfig\"")
        buildConfigField("String", "OFFICIAL_TAG_TRANSLATION_MANIFEST_URL", "\"$officialTagTranslationManifestUrl\"")
        // Format: MmPPbb
        // M: Major, m: minor, P: Patch, b: build
        versionCode = computedVersionCode
        multiDexEnabled = true
        versionName = nreaderVersion
        vectorDrawables.useSupportLibrary = true
        proguardFiles("proguard-rules.pro")
    }
    flavorDimensions += "sdk"
    productFlavors {
        create("minApi28") {
            dimension = "sdk"
            targetSdk = 36
            minSdk = 28
        }
        create("minApi26") {
            dimension = "sdk"
            targetSdk = 28
            minSdk = 26
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            resValue("string", "app_name", "NReader")
            signingConfig = signingConfigs.findByName("release")
        }
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            resValue("string", "app_name", "NReader Debug")
            buildConfigField("String", "UPDATE_ENDPOINT", "\"$updateEndpointConfig\"")
            buildConfigField("String", "TAG_CATALOG_MANIFEST_URL", "\"$debugTagCatalogManifestUrlConfig\"")
            buildConfigField("String", "TAG_TRANSLATION_MANIFEST_URL", "\"$debugTagTranslationManifestUrlConfig\"")
        }
        create("tagBenchmark") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".tagbenchmark"
            versionNameSuffix = "-tagbenchmark"
            matchingFallbacks += listOf("debug")
        }
        create("RelWithDebInfo") {
            initWith(buildTypes["release"])
            versionNameSuffix = "-relwithdebinfo"
            isDebuggable = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    lint {
        abortOnError = true
        baseline = file("lint-baseline.xml")
        checkReleaseBuilds = false
        disable += "RestrictedApi"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.forkEvery = if (reuseUnitTestJvm.get()) 0 else 1
            // Keep Robolectric from replacing the host security provider used by JSSE.
            it.systemProperty("robolectric.conscryptMode", "OFF")
            it.systemProperty("nreader.tagCatalogJson", tagCatalogJson.asFile.absolutePath)
            it.inputs.file(tagCatalogJson).withPathSensitivity(PathSensitivity.RELATIVE)
            if (useConservativeWindowsTestJit) it.jvmArgs(
                "-XX:TieredStopAtLevel=3",
                "-XX:ReservedCodeCacheSize=512m"
            )
        }
    }
    bundle {
        language {
            // Specifies that the app bundle should not support
            // configuration APKs for language resources. These
            // resources are instead packaged with each base and
            // dynamic feature APK.
            @Suppress("UnstableApiUsage")
            enableSplit = false
        }
    }
    namespace = "com.theskyc.nreader"
    buildFeatures {
        buildConfig = true
        resValues = true
    }
    androidResources {
        @Suppress("UnstableApiUsage")
        generateLocaleConfig = true
        // Retain NReader's interface languages and matching library resources.
        localeFilters.addAll(listOf(
            "en", "en-rUS", "ar-rSA", "de-rDE", "es-rES", "fr-rFR", "it-rIT",
            "ja-rJP", "pt-rBR", "ru-rRU", "tr-rTR", "uk-rUA", "zh-rCN", "zh-rTW"
        ))
    }

}

val optimizedApkDirectories = mutableMapOf<String, Provider<Directory>>()

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.packaging.resources.excludes.add("org/bouncycastle/**")
        variant.packaging.dex.useLegacyPackaging.set(true)
        val optimizeReleaseResourceNames = tasks.register<OptimizeReleaseResourceNames>(
            "optimize${variant.name.capitalized()}ResourceNames"
        ) {
            workingDirectory.set(layout.projectDirectory)
            resourceConfigFile.set(layout.projectDirectory.file("resource-names.cfg"))
            aapt2Executable.set(androidComponents.sdkComponents.aapt2.flatMap { it.executable })
            val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
            apksignerExecutable.set(androidComponents.sdkComponents.sdkDirectory.map {
                it.file("build-tools/${android.buildToolsVersion}/apksigner" + if (windows) ".bat" else "")
            })
            android.signingConfigs.findByName("release")?.let { signing ->
                signing.storeFile?.let { keystoreFile.set(it) }
                signing.storePassword?.let { storePassword.set(it) }
                signing.keyPassword?.let { keyPassword.set(it) }
                signing.keyAlias?.let { keyAlias.set(it) }
            }
        }
        val optimizeReleaseResourceNamesRequest = variant.artifacts.use(optimizeReleaseResourceNames)
            .wiredWithDirectories(
                OptimizeReleaseResourceNames::inputDirectory,
                OptimizeReleaseResourceNames::outputDirectory
            )
            .toTransformMany(SingleArtifact.APK)
        optimizeReleaseResourceNames.configure {
            transformationRequest.set(optimizeReleaseResourceNamesRequest)
        }
        optimizedApkDirectories[variant.name] =
            optimizeReleaseResourceNames.flatMap { it.outputDirectory }
        val filterPdfBoxAssets = tasks.register<FilterPdfBoxAssets>(
            "filter${variant.name.capitalized()}PdfBoxAssets"
        )
        variant.artifacts.use(filterPdfBoxAssets)
            .wiredWithDirectories(FilterPdfBoxAssets::inputDirectory, FilterPdfBoxAssets::outputDirectory)
            .toTransform(SingleArtifact.ASSETS)
    }
    var apkFolder = layout.buildDirectory.dir("outputs/apk").get()
    var deleteFolder = tasks.register<Delete>("deleteReleaseAPKs") {
        delete(apkFolder.dir("release"))
    }
    tasks.named("assemble") {
        dependsOn(deleteFolder)
    }
    onVariants { variant ->
        val copyLegalNotices = tasks.register<CopyLegalNotices>("copy${variant.name.capitalized()}LegalNotices") {
            licenseFile.set(rootProject.layout.projectDirectory.file("LICENSE"))
            noticeFile.set(rootProject.layout.projectDirectory.file("NOTICE"))
            icuLicenseFile.set(rootProject.layout.projectDirectory.file("third_party/icu/LICENSE"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copyLegalNotices, CopyLegalNotices::outputDirectory)
        variant.sources.assets?.addGeneratedSourceDirectory(generateTagSeed, GenerateTagSeed::outputDirectory)
        if (variant.buildType == "tagBenchmark") return@onVariants

        val flavorSuffix = "-${variant.flavorName}"
        val suffix = when (variant.buildType) {
            "release" -> if (variant.flavorName == "minApi28") "" else flavorSuffix
            "debug" -> "$flavorSuffix-debug"
            "RelWithDebInfo" -> "$flavorSuffix-relwithdebinfo"
            else -> "$flavorSuffix-release"
        }
        val outputVersionName = variant.outputs.single().versionName.get()
            .removeSuffix("-debug")
            .removeSuffix("-relwithdebinfo")
        var renameTask =
            tasks.register<CreateRenamedApk>("createRenamedApk${variant.flavorName?.capitalized()}${variant.buildType?.capitalized()}") {
                this.apkFolder.set(
                    optimizedApkDirectories[variant.name] ?: variant.artifacts.get(SingleArtifact.APK)
                )
                this.renamedApk.set(
                    layout.buildDirectory.file(
                        "outputs/apk/${variant.flavorName}/${variant.buildType}/NReader-$outputVersionName$suffix.apk"
                    )
                )
                this.releaseApkFolder.set(layout.buildDirectory.dir("outputs/apk/release"))
                this.builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
                this.versionName.set(outputVersionName)
                this.suffix.set(suffix)
            }.get()
        tasks.whenTaskAdded {
            if (name == "assemble${variant.flavorName?.capitalized()}${variant.buildType?.capitalized()}") {
                finalizedBy(renameTask)
                dependsOn(deleteFolder)
            } else if (name == "assemble") {
                dependsOn(renameTask)
            }
        }
    }
    beforeVariants {
        it.enableAndroidTest = it.buildType == "tagBenchmark"
    }
}

tasks.register("printNReaderVersion") {
    doLast { println(nreaderVersion) }
}

tasks.register("printNReaderMetadata") {
    doLast {
        println("versionName=$nreaderVersion")
        println("versionCode=$computedVersionCode")
        println("applicationId=$nreaderApplicationId")
    }
}


dependencies {
    implementation(files(prepareTagUnicodeIcu.flatMap { it.outputFile }))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.work:work-testing:2.12.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:5.4.0")
// Android
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("androidx.fragment:fragment:1.9.1")
    implementation("androidx.preference:preference:1.2.1")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.2.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("com.google.android.material:material:1.14.0")

// Other
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // image loading and caching
    implementation("com.github.bumptech.glide:glide:5.0.7") {
        exclude(group = "com.android.support")
    }
    implementation("com.github.bumptech.glide:okhttp3-integration:5.0.7@aar")
    annotationProcessor("com.github.bumptech.glide:compiler:5.0.7")
    // For Http Connection
    implementation("com.squareup.okhttp3:okhttp-urlconnection:5.4.0")
    implementation("androidx.webkit:webkit:1.18.0")
    // Used to store the cookies between runs
    implementation("com.github.franmontiel:PersistentCookieJar:v1.0.1")
    // To parse HTML
    implementation("org.jsoup:jsoup:1.22.2")
    // color picker
    // fast scroll
    implementation("me.zhanghai.android.fastscroll:library:1.3.0")
}



abstract class PrepareTagUnicodeIcu : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceFiles: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val licenseFile: RegularFileProperty

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun prepare() {
        val source = sourceFiles.singleFile
        val digest = MessageDigest.getInstance("SHA-256").digest(source.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        require(digest == "b3640b9f416a4411fd33c59abbeea8fd57d024c23e1819bf9673220a97499fe3") {
            "Unexpected ICU4J artifact digest"
        }
        val dataRoot = "com/ibm/icu/impl/data/icudata/"
        val required = setOf("nfc.nrm", "ucase.icu", "uprops.icu").map { dataRoot + it }.toSet()
        ZipFile(source).use { archive ->
            val entries = Collections.list(archive.entries()).filter {
                !it.isDirectory && (!it.name.startsWith(dataRoot) || it.name in required)
            }.sortedBy { it.name }
            require(entries.map { it.name }.toSet().size == entries.size) { "Duplicate ICU archive entry" }
            require(entries.map { it.name }.containsAll(required)) { "Missing ICU data" }
            val licenseEntry = "META-INF/LICENSE-ICU.txt"
            val entriesByName = entries.associateBy { it.name }
            require(licenseEntry !in entriesByName) { "Unexpected ICU license entry" }
            val names = (entriesByName.keys + licenseEntry).sorted()
            val output = outputFile.get().asFile
            output.parentFile.mkdirs()
            ZipOutputStream(output.outputStream().buffered()).use { target ->
                names.forEach { name ->
                    val next = ZipEntry(name)
                    next.setTimeLocal(LocalDateTime.of(1980, 1, 2, 0, 0))
                    target.putNextEntry(next)
                    if (name == licenseEntry) {
                        licenseFile.get().asFile.inputStream().use { it.copyTo(target) }
                    } else {
                        archive.getInputStream(entriesByName.getValue(name)).use { it.copyTo(target) }
                    }
                    target.closeEntry()
                }
            }
        }
    }
}

abstract class CopyLegalNotices : DefaultTask() {
    @get:InputFile
    abstract val licenseFile: RegularFileProperty

    @get:InputFile
    abstract val noticeFile: RegularFileProperty

    @get:InputFile
    abstract val icuLicenseFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun taskAction() {
        val output = outputDirectory.get().asFile
        output.mkdirs()
        licenseFile.get().asFile.copyTo(output.resolve("LICENSE"), overwrite = true)
        noticeFile.get().asFile.copyTo(output.resolve("NOTICE"), overwrite = true)
        icuLicenseFile.get().asFile.copyTo(output.resolve("LICENSE-ICU.txt"), overwrite = true)
    }
}

abstract class FilterPdfBoxAssets @Inject constructor(
    private val fileSystemOperations: FileSystemOperations
) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val inputDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun filter() {
        fileSystemOperations.sync {
            from(inputDirectory)
            into(outputDirectory)
            // Image-only export uses pixel streams without font or text data.
            exclude("com/tom_roush/fontbox/resources/**", "com/tom_roush/pdfbox/resources/**")
        }
    }
}

@DisableCachingByDefault(because = "Release APK signing uses local credentials")
abstract class OptimizeReleaseResourceNames : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val inputDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Internal
    abstract val transformationRequest: Property<ArtifactTransformationRequest<OptimizeReleaseResourceNames>>

    @get:Internal
    abstract val workingDirectory: DirectoryProperty

    @get:InputFile
    abstract val resourceConfigFile: RegularFileProperty

    @get:InputFile
    abstract val aapt2Executable: RegularFileProperty

    @get:InputFile
    abstract val apksignerExecutable: RegularFileProperty

    @get:Optional
    @get:InputFile
    abstract val keystoreFile: RegularFileProperty

    @get:Optional
    @get:Input
    abstract val keyAlias: Property<String>

    @get:Internal
    abstract val storePassword: Property<String>

    @get:Internal
    abstract val keyPassword: Property<String>

    @TaskAction
    fun optimize() {
        val workingDirectory = temporaryDir.resolve("optimized-apks")
        workingDirectory.deleteRecursively()
        workingDirectory.mkdirs()
        transformationRequest.get().submit(this) { artifact ->
            val input = File(artifact.outputFile)
            val output = outputDirectory.file(input.name).get().asFile
            val optimized = workingDirectory.resolve(input.name)
            val aapt2 = aapt2Executable.get().asFile.absolutePath
            val idNames = readIdNames(aapt2, input)
            val resourceConfig = workingDirectory.resolve("${input.name}.cfg")
            resourceConfig.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.appendLine(resourceConfigFile.get().asFile.readText(Charsets.UTF_8))
                // ConstraintLayout helpers can look up view IDs by name at runtime.
                idNames.values.forEach { writer.appendLine("$it#no_collapse") }
            }
            runProcess(listOf(
                aapt2,
                "optimize",
                "--collapse-resource-names",
                "--deduplicate-entry-values",
                "--resources-config-path",
                resourceConfig.absolutePath,
                "-o",
                optimized.absolutePath,
                input.absolutePath
            ))
            val optimizedIdNames = readIdNames(aapt2, optimized)
            val changedId = idNames.entries.firstOrNull { (id, name) -> optimizedIdNames[id] != name }
            check(changedId == null) { "APK optimization changed resource ID $changedId in ${input.name}" }
            if (keystoreFile.isPresent) {
                sign(optimized, output, workingDirectory)
            } else {
                optimized.copyTo(output, overwrite = true)
            }
            output
        }
    }

    private fun readIdNames(aapt2: String, apk: File): Map<String, String> {
        val dump = runProcess(listOf(aapt2, "dump", "resources", "--no-values", apk.absolutePath))
        val idNames = Regex("""^ *resource (0x[0-9a-f]+) (id/\S+)""", RegexOption.MULTILINE)
            .findAll(dump)
            .associate { it.groupValues[1] to it.groupValues[2] }
        check(idNames.isNotEmpty()) { "No resource IDs found in ${apk.name}" }
        return idNames
    }

    private fun sign(input: File, output: File, workingDirectory: File) {
        val storePasswordFile = workingDirectory.resolve("store-password.txt")
        val keyPasswordFile = workingDirectory.resolve("key-password.txt")
        storePasswordFile.writeText(storePassword.get(), Charsets.UTF_8)
        keyPasswordFile.writeText(keyPassword.get(), Charsets.UTF_8)
        try {
            runProcess(listOf(
                apksignerExecutable.get().asFile.absolutePath,
                "sign",
                "--ks",
                keystoreFile.get().asFile.absolutePath,
                "--ks-key-alias",
                keyAlias.get(),
                "--ks-pass",
                "file:${storePasswordFile.absolutePath}",
                "--key-pass",
                "file:${keyPasswordFile.absolutePath}",
                "--v4-signing-enabled",
                "false",
                "--out",
                output.absolutePath,
                input.absolutePath
            ))
        } finally {
            storePasswordFile.delete()
            keyPasswordFile.delete()
        }
    }

    private fun runProcess(command: List<String>): String {
        val process = ProcessBuilder(command)
            .directory(workingDirectory.get().asFile)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (process.waitFor() != 0) {
            throw GradleException("APK resource optimization failed: ${output.take(2_000)}")
        }
        return output
    }
}

@CacheableTask
abstract class GenerateTagSeed : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val catalogFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val revisionFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val output = outputDirectory.dir("tag-catalog").get().asFile
        val catalog = catalogFile.get().asFile
        val revision = revisionFile.get().asFile
        require(catalog.length() in 1..16L * 1024 * 1024) { "Bundled tag catalog is out of bounds" }
        require(revision.length() in 1..32L) { "Bundled tag catalog revision is out of bounds" }
        val revisionText = revision.readText(Charsets.US_ASCII).trim { it <= ' ' }
        require(revisionText.matches(Regex("[1-9][0-9]*")) && revisionText.toIntOrNull() != null) {
            "Invalid bundled tag catalog revision"
        }

        val rows = catalog.bufferedReader(Charsets.UTF_8).use { JsonSlurper().parse(it) } as? List<*>
            ?: error("Bundled tag catalog must be an array")
        require(rows.size in 50_000..250_000) { "Bundled tag catalog row count is out of bounds" }
        val tags = rows.map(::parseRow).sortedBy { it.id }
        require(tags.zipWithNext().none { (first, second) -> first.id == second.id }) {
            "Duplicate bundled tag ID"
        }
        require(tags.mapTo(mutableSetOf()) { it.type } == (1..7).toSet()) {
            "Incomplete bundled tag catalog type coverage"
        }

        output.mkdirs()
        output.resolve("tags.bin").outputStream().buffered().use { stream ->
            stream.write("NCT1".toByteArray(Charsets.US_ASCII))
            stream.writeVarint(tags.size)
            var previousId = 0
            for (tag in tags) {
                val name = tag.name.toByteArray(Charsets.UTF_8)
                stream.writeVarint(tag.id - previousId)
                stream.writeVarint(name.size)
                stream.write(name)
                stream.writeVarint(tag.count)
                stream.write(tag.type)
                previousId = tag.id
            }
        }
        revision.copyTo(output.resolve("tagsVersion"), overwrite = true)
    }

    private fun parseRow(value: Any?): TagRow {
        require(value is List<*> && value.size == 4) { "Invalid bundled tag catalog row" }
        val (id, name, count, type) = value
        require(id is Int && id > 0 && count is Int && count >= 0 && type is Int && type in 1..7) {
            "Invalid bundled tag catalog integer"
        }
        require(name is String && name.length <= 256 && name.any { it != ' ' }
            && '"' !in name && '\\' !in name
            && name.codePoints().noneMatch { Character.isISOControl(it) || it in 0xD800..0xDFFF }) {
            "Invalid bundled tag name"
        }
        return TagRow(id, name, count, type)
    }

    private fun OutputStream.writeVarint(value: Int) {
        var remaining = value
        while (remaining >= 0x80) {
            write((remaining and 0x7F) or 0x80)
            remaining = remaining ushr 7
        }
        write(remaining)
    }

    private data class TagRow(val id: Int, val name: String, val count: Int, val type: Int)
}

abstract class CreateRenamedApk : DefaultTask() {
    @get:InputFiles
    abstract val apkFolder: DirectoryProperty

    @get:OutputFile
    abstract val renamedApk: RegularFileProperty

    @get:OutputDirectory
    abstract val releaseApkFolder: DirectoryProperty

    @get:Internal
    abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>

    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val suffix: Property<String>

    @TaskAction
    fun taskAction() {
        val builtArtifacts = builtArtifactsLoader.get().load(apkFolder.get())
            ?: throw RuntimeException("Cannot load APKs")
        val newName = "NReader-${versionName.get()}${suffix.get()}.apk"
        val newFile = renamedApk.get().asFile
        newFile.parentFile.mkdirs()
        File(builtArtifacts.elements.single().outputFile).copyTo(newFile, overwrite = true)
        if (!suffix.get().contains("-debug")) {
            val releaseFolder = releaseApkFolder.get().asFile
            releaseFolder.mkdirs()
            newFile.copyTo(releaseFolder.resolve(newName), overwrite = true)
        }
    }
}
