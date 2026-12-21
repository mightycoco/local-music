plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "The signing certificate must be checked before every production APK or bundle is packaged.")
abstract class VerifyProductionSigningCertificate : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val certificatePin: RegularFileProperty

    @get:Internal
    abstract val signingKeystore: RegularFileProperty

    @get:Internal
    abstract val signingAlias: Property<String>

    @TaskAction
    fun verify() {
        // Passwords stay in the process environment, never custom task inputs or logs.
        val storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
        val keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        val keystoreFile = signingKeystore.orNull?.asFile
        val alias = signingAlias.orNull
        if (keystoreFile == null || alias.isNullOrBlank() || storePassword.isNullOrBlank() || keyPassword.isNullOrBlank()) {
            throw GradleException(
                "Debug and release APKs for com.localmusic.player require ANDROID_KEYSTORE_PATH, " +
                    "ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, and ANDROID_KEY_PASSWORD. " +
                    "Use the signed npm build commands, or assembleGithubDevelopment for a separate development installation."
            )
        }
        val expected = certificatePin.get().asFile.readText().trim().lowercase()
        if (!expected.matches(Regex("[0-9a-f]{64}"))) {
            throw GradleException("gradle/signing-certificate.sha256 must contain the release certificate's SHA-256 fingerprint.")
        }

        val storePasswordChars = storePassword.toCharArray()
        val keyPasswordChars = keyPassword.toCharArray()
        try {
            val keystore = try {
                // JDK 17 probes the file, supporting both PKCS12 and JKS keystores.
                KeyStore.getInstance(keystoreFile, storePasswordChars)
            } catch (_: Exception) {
                throw GradleException("Cannot open the signing keystore. Check its path and keystore password.")
            }
            if (!keystore.isKeyEntry(alias)) {
                throw GradleException("The configured signing alias must identify a private-key entry.")
            }
            val certificate = keystore.getCertificate(alias)
                ?: throw GradleException("The configured signing alias has no certificate.")
            val fingerprint = MessageDigest.getInstance("SHA-256")
                .digest(certificate.encoded)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (fingerprint != expected) {
                throw GradleException(
                    "Signing certificate mismatch: expected $expected but found $fingerprint. " +
                        "Use the same original signing key as GitHub releases; a different key cannot update existing installations."
                )
            }
            val privateKey = try {
                keystore.getKey(alias, keyPasswordChars)
            } catch (_: Exception) {
                throw GradleException("Cannot unlock the signing private key. Check the key password.")
            }
            if (privateKey !is PrivateKey) {
                throw GradleException("The configured signing alias does not contain a private key.")
            }
            logger.lifecycle("Verified production signing certificate SHA-256: $fingerprint")
        } finally {
            storePasswordChars.fill('\u0000')
            keyPasswordChars.fill('\u0000')
        }
    }
}

val appIconSource = layout.projectDirectory.file("src/main/icon/app_icon.svg")
val generatedIconResources = layout.buildDirectory.dir("generated/res/appIcon")
val generatedChangelogAssets = layout.buildDirectory.dir("generated/assets/changelog")

