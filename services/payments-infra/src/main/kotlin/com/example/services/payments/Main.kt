package com.example.services.payments

import com.example.platform.k8s.springboot.SpringBootServiceArgs
import com.example.platform.k8s.springboot.SpringBootServiceComponent
import com.example.platform.k8s.core.ResourceDefaults
import com.pulumi.core.Output
import com.pulumi.Pulumi
import com.pulumi.kubernetes.core.v1.Namespace
import com.pulumi.kubernetes.core.v1.NamespaceArgs
import com.pulumi.kubernetes.meta.v1.inputs.ObjectMetaArgs

/**
 * Deploys the payments microservice.
 *
 * Payments needs a dedicated ServiceAccount for Vault workload identity,
 * higher resources (PCI compliance load), and a non-default readiness path
 * because it exposes a custom health endpoint.
 *
 * All other conventions (port, probes, labels, rolling update, etc.)
 * are inherited from the platform component.
 */
fun main() {
    Pulumi.run { ctx ->
        val env = ctx.config().get("env").orElse("dev")

        val ns = Namespace(
            "payments",
            NamespaceArgs.builder()
                .metadata(
                    ObjectMetaArgs.builder()
                        .name("payments")
                        .build()
                )
                .build()
        )

        val payments = SpringBootServiceComponent(
            name = "payments",
            args = SpringBootServiceArgs(
                namespace            = Output.of("payments"),
                image                = "registry.example.com/payments:1.0.4",
                appName              = "payments",
                partOf               = "commerce",
                profile              = env,
                replicas             = if (env == "prod") 2 else 1,
                resources            = ResourceDefaults.large,  // higher for PCI load
                serviceAccountName   = "payments-vault-sa",     // Vault workload identity
                config = mapOf(
                    "SPRING_APPLICATION_NAME"                   to "payments",
                    "MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED" to "true",
                    "MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE" to "health,info,prometheus",
                ),
                secretEnvFromNames   = listOf("payments-db", "payments-stripe"),
            )
        )

        ctx.export("paymentsServiceName", payments.serviceName)
        ctx.export("paymentsInternalUrl", payments.internalUrl)
    }
}
