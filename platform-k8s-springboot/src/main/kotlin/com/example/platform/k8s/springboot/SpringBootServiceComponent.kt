package com.example.platform.k8s.springboot

import com.example.platform.k8s.core.Labels
import com.example.platform.k8s.core.Naming
import com.pulumi.core.Output
import com.pulumi.kubernetes.apps.v1.Deployment
import com.pulumi.kubernetes.apps.v1.DeploymentArgs
import com.pulumi.kubernetes.apps.v1.inputs.DeploymentSpecArgs
import com.pulumi.kubernetes.apps.v1.inputs.DeploymentStrategyArgs
import com.pulumi.kubernetes.apps.v1.inputs.RollingUpdateDeploymentArgs
import com.pulumi.kubernetes.core.v1.ConfigMap
import com.pulumi.kubernetes.core.v1.ConfigMapArgs
import com.pulumi.kubernetes.core.v1.Service
import com.pulumi.kubernetes.core.v1.ServiceArgs
import com.pulumi.kubernetes.core.v1.inputs.ConfigMapEnvSourceArgs
import com.pulumi.kubernetes.core.v1.inputs.ContainerArgs
import com.pulumi.kubernetes.core.v1.inputs.ContainerPortArgs
import com.pulumi.kubernetes.core.v1.inputs.EnvFromSourceArgs
import com.pulumi.kubernetes.core.v1.inputs.EnvVarArgs
import com.pulumi.kubernetes.core.v1.inputs.EnvVarSourceArgs
import com.pulumi.kubernetes.core.v1.inputs.HTTPGetActionArgs
import com.pulumi.kubernetes.core.v1.inputs.ObjectFieldSelectorArgs
import com.pulumi.kubernetes.core.v1.inputs.PodSpecArgs
import com.pulumi.kubernetes.core.v1.inputs.PodTemplateSpecArgs
import com.pulumi.kubernetes.core.v1.inputs.ProbeArgs
import com.pulumi.kubernetes.core.v1.inputs.ResourceRequirementsArgs
import com.pulumi.kubernetes.core.v1.inputs.SecretEnvSourceArgs
import com.pulumi.kubernetes.core.v1.inputs.ServicePortArgs
import com.pulumi.kubernetes.core.v1.inputs.ServiceSpecArgs
import com.pulumi.kubernetes.meta.v1.inputs.LabelSelectorArgs
import com.pulumi.kubernetes.meta.v1.inputs.ObjectMetaArgs
import com.pulumi.resources.ComponentResource
import com.pulumi.resources.ComponentResourceOptions
import com.pulumi.resources.CustomResourceOptions

/**
 * Platform component that deploys a Spring Boot microservice to Kubernetes.
 *
 * Creates:
 *  - ConfigMap (when [SpringBootServiceArgs.config] is non-empty)
 *  - Deployment with Spring Boot Actuator health probes, resource limits,
 *    rolling update strategy, and standard labels
 *  - ClusterIP Service
 *
 * Convention over configuration: only [SpringBootServiceArgs.namespace] and
 * [SpringBootServiceArgs.image] are required. Everything else has sensible
 * Spring-Boot-on-Kubernetes defaults.
 *
 * Usage:
 * ```kotlin
 * val orders = SpringBootServiceComponent(
 *     name  = "orders",
 *     args  = SpringBootServiceArgs(
 *         namespace = ns.metadata().name(),
 *         image     = "registry.example.com/orders:1.2.0",
 *         partOf    = "commerce",
 *         profile   = "prod",
 *         config    = mapOf("SPRING_APPLICATION_NAME" to "orders"),
 *         secretEnvFromNames = listOf("orders-db"),
 *     )
 * )
 * ```
 */
