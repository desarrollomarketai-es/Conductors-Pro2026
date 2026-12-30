import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun secret(envName: String, key: String): String? =
    System.getenv(envName) ?: localProps.getProperty(key)

/**
 * Identidad inequivoca del build para la Etapa 0: cada APK debe poder
 * correlacionarse con un commit y un instante de compilacion.
 */
fun gitOutput(vararg args: String): String = try {
    val process = ProcessBuilder("git", *args)
        .directory(rootDir)
        .redirectErrorStream(true)
        .start()
    process.inputStream.bufferedReader().use { it.readText() }.trim().ifBlank { "unknown" }
} catch (_: Throwable) {
    "unknown"
}

/** Solo cambios rastreados: los directorios de build ignorados no cuentan. */
fun gitIsDirty(): Boolean = try {
    val process = ProcessBuilder("git", "diff-index", "--quiet", "HEAD", "--")
        .directory(rootDir)
        .start()
    process.waitFor() == 1
} catch (_: Throwable) {
    true
}

val gitSha = gitOutput("rev-parse", "--short", "HEAD")
val gitDirty = gitIsDirty().toString()
val buildTime = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX").format(Date())

val releaseStoreFilePath = secret("CONDUCTORESPRO_STORE_FILE", "conductorespro.storeFile")
    ?: "keystore/conductorespro-release.jks"
val releaseStorePassword = secret("CONDUCTORESPRO_STORE_PASSWORD", "conductorespro.storePassword")
val releaseKeyAlias = secret("CONDUCTORESPRO_KEY_ALIAS", "conductorespro.keyAlias")
val releaseKeyPassword = secret("CONDUCTORESPRO_KEY_PASSWORD", "conductorespro.keyPassword")
val hasReleaseSigning = !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.marketai.conductorespro"
        minSdk = 26
        targetSdk = 36
        versionCode = 70
        versionName = "1.8.0"

        // Etapa 0: identidad de build y bandera de instrumentacion.
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        buildConfigField("String", "GIT_DIRTY", "\"$gitDirty\"")
        buildConfigField("String", "BUILD_TIME", "\"$buildTime\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = file(releaseStoreFilePath)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        getByName("debug") {
            val rootKeystore = rootProject.file("debug.keystore")
            if (rootKeystore.exists()) {
                storeFile = rootKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            // Diagnóstico completo solo en builds de desarrollo.
            buildConfigField("boolean", "STAGE0_DIAGNOSTICS", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Nunca capturar pantallas/jerarquías de apps de terceros en release:
            // esos archivos pueden contener datos del pasajero.
            buildConfigField("boolean", "STAGE0_DIAGNOSTICS", "false")
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    sourceSets {
        // Los tests instrumentados de migración leen los esquemas exportados.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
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
}

ksp {
    // Exporta el esquema real de Room a app/schemas (versionado, requisito de la Etapa 1).
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    androidTestImplementation("androidx.room:room-testing:${libs.versions.room.get()}")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.mlkit.text.recognition)
    implementation(libs.maplibre.android.sdk)

    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation(libs.androidx.ui.tooling)
}

tasks.configureEach {
    if (name == "assembleRelease" || name == "bundleRelease") {
        doFirst {
            check(hasReleaseSigning) {
                "Faltan credenciales de firma. Defina CONDUCTORESPRO_STORE_PASSWORD, CONDUCTORESPRO_KEY_ALIAS y CONDUCTORESPRO_KEY_PASSWORD, o las claves conductorespro.* en local.properties."
            }
        }
    }
}
