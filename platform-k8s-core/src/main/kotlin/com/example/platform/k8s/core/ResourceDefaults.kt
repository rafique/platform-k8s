package com.example.platform.k8s.core

/**
 * Convention: sensible JVM-container resource defaults for Spring Boot services.
 * Override at the service level only when genuinely required.
 */
data class ResourceProfile(
    val cpuRequest: String,
    val memoryRequest: String,
    val cpuLimit: String,
    val memoryLimit: String,
)

object ResourceDefaults {
    /**
     * Typical Spring Boot microservice on a shared cluster.
     * Memory is set conservatively; use JAVA_TOOL_OPTIONS to cap JVM heap.
     */
    val small  = ResourceProfile("100m",  "256Mi",  "500m",  "512Mi")
    val medium = ResourceProfile("250m",  "512Mi",  "750m",  "1Gi")
    val large  = ResourceProfile("500m",  "1Gi",    "1500m", "2Gi")

    /** Default when no profile is specified. */
    val default = medium
}