val generateChangelogAssets by tasks.registering(Copy::class) {
    from(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
    into(generatedChangelogAssets)
}

val generateAppIcon by tasks.registering {
    inputs.file(appIconSource)
    outputs.dir(generatedIconResources)

    doLast {
        val documentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        val svgDocument = documentBuilderFactory.newDocumentBuilder().parse(appIconSource.asFile)
        val svg = svgDocument.documentElement
        val viewBox = svg.getAttribute("viewBox").trim().split(Regex("\\s+"))
        require(viewBox.size == 4) { "App icon SVG must declare a four-value viewBox." }
        val viewportWidth = viewBox[2]
        val viewportHeight = viewBox[3]
        val paths = svg.getElementsByTagName("path")
        require(paths.length > 0) { "App icon SVG must contain at least one path." }
        val outerGroup = svg.getElementsByTagName("g").item(0) as? org.w3c.dom.Element
        val outerGroupTransform = outerGroup?.getAttribute("transform").orEmpty()
        val transformMatch =
            Regex("translate\\(([-.\\d]+)[,\\s]+([-.\\d]+)\\)\\s*scale\\(([-.\\d]+)\\)")
                .matchEntire(outerGroupTransform)
        val vectorGroupOpen =
            transformMatch?.let { match ->
                "    <group android:translateX=\"${match.groupValues[1]}\" android:translateY=\"${match.groupValues[2]}\" android:scaleX=\"${match.groupValues[3]}\" android:scaleY=\"${match.groupValues[3]}\">"
            }.orEmpty()
        val vectorGroupClose = if (transformMatch != null) "\n    </group>" else ""

        val vectorPaths = buildString {
            if (vectorGroupOpen.isNotEmpty()) appendLine(vectorGroupOpen)
            repeat(paths.length) { index ->
                val path = paths.item(index) as org.w3c.dom.Element
                val fillColor = path.getAttribute("fill").ifBlank { "#FFFFFFFF" }
                appendLine("        <path android:fillColor=\"$fillColor\" android:pathData=\"${path.getAttribute("d")}\" />")
            }
            append(vectorGroupClose)
        }.trimEnd()
        val resourcesRoot = generatedIconResources.get().asFile
        val foregroundFile = File(resourcesRoot, "drawable/ic_launcher_foreground.xml")
        val iconFile = File(resourcesRoot, "mipmap-anydpi-v26/ic_launcher.xml")
        val roundIconFile = File(resourcesRoot, "mipmap-anydpi-v26/ic_launcher_round.xml")
        val colorsFile = File(resourcesRoot, "values/app_icon_colors.xml")

        foregroundFile.parentFile.mkdirs()
        foregroundFile.writeText(
            """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="$viewportWidth"
    android:viewportHeight="$viewportHeight">
$vectorPaths
</vector>
"""
        )
        iconFile.parentFile.mkdirs()
        val adaptiveIcon =
            """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
"""
        iconFile.writeText(adaptiveIcon)
        roundIconFile.writeText(adaptiveIcon)
        colorsFile.parentFile.mkdirs()
        colorsFile.writeText(
            """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#00000000</color>
</resources>
"""
        )
    }
}

val releaseStoreFile = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
val releaseStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
val hasReleaseSigningConfig = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }
val verifyProductionSigningCertificate by tasks.registering(VerifyProductionSigningCertificate::class) {
    certificatePin.set(rootProject.layout.projectDirectory.file("gradle/signing-certificate.sha256"))
    releaseStoreFile?.takeIf { it.isNotBlank() }?.let { signingKeystore.fileValue(file(it)) }
    signingAlias.set(releaseKeyAlias.orEmpty())
    // No outputs: this check also runs when the packaging task is up to date.
}

android {
    namespace = "com.localmusic.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.localmusic.player"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.11.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") { dimension = "distribution" }
        create("play") { dimension = "distribution" }
    }

    signingConfigs {
        if (hasReleaseSigningConfig) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // The normal debug APK updates the same installation as release APKs.
            // Without production credentials, never fall back to a machine-specific key.
            signingConfig = if (hasReleaseSigningConfig) signingConfigs.getByName("release") else null
        }
        release {
            isMinifyEnabled = true
            if (hasReleaseSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("development") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".development"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "debug"
        }
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.named("androidTest") {
        assets.srcDir("$projectDir/schemas")
    }

    sourceSets.named("main") {
        res.srcDir(generatedIconResources)
        assets.srcDir(generatedChangelogAssets)
    }
}

// Guard actual packaging/signing tasks, including direct package/install calls,
// aggregate tasks and Gradle task abbreviations. Compilation and unit tests do not
// require the private key; development and benchmark have separate application IDs.
val productionSigningTask = Regex("(?:validateSigning|package|sign).*(?:Debug|Release)(?:Bundle)?")
tasks.configureEach {
    if (productionSigningTask.matches(name)) {
        dependsOn(verifyProductionSigningCertificate)
    }
}

tasks.named("preBuild").configure {
    dependsOn(generateAppIcon)
    dependsOn(generateChangelogAssets)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.google.play.services.cast.framework)

    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

// Aggregate tasks such as `assemble` must not bypass the signed-release requirement.
tasks.configureEach {
    if (name.matches(Regex("package(Github|Play)Release(Bundle)?"))) {
        doFirst {
            check(hasReleaseSigningConfig) { "Release packaging requires all four Android signing variables." }
        }
    }
}
