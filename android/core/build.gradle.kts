plugins { kotlin("jvm") version "2.5.0" }

dependencies {
    // Android ships org.json itself; here it is only needed to compile and test.
    implementation("org.json:json:20260814")
    testImplementation(kotlin("test"))
    // A real SQLite for the tests, standing in for the phone's.
    testImplementation("org.xerial:sqlite-jdbc:3.55.0.0")
}

// Any JDK from 21 up builds it (CI uses 25); the bytecode is for Java 21.
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }
tasks.test { useJUnitPlatform() }
