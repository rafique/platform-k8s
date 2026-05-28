package com.example.platform.k8s.core

/**
 * Convention: predictable resource name derivation.
 */
object Naming {
    /** Converts "orders-service" → "orders-service" (pass-through but validates) */
    fun normalize(name: String): String =
        name.lowercase().replace(Regex("[^a-z0-9-]"), "-").trimEnd('-')

    fun configMapName(appName: String) = "${normalize(appName)}-config"
    fun serviceName(appName: String)   = normalize(appName)
    fun deploymentName(appName: String) = normalize(appName)
}
