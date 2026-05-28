plugins {
    kotlin("jvm")
}

dependencies {
    api("com.pulumi:pulumi:1.3.0")
    api("com.pulumi:kubernetes:4.21.1")
}

kotlin {
    jvmToolchain(21)
}
