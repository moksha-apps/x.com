import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.gradle) apply false
    alias(libs.plugins.compose)
}

android {
    namespace = "applet.android"
    compileSdk = 37
    testBuildType = "developer"
    defaultConfig {
        applicationId = "app.moksha.a7f7ed12dfe7af503db4f"
        versionCode = 2
        versionName = "0.1.1"
        minSdk = 26
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        targetSdk = 37
        manifestPlaceholders["labelSuffix"] = ""
    }
    flavorDimensions += "runtime"
    productFlavors {
        create("standalone") { dimension = "runtime" }
        create("lite") { dimension = "runtime"; applicationIdSuffix = ".lite" }
    }
    for (variant in listOf("standaloneDeveloper", "standaloneRelease", "liteDeveloper", "liteRelease"))
        sourceSets.maybeCreate(variant).assets.srcDir("build/generated/moksha/${variant}Assets")
    buildTypes {
        create("developer") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev"
            manifestPlaceholders["labelSuffix"] = " (Dev)"
            matchingFallbacks.add("release")
        }
    }
    buildFeatures { compose = true }
    sourceSets.getByName("main").java.srcDir("build/generated/moksha/java")
    sourceSets.getByName("main").assets.srcDir("build/generated/moksha/assets")
    sourceSets.getByName("main").assets.srcDir("build/generated/services")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
// The website works without the bookmarks service, so a package that lacks it would only be noticed by the reader.
val checkServices by tasks.registering {
    val tool = file("tools/service.mjs")
    val module = file("build/generated/services/moksha-services/library.wasm")
    val digest = file("build/generated/services/moksha-services/library.wasm.sha256")
    val revision = file("build/generated/services-revision")
    doLast {
        val wanted = Regex("REVISION = '([0-9a-f]{40})'").find(tool.readText())?.groupValues?.get(1)
        if (wanted == null || !revision.isFile || revision.readText() != wanted || !module.isFile || !digest.isFile
            || MessageDigest.getInstance("SHA-256").digest(module.readBytes()).joinToString("") { "%02x".format(it) } != digest.readText())
            throw GradleException("The bookmarks service is missing or outdated. Run node tools/service.mjs after applet prepare.")
    }
}
tasks.configureEach { if (name.startsWith("merge") && name.endsWith("Assets")) dependsOn(checkServices) }

androidComponents.beforeVariants {
    it.enable = it.buildType in setOf("developer", "release")
    it.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = it.name == "standaloneDeveloper"
}

dependencies {
    implementation("computer.nirvana.moksha:diagnostics:0.12.0")
    add("standaloneRuntimeOnly", "computer.nirvana.moksha:provider-embedded:0.12.0")
    add("liteRuntimeOnly", "computer.nirvana.moksha:provider-shared:0.12.0")
    implementation("computer.nirvana.moksha:sdk-kotlin:0.12.0")
    testImplementation(libs.junit)
    implementation(libs.androidx.activity)
    implementation(libs.compose.foundation)
}
