plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

abstract class LicenseAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val documents: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun collect() {
        fs.sync {
            from(documents)
            into(output)
        }
    }
}

val licenseAssets = tasks.register<LicenseAssets>("collectLicenseAssets") {
    documents.from(rootProject.fileTree(rootProject.projectDir) {
        include("LICENSE", "THIRD_PARTY_NOTICES.md", "soloist/README.md", "third-party/*.txt", "third-party/*.md", "third-party/runtime.csv")
    })
    output.set(layout.buildDirectory.dir("generated/licenseAssets"))
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(licenseAssets, LicenseAssets::output)
}

android {
    namespace = "app.qsmusic"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }

    packaging.jniLibs.useLegacyPackaging = true
    packaging.jniLibs.keepDebugSymbols.add("**/libsq*.so")
    packaging.jniLibs.excludes += setOf(
        "**/libonnxruntime.so",
        "**/libonnxruntime4j_jni.so",
        "**/libexecutorch.so",
        "**/libfbjni.so",
        "**/libc++_shared.so",
    )
    defaultConfig {
        providers.gradleProperty("qsAbi").orNull?.let { ndk.abiFilters.add(it) }
        applicationId = "app.qsmusic"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()

        val beta = 22
        versionCode = 57 + beta
        versionName = "0.2.2.b$beta"
    }

    androidResources {
        ignoreAssetsPatterns += "<dir>sfcompose"
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }

        create("preview") {
            initWith(getByName("release"))
            if (!providers.gradleProperty("qsAbi").isPresent) {
                ndk.abiFilters.add("arm64-v8a")
            }
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-pre"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:home"))
    implementation(project(":feature:library"))
    implementation(project(":feature:search"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:player"))
    implementation(project(":feature:artist"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.hilt.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
