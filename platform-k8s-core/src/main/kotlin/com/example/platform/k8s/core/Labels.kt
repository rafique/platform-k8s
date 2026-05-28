package com.example.platform.k8s.core

/**
 * Convention: standard Kubernetes recommended labels.
 * https://kubernetes.io/docs/concepts/overview/working-with-objects/common-labels/
 */
object Labels {
    fun standard(
        name: String,
        instance: String = name,
        component: String = "service",
        partOf: String? = null,
        version: String? = null,
    ): Map<String, String> = buildMap {
        put("app.kubernetes.io/name", name)
        put("app.kubernetes.io/instance", instance)
        put("app.kubernetes.io/component", component)
        put("app.kubernetes.io/managed-by", "pulumi")
        partOf?.let { put("app.kubernetes.io/part-of", it) }
        version?.let { put("app.kubernetes.io/version", it) }
    }
}