class SpringBootServiceComponent(
    name: String,
    args: SpringBootServiceArgs,
    opts: ComponentResourceOptions? = null,
) : ComponentResource("platform:k8s:SpringBootService", name, opts) {

    /** The ConfigMap resource, or null when [SpringBootServiceArgs.config] is empty. */
    val configMap: ConfigMap?

    /** The Deployment resource. */
    val deployment: Deployment

    /** The ClusterIP Service resource. */
    val service: Service

    /** Resolved Kubernetes Service name. */
    val serviceName: Output<String>

    /** Cluster-internal URL, e.g. http://orders:80 */
    val internalUrl: Output<String>

    init {
        val appName = Naming.normalize(args.appName ?: name)

        val labels = Labels.standard(
            name      = appName,
            instance  = name,
            component = "service",
            partOf    = args.partOf,
            version   = args.version,
        )

        // Child resources are parented to this component so that
        // `pulumi destroy` and `pulumi up --target` work correctly.
        val childOpts = CustomResourceOptions.builder()
            .parent(this)
            .build()

        // ── ConfigMap ──────────────────────────────────────────────────────────
        configMap = if (args.config.isNotEmpty()) {
            ConfigMap(
                "$name-config",
                ConfigMapArgs.builder()
                    .metadata(
                        ObjectMetaArgs.builder()
                            .name(Naming.configMapName(appName))
                            .namespace(args.namespace)
                            .labels(labels)
                            .build()
                    )
                    .data(args.config)
                    .build(),
                childOpts,
            )
        } else null

        // ── Environment variables ──────────────────────────────────────────────
        val envVars = buildList<EnvVarArgs> {
            // Spring Boot conventions
            add(envVar("SPRING_PROFILES_ACTIVE", args.profile))
            add(envVar("SERVER_PORT", args.containerPort.toString()))

            // JVM tuning: cap heap, fix entropy source for faster startup
            add(envVar("JAVA_TOOL_OPTIONS", args.javaToolOptions))

            // Downward API: expose pod name for tracing/logging correlation
            add(
                EnvVarArgs.builder()
                    .name("POD_NAME")
                    .valueFrom(
                        EnvVarSourceArgs.builder()
                            .fieldRef(
                                ObjectFieldSelectorArgs.builder()
                                    .fieldPath("metadata.name")
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            add(
                EnvVarArgs.builder()
                    .name("POD_NAMESPACE")
                    .valueFrom(
                        EnvVarSourceArgs.builder()
                            .fieldRef(
                                ObjectFieldSelectorArgs.builder()
                                    .fieldPath("metadata.namespace")
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )

            // Service-specific extras
            args.env.forEach { (k, v) -> add(envVar(k, v)) }
        }

        val envFrom = buildList<EnvFromSourceArgs> {
            // ConfigMap first (lower precedence than Secrets)
            configMap?.let { cm ->
                add(
                    EnvFromSourceArgs.builder()
                        .configMapRef(
                            ConfigMapEnvSourceArgs.builder()
                                .name(Naming.configMapName(appName))
                                .build()
                        )
                        .build()
                )
            }
            // Secrets (higher precedence, can override ConfigMap keys)
            args.secretEnvFromNames.forEach { secretName ->
                add(
                    EnvFromSourceArgs.builder()
                        .secretRef(
                            SecretEnvSourceArgs.builder()
                                .name(secretName)
                                .build()
                        )
                        .build()
                )
            }
        }

        // ── Deployment ─────────────────────────────────────────────────────────
        deployment = Deployment(
            name,
            DeploymentArgs.builder()
                .metadata(
                    ObjectMetaArgs.builder()
                        .name(Naming.deploymentName(appName))
                        .namespace(args.namespace)
                        .labels(labels)
                        .build()
                )
                .spec(
                    DeploymentSpecArgs.builder()
                        .replicas(args.replicas)
                        .selector(
                            LabelSelectorArgs.builder()
                                .matchLabels(
                                    // Selector uses only stable identity labels (not version)
                                    mapOf(
                                        "app.kubernetes.io/name"     to appName,
                                        "app.kubernetes.io/instance" to name,
                                    )
                                )
                                .build()
                        )
                        // Convention: RollingUpdate — zero downtime for stateless services
                        .strategy(
                            DeploymentStrategyArgs.builder()
                                .type("RollingUpdate")
                                .rollingUpdate(
                                    RollingUpdateDeploymentArgs.builder()
                                        .maxSurge(1)
                                        .maxUnavailable(0)
                                        .build()
                                )
                                .build()
                        )
                        .template(
                            PodTemplateSpecArgs.builder()
                                .metadata(
                                    ObjectMetaArgs.builder()
                                        .labels(labels)
                                        .build()
                                )
                                .spec(
                                    PodSpecArgs.builder()
                                        .apply {
                                            args.serviceAccountName?.let { serviceAccountName(it) }
                                        }
                                        // Convention: don't run as root
                                        .automountServiceAccountToken(false)
                                        .containers(
                                            ContainerArgs.builder()
                                                .name(appName)
                                                .image(args.image)
                                                .imagePullPolicy("IfNotPresent")
                                                .ports(
                                                    ContainerPortArgs.builder()
                                                        .name("http")
                                                        .containerPort(args.containerPort)
                                                        .protocol("TCP")
                                                        .build()
                                                )
                                                .env(envVars)
                                                .envFrom(envFrom)
                                                .resources(
                                                    ResourceRequirementsArgs.builder()
                                                        .requests(
                                                            mapOf(
                                                                "cpu"    to args.resources.cpuRequest,
                                                                "memory" to args.resources.memoryRequest,
                                                            )
                                                        )
                                                        .limits(
                                                            mapOf(
                                                                "cpu"    to args.resources.cpuLimit,
                                                                "memory" to args.resources.memoryLimit,
                                                            )
                                                        )
                                                        .build()
                                                )
                                                // Startup probe: gives slow-starting JVMs extra time
                                                // before liveness kicks in. Prevents restart loops.
                                                .startupProbe(
                                                    ProbeArgs.builder()
                                                        .httpGet(httpProbe(args.startupPath, args.containerPort))
                                                        .initialDelaySeconds(10)
                                                        .periodSeconds(5)
                                                        .timeoutSeconds(3)
                                                        .failureThreshold(24)  // 24 × 5s = 2 min max startup
                                                        .build()
                                                )
                                                // Readiness: controls traffic. Uses Spring Boot readiness group.
                                                .readinessProbe(
                                                    ProbeArgs.builder()
                                                        .httpGet(httpProbe(args.readinessPath, args.containerPort))
                                                        .initialDelaySeconds(0)
                                                        .periodSeconds(10)
                                                        .timeoutSeconds(3)
                                                        .failureThreshold(3)
                                                        .successThreshold(1)
                                                        .build()
                                                )
                                                // Liveness: restarts stuck pods. Uses Spring Boot liveness group.
                                                .livenessProbe(
                                                    ProbeArgs.builder()
                                                        .httpGet(httpProbe(args.livenessPath, args.containerPort))
                                                        .initialDelaySeconds(0)
                                                        .periodSeconds(20)
                                                        .timeoutSeconds(3)
                                                        .failureThreshold(4)
                                                        .build()
                                                )
                                                .build()
                                        )
                                        .build()
                                )
                                .build()
                        )
                        .build()
                )
                .build(),
            childOpts,
        )

        // ── Service ────────────────────────────────────────────────────────────
        service = Service(
            "$name-svc",
            ServiceArgs.builder()
                .metadata(
                    ObjectMetaArgs.builder()
                        .name(Naming.serviceName(appName))
                        .namespace(args.namespace)
                        .labels(labels)
                        .build()
                )
                .spec(
                    ServiceSpecArgs.builder()
                        .type("ClusterIP")
                        .selector(
                            mapOf(
                                "app.kubernetes.io/name"     to appName,
                                "app.kubernetes.io/instance" to name,
                            )
                        )
                        .ports(
                            ServicePortArgs.builder()
                                .name("http")
                                .port(args.servicePort)
                                .targetPort(args.containerPort)
                                .protocol("TCP")
                                .build()
                        )
                        .build()
                )
                .build(),
            childOpts,
        )

        serviceName = Output.of(Naming.serviceName(appName))
        internalUrl = Output.format("http://%s:%s", serviceName, args.servicePort.toString())

        registerOutputs(
            mapOf(
                "serviceName"    to serviceName,
                "internalUrl"    to internalUrl,
                "deploymentName" to Output.of(Naming.deploymentName(appName)),
            )
        )
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    private fun envVar(name: String, value: String): EnvVarArgs =
        EnvVarArgs.builder().name(name).value(value).build()

    private fun httpProbe(path: String, port: Int): HTTPGetActionArgs =
        HTTPGetActionArgs.builder()
            .path(path)
            .port(port)
            .scheme("HTTP")
            .build()
}
