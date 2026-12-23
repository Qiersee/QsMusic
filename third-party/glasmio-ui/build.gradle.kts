// Local copy of glasmio-ui 0.1.6 from NEORUAA/Glasmio (Apache-2.0, see LICENSE in this directory).
// Modified by QsMusic:
//  1. GlasmioCascadingMenuItem gains keepOpen (row tap keeps the menu open) and trailing (custom trailing content).
//  2. Apple Tapback artwork removed; TapbackArtwork draws an empty placeholder.
//  3. menuItemColumns reserves no icon column when no item has an icon.
//  4. Menu rows use smaller text and allow a minimum menu width and trailing content beside the chevron.
//  5. The submenu title keeps a fixed font weight instead of animating it.
//  6. GlasmioNavigationBar lets the host app draw the bar surface (LocalNavigationSurfaceOverride).
//  7. GlasmioCascadingMenu exposes an optional onClosing callback; IosSheets keeps compact edge corners while the IME is visible.
// Everything else matches upstream v0.1.6; glasmio-glass / core / icons come from Maven 0.1.6.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.neoruaa.glasmio.ui"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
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
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    api(libs.glasmio.glass)
    implementation(libs.androidx.activity.compose)
    implementation(libs.reorderable)
}
