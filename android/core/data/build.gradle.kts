// The data layer (clean tables, summary, lookups, charts): plain Kotlin, so it is tested on any computer without a phone.
plugins { alias(libs.plugins.kotlin.jvm) }

dependencies {
    // Android ships org.json itself, so the app must not pack a second copy: here it is only needed to compile and test.
    compileOnly(libs.json)
    testImplementation(libs.json)
    testImplementation(kotlin("test"))
    // A real SQLite for the tests, standing in for the phone's.
    testImplementation(libs.sqlite.jdbc)
}

// Any JDK from 21 up builds it (CI uses 25); the bytecode is for Java 21.
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }
tasks.test { useJUnitPlatform() }
