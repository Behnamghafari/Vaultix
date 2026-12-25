plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "ir.behnamghafari.vaultix"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.behnamghafari.vaultix"
        minSdk = 29
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    testOptions { unitTests.isReturnDefaultValues = true }

    // Robolectric downloads its Android SDK runtime outside Gradle dependency
    // resolution. Use Maven Central's canonical endpoint to avoid repo1 redirects
    // and transient fetch failures in CI.
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }

}

// Keep KAPT configuration at project scope so Room's compiler receives schema export arguments.
kapt {
    correctErrorTypes = true
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}

// Room writes schema JSON as a compiler side effect. Do not restore KAPT from
// Gradle's build cache: that cache entry may omit the schema side-effect file.
// Configure lazily because Android registers variant KAPT tasks after this script
// is evaluated.
tasks.configureEach {
    if (name == "kaptReleaseKotlin") {
        outputs.cacheIf { false }
        outputs.upToDateWhen { false }
    }
}

// Fail CI if Room stops exporting its versioned schema or required journal tables.
tasks.register("verifyRoomSchemaExport") {
    dependsOn("kaptReleaseKotlin")
    doLast {
        val schemaRoot = file("$projectDir/schemas")
        val schemaFiles = fileTree(schemaRoot).matching { include("**/*.json") }.files
        val versionOne = schemaFiles.filter { it.name == "1.json" }
        check(versionOne.size == 1) {
            "Expected exactly one exported Room schema version 1 JSON under app/schemas; found: ${schemaFiles.map { it.relativeTo(projectDir) }}"
        }
        val schemaText = versionOne.single().readText()
        check(schemaText.contains("vault_operations") && schemaText.contains("vault_operation_items")) {
            "Exported Room schema is missing required operation journal tables"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")

    implementation("com.lambdapioneer.argon2kt:argon2kt:1.6.0")
    implementation("org.json:json:20240303")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}