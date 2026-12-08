plugins { id("com.android.library") }

android {
    namespace = "com.zerostudio.decompile.jadx"
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(projects.decompile.api)
    implementation(libs.io.github.skylot.jadx.core)
    implementation(libs.io.github.skylot.jadx.dex.input)
    implementation(libs.io.github.skylot.jadx.java.input)
    implementation(libs.io.github.skylot.jadx.smali.input)
    implementation(libs.io.github.skylot.jadx.kotlin.metadata)
}
