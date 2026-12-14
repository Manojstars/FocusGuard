import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
if (keystorePropsFile.exists()) {
    keystorePropsFile.inputStream().use { keystoreProps.load(it) }
}

// Route A (first Play release): the free core is complete and accounts /
// Premium are hidden in release builds until the production chain
// (domain + Caddy PQC TLS + real OTP mail + Play Billing) lands.
// Debug builds keep the account surface for testing against the
// Tailscale Funnel test route. An accounts-enabled release is built
// explicitly with -PaccountsEnabled=true -PapiBaseUrl=https://<domain>
// (HTTPS is enforced below; there is no editable server field).
val accountsEnabledProp = (project.findProperty("accountsEnabled") as String?) == "true"
val apiBaseUrlProp = (project.findProperty("apiBaseUrl") as String?) ?: ""
if (accountsEnabledProp) {
    require(apiBaseUrlProp.startsWith("https://")) {
        "accountsEnabled builds require -PapiBaseUrl=https://<production-domain>"
    }
    // R4 (IPv6): production endpoints are domain names only — an
    // IPv4-literal host breaks IPv6-only networks and is rejected.
    require(!Regex("""^https://\d{1,3}(\.\d{1,3}){3}([:/]|$)""").containsMatchIn(apiBaseUrlProp)) {
        "apiBaseUrl must use a domain name, not an IPv4 literal"
    }
    // The Route-A release manifest removes INTERNET; an accounts build
    // must restore it (delete the remove line in src/release).
    val releaseManifest = file("src/release/AndroidManifest.xml")
    require(!releaseManifest.exists() ||
        !releaseManifest.readText().contains("android.permission.INTERNET")) {
        "accountsEnabled build: remove the INTERNET-removal line from src/release/AndroidManifest.xml first"
    }
}

android {
    namespace = "com.focusguard.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.focusguard.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 17
        versionName = "0.18.1"
    }

    signingConfigs {
        // Stable debug identity: CI decodes the DEBUG_KEYSTORE_B64 secret to
        // <root>/debug.keystore so every test build carries the SHA-1
        // registered for Google sign-in. Falls back to AGP's generated
        // debug keystore when the file is absent (local builds).
        getByName("debug") {
            val stableDebug = rootProject.file("debug.keystore")
            if (stableDebug.exists()) {
                storeFile = stableDebug
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "ACCOUNTS_ENABLED", "true")
            // Test route only (Tailscale Funnel). Never shipped: release
            // builds below hide accounts unless explicitly enabled.
            buildConfigField("String", "API_BASE_URL", "\"https://cotax.tail0f1e05.ts.net:10000\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "ACCOUNTS_ENABLED", accountsEnabledProp.toString())
            buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrlProp\"")
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            } else if (project.hasProperty("requireSigning")) {
                // CI/release builds pass -PrequireSigning=true once secrets exist,
                // so an unsigned artifact can never be shipped by accident.
                throw GradleException("keystore.properties missing but requireSigning is set")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    // One-release migration reader for the old EncryptedSharedPreferences
    // vault; storage itself now uses Keystore AES-256-GCM directly
    // (core/SecureStore.kt). Remove this dep in the release after 0.17.
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // Account (accounts-enabled builds): Google sign-in via Credential
    // Manager. No browser/Custom Tabs dep: web checkout is removed;
    // Route B purchases go through Play Billing.
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // Play Integrity verdicts for entitlement calls (Route B enforcement).
    implementation("com.google.android.play:integrity:1.4.0")
    // Route B: Google Play Billing (subscriptions). The purchase UI is
    // only reachable in accounts-enabled builds; Route-A release
    // builds keep accounts (and therefore purchases) hidden.
    implementation("com.android.billingclient:billing-ktx:7.1.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
