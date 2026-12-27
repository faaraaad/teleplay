buildscript {
    // Newer than the Kotlin bundled with the Android plugin: NewPipe Extractor is built with Kotlin 2.5.
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0") }
}

plugins {
    id("com.android.application") version "9.0.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false
}
