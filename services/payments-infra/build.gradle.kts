plugins {
    kotlin("jvm")
    application
}

dependencies {
    implementation(project(":platform-k8s-springboot"))
}

application {
    mainClass.set("com.example.services.payments.MainKt")
}

kotlin {
    jvmToolchain(21)
}
