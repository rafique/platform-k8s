rootProject.name = "platform-k8s"

include(
    "platform-k8s-core",
    "platform-k8s-springboot",
    "services:orders-infra",
    "services:payments-infra"
)
