package com.example.services.orders

import com.example.platform.k8s.springboot.SpringBootServiceArgs
import com.example.platform.k8s.springboot.SpringBootServiceComponent
import com.example.platform.k8s.core.ResourceDefaults
import com.pulumi.core.Output
import com.pulumi.Pulumi
import com.pulumi.kubernetes.core.v1.Namespace
import com.pulumi.kubernetes.core.v1.NamespaceArgs
import com.pulumi.kubernetes.meta.v1.inputs.ObjectMetaArgs

/**
 * Deploys the orders microservice.
 *
 * This is intentionally minimal — all K8s boilerplate lives in
 * platform-k8s-springboot. Developers only specify what makes
 * this service different from the platform defaults.
 */
fun main() {
    Pulumi.run { ctx ->
        val env = ctx.config().get("env").orElse("dev")

        val ns = Namespace(
            "apps",
            NamespaceArgs.builder()
                .metadata(
                    ObjectMetaArgs.builder()
                        .name("apps")
                        .build()
                )
                .build()
        )

        val orders = SpringBootServiceComponent(
            name = "orders",
            args = SpringBootServiceArgs(
                namespace  = Output.of("apps"),
                image      = "registry.example.com/orders:2.1.0",
                appName    = "orders",
                partOf     = "commerce",
                profile    = env,
                replicas   = if (env == "prod") 3 else 1,
                resources  = if (env == "prod") ResourceDefaults.medium else ResourceDefaults.small,
                config = mapOf(
                    "SPRING_APPLICATION_NAME"                       to "orders",
                    "MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED"     to "true",
                    "MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE"     to "health,info,prometheus",
                    "SPRING_DATASOURCE_URL"                         to "jdbc:postgresql://postgres:5432/orders",
                ),
                // Secrets are pre-existing Kubernetes Secrets (e.g. created by Vault ESO)
                secretEnvFromNames = listOf("orders-db", "orders-oauth2"),
                env = mapOf(
                    "OTEL_SERVICE_NAME" to "orders",
                ),
            )
        )

        ctx.export("ordersServiceName", orders.serviceName)
        ctx.export("ordersInternalUrl", orders.internalUrl)
    }
}
