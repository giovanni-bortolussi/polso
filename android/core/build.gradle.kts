plugins { kotlin("jvm") version "2.5.0" }

dependencies {
    // Android ships org.json itself; here it is only needed to compile and test.
    implementation("org.json:json:20260814")
    testImplementation(kotlin("test"))
    // A real SQLite for the tests, standing in for the phone's.
    testImplementation("org.xerial:sqlite-jdbc:3.54.1.0")
}

kotlin { jvmToolchain(21) }
tasks.test { useJUnitPlatform() }
