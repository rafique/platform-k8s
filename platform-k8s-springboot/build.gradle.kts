plugins {
    kotlin("jvm")
}

dependencies {
    api(project(":platform-k8s-core"))
}

kotlin {
    jvmToolchain(21)
}
