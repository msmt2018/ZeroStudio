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
    implementation("io.github.skylot:jadx-core:1.5.3")
    implementation("io.github.skylot:jadx-dex-input:1.5.3")
    implementation("io.github.skylot:jadx-java-input:1.5.3")
    implementation("io.github.skylot:jadx-smali-input:1.5.3")
    implementation("io.github.skylot:jadx-kotlin-metadata:1.5.3")
}
