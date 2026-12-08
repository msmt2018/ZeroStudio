plugins { id("com.android.library") }

android {
    namespace = "com.zerostudio.decompile.cfr"
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(projects.decompile.api)
    implementation("org.benf:cfr:0.152")
}
