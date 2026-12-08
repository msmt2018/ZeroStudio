plugins { id("com.android.library") }

android {
    namespace = "com.zerostudio.decompile.fernflower"
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(projects.decompile.api)
    // Same org.jetbrains.java.decompiler package as Vineflower. This module is an
    // alternative provider and must not be packaged in the same APK as engine-vineflower.
    implementation("com.jetbrains.intellij.java:java-decompiler-engine:243.22562.218")
}
