pluginManagement {
    plugins {
        kotlin("jvm") version "2.3.21"
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
rootProject.name = "platform-k8s"

include(
    "platform-k8s-core",
    "platform-k8s-springboot",
    "services:orders-infra",
    "services:payments-infra"
)
