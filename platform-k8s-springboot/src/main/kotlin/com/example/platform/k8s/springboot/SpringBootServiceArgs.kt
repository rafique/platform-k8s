package com.example.platform.k8s.springboot

import com.example.platform.k8s.core.ResourceDefaults
import com.example.platform.k8s.core.ResourceProfile
import com.pulumi.core.Output

/**
 * All arguments for a Spring Boot microservice deployment.
 *
 * Convention over configuration: only [namespace] and [image] are required.
 * Everything else has production-safe defaults derived from Spring Boot conventions.
 */
data class SpringBootServiceArgs(
    // ── Required ──────────────────────────────────────────────────────────────
    /** Kubernetes namespace Output (e.g. from a Namespace resource). */
    val namespace: Output<String>,
    /** Full image reference: registry/name:tag */
    val image: String,

    // ── Identity (defaults to Pulumi resource name) ────────────────────────────
    /** Kubernetes resource name — defaults to the Pulumi component name if null. */
    val appName: String? = null,
    /** app.kubernetes.io/part-of label — group related services (e.g. "commerce"). */
    val partOf: String? = null,
    /** Optional image version tag for the version label. */
    val version: String? = null,

    // ── Scaling ────────────────────────────────────────────────────────────────
    val replicas: Int = 2,

    // ── Networking ────────────────────────────────────────────────────────────
    /** Container port. Convention: Spring Boot default 8080. */
    val containerPort: Int = 8080,
    /** ClusterIP service port. Convention: 80 → 8080 inside pod. */
    val servicePort: Int = 80,

    // ── Spring Boot runtime ───────────────────────────────────────────────────
    /** Maps to SPRING_PROFILES_ACTIVE. */
    val profile: String = "default",
    /**
     * JVM flags injected via JAVA_TOOL_OPTIONS.
     * Convention: -XX:MaxRAMPercentage=75 caps heap at 75% of container limit,
     * and /dev/urandom prevents entropy-blocked startup.
     */
    val javaToolOptions: String = "-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/./urandom",

    // ── Configuration ─────────────────────────────────────────────────────────
    /** Key/value pairs injected into a ConfigMap and loaded via envFrom. */
    val config: Map<String, String> = emptyMap(),
    /** Extra individual env vars (not promoted to ConfigMap). */
    val env: Map<String, String> = emptyMap(),
    /** Names of existing Kubernetes Secrets to load via envFrom. */
    val secretEnvFromNames: List<String> = emptyList(),

    // ── Resources ─────────────────────────────────────────────────────────────
    val resources: ResourceProfile = ResourceDefaults.default,

    // ── Health probes ─────────────────────────────────────────────────────────
    /**
     * Convention: use Spring Boot Actuator health groups.
     * Requires management.endpoint.health.probes.enabled=true
     * (auto-configured in K8s environments since Spring Boot 2.3).
     */
    val readinessPath: String = "/actuator/health/readiness",
    val livenessPath: String  = "/actuator/health/liveness",
    val startupPath: String   = "/actuator/health/liveness",

    // ── RBAC / identity ───────────────────────────────────────────────────────
    /** Optional Kubernetes ServiceAccount name to attach to pods. */
    val serviceAccountName: String? = null,
)
