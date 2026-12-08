plugins { id("com.android.library") }

android {
    namespace = "com.zerostudio.decompile.vineflower"
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(projects.decompile.api)
    implementation("org.vineflower:vineflower:1.12.0")
}
