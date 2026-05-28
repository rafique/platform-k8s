# platform-k8s

A multi-module Gradle project that provides a **convention-over-configuration Pulumi Kotlin SDK** for deploying Spring Boot microservices to Kubernetes — without writing YAML or repeating boilerplate.

The platform component encapsulates all Kubernetes best practices (health probes, rolling updates, resource limits, label conventions, config injection) into a single `SpringBootServiceComponent`. Each microservice stack only specifies what makes it _different_ from the defaults.

---

## Repository Structure

```
platform-k8s/
├── settings.gradle.kts
├── build.gradle.kts
│
├── platform-k8s-core/              # Shared primitives (labels, naming, resource profiles)
│   └── src/main/kotlin/com/example/platform/k8s/core/
│       ├── Labels.kt
│       ├── Naming.kt
│       └── ResourceDefaults.kt
│
├── platform-k8s-springboot/        # Golden-path ComponentResource
│   └── src/main/kotlin/com/example/platform/k8s/springboot/
│       ├── SpringBootServiceArgs.kt
│       └── SpringBootServiceComponent.kt
│
└── services/
    ├── orders-infra/               # Sample microservice — orders
    │   └── src/main/kotlin/…/orders/Main.kt
    └── payments-infra/             # Sample microservice — payments
        └── src/main/kotlin/…/payments/Main.kt
```

---

## Prerequisites

| Tool | Minimum version | Notes |
|------|----------------|-------|
| JDK | 21 | Temurin or Corretto recommended |
| Gradle | 8.x (wrapper included) | Run via `./gradlew` |
| Pulumi CLI | 3.x | `brew install pulumi` or [pulumi.com/docs/install](https://www.pulumi.com/docs/install/) |
| kubectl | 1.28+ | For cluster interaction |
| Docker | 24+ | Required by kind |
| kind or k3s | latest | Local cluster for development |

### Install Pulumi CLI

```bash
curl -fsSL https://get.pulumi.com | sh
```

### Create a local kind cluster

```bash
kind create cluster --name dev
kubectl cluster-info --context kind-dev
```

---

## Modules

### `platform-k8s-core`

Stateless utilities shared across all platform and service modules.

| Class / Object | Purpose |
|----------------|---------|
| `Labels` | Generates the standard `app.kubernetes.io/*` label set |
| `Naming` | Normalises resource names (`orders-Service` → `orders-service`) |
| `ResourceDefaults` | Named resource profiles: `small`, `medium` (default), `large` |

#### Resource profiles

| Profile | CPU request | Memory request | CPU limit | Memory limit |
|---------|-------------|----------------|-----------|--------------|
| `small` | 100m | 256Mi | 500m | 512Mi |
| `medium` | 250m | 512Mi | 750m | 1Gi |
| `large` | 500m | 1Gi | 1500m | 2Gi |

---

### `platform-k8s-springboot`

The **golden path** for all Spring Boot microservices.

#### `SpringBootServiceComponent`

A Pulumi `ComponentResource` that creates three child resources:

1. **`ConfigMap`** — created only when `config` is non-empty; loaded into the pod via `envFrom`
2. **`Deployment`** — see conventions below
3. **`ClusterIP Service`** — port `80 → containerPort` (default `8080`)

Outputs exported by the component:

| Output | Description |
|--------|-------------|
| `serviceName` | Resolved Kubernetes Service name |
| `internalUrl` | Cluster-internal URL, e.g. `http://orders:80` |
| `deploymentName` | Resolved Deployment name |

#### `SpringBootServiceArgs`

Full reference of all arguments, their defaults, and why those defaults were chosen.

| Argument | Type | Default | Convention rationale |
|----------|------|---------|----------------------|
| `namespace` | `Output<String>` | _required_ | — |
| `image` | `String` | _required_ | — |
| `appName` | `String?` | Pulumi resource name | Normalised via `Naming.normalize()` |
| `partOf` | `String?` | `null` | `app.kubernetes.io/part-of` groups related services |
| `version` | `String?` | `null` | `app.kubernetes.io/version` label |
| `replicas` | `Int` | `2` | HA minimum for production stateless services |
| `containerPort` | `Int` | `8080` | Spring Boot default server port |
| `servicePort` | `Int` | `80` | Ergonomic internal URL `http://orders:80` |
| `profile` | `String` | `"default"` | Maps to `SPRING_PROFILES_ACTIVE` |
| `javaToolOptions` | `String` | `"-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/./urandom"` | Caps heap at 75% of container memory limit; fixes entropy-blocked startup (see [JVM notes](#jvm-notes)) |
| `config` | `Map<String, String>` | `emptyMap()` | Key/value pairs injected into ConfigMap → `envFrom` |
| `env` | `Map<String, String>` | `emptyMap()` | Individual env vars not promoted to ConfigMap |
| `secretEnvFromNames` | `List<String>` | `emptyList()` | Names of pre-existing K8s Secrets to inject via `envFrom` |
| `resources` | `ResourceProfile` | `ResourceDefaults.medium` | T-shirt sizing; override with `ResourceDefaults.small/large` |
| `readinessPath` | `String` | `"/actuator/health/readiness"` | Spring Boot K8s health group (requires `probes.enabled=true`) |
| `livenessPath` | `String` | `"/actuator/health/liveness"` | Spring Boot K8s health group |
| `startupPath` | `String` | `"/actuator/health/liveness"` | Reuses liveness endpoint during startup window |
| `serviceAccountName` | `String?` | `null` | Attach a ServiceAccount for RBAC / Vault workload identity |

---

## Baked-in Kubernetes Conventions

### Labels

All resources receive the full [Kubernetes recommended label set](https://kubernetes.io/docs/concepts/overview/working-with-objects/common-labels/):

```
app.kubernetes.io/name        → appName
app.kubernetes.io/instance    → Pulumi resource name
app.kubernetes.io/component   → "service"
app.kubernetes.io/managed-by  → "pulumi"
app.kubernetes.io/part-of     → partOf (when set)
app.kubernetes.io/version     → version (when set)
```

### Deployment strategy

```
strategy: RollingUpdate
  maxSurge:       1   # one extra pod during rollout
  maxUnavailable: 0   # no downtime — new pod must be Ready before old is removed
```

This ensures zero-downtime rolling deploys for stateless services.

### Health probes

Three probes are configured in sequence, all using Spring Boot Actuator HTTP endpoints:

```
Startup   → /actuator/health/liveness   (24 × 5s = 2 min max window)
Readiness → /actuator/health/readiness  (controls traffic routing)
Liveness  → /actuator/health/liveness   (triggers pod restart on failure)
```

The **startup probe** is critical for JVM services: it gives the container up to 2 minutes to initialise before the liveness probe activates. Without it, Kubernetes can restart pods in a loop while the JVM is still loading classes.

Enable Spring Boot's Kubernetes health groups in `application.properties` or as a config entry:

```properties
management.endpoint.health.probes.enabled=true
management.endpoints.web.exposure.include=health,info,prometheus
```

> Spring Boot 2.3+ auto-enables health groups when it detects a Kubernetes environment.

### Downward API

Every pod receives two environment variables injected via the Downward API:

```
POD_NAME       → metadata.name
POD_NAMESPACE  → metadata.namespace
```

These support structured logging correlation (e.g. Logback MDC), distributed tracing, and metrics tagging without any application code changes.

### JVM notes

Two JVM flags are injected via `JAVA_TOOL_OPTIONS` by default:

| Flag | Problem solved |
|------|---------------|
| `-XX:MaxRAMPercentage=75` | Without this, the JVM calculates its heap based on _host_ memory, not the container limit. This causes OOMKilled pods. The flag caps heap at 75% of `limits.memory`. |
| `-Djava.security.egd=file:/dev/./urandom` | Java's SecureRandom blocks on `/dev/random` in containers, causing startup delays of 50–180 seconds. This switches to a non-blocking source. |

Override `javaToolOptions` in `SpringBootServiceArgs` to add GC flags, JFR, or remote debugging.

### Security defaults

- `automountServiceAccountToken: false` — pods do not receive a mounted service account token unless `serviceAccountName` is explicitly set. This follows the principle of least privilege.
- `imagePullPolicy: IfNotPresent` — suitable for tagged images; change to `Always` for `latest`-tagged images in CI environments.

---

## Adding a New Microservice

1. Create a new Gradle submodule under `services/`:

```bash
mkdir -p services/my-service-infra/src/main/kotlin/com/example/services/myservice
```

2. Add to `settings.gradle.kts`:

```kotlin
include("services:my-service-infra")
```

3. Create `services/my-service-infra/build.gradle.kts`:

```kotlin
plugins {
    kotlin("jvm")
    application
}

dependencies {
    implementation(project(":platform-k8s-springboot"))
}

application {
    mainClass.set("com.example.services.myservice.MainKt")
}

kotlin { jvmToolchain(21) }
```

4. Write the stack entrypoint — only specify what differs from platform defaults:

```kotlin
package com.example.services.myservice

import com.example.platform.k8s.springboot.SpringBootServiceArgs
import com.example.platform.k8s.springboot.SpringBootServiceComponent
import com.pulumi.Pulumi
import com.pulumi.kubernetes.core.v1.Namespace
import com.pulumi.kubernetes.core.v1.NamespaceArgs
import com.pulumi.kubernetes.meta.v1.inputs.ObjectMetaArgs

fun main() {
    Pulumi.run { ctx ->
        val ns = Namespace(
            "apps",
            NamespaceArgs.builder()
                .metadata(ObjectMetaArgs.builder().name("apps").build())
                .build()
        )

        val svc = SpringBootServiceComponent(
            name = "my-service",
            args = SpringBootServiceArgs(
                namespace = ns.metadata().name(),
                image     = "registry.example.com/my-service:1.0.0",
                partOf    = "my-domain",
                config    = mapOf(
                    "SPRING_APPLICATION_NAME" to "my-service",
                ),
                secretEnvFromNames = listOf("my-service-db"),
            )
        )

        ctx.export("serviceUrl", svc.internalUrl)
    }
}
```

5. Initialise the Pulumi stack and deploy:

```bash
cd services/my-service-infra
pulumi stack init dev
pulumi config set env dev
pulumi up
```

---

## Deployment Workflow

### Development (kind)

```bash
# Create a local kind cluster
kind create cluster --name dev

# Deploy a service
cd services/orders-infra
pulumi stack init dev
pulumi config set env dev
pulumi up

# Watch pods come up
kubectl get pods -n apps -w

# Port-forward to test locally
kubectl port-forward svc/orders 8080:80 -n apps
curl http://localhost:8080/actuator/health
```

### Production

```bash
# Point kubeconfig at your production cluster
export KUBECONFIG=~/.kube/config-prod

cd services/orders-infra
pulumi stack init prod
pulumi config set env prod
pulumi up --diff        # Preview changes before applying
pulumi up
```

---

## Secret Management

Secrets are _not_ created by these modules. They are expected to exist in the cluster before the service is deployed, typically provisioned by [HashiCorp Vault](https://developer.hashicorp.com/vault) via the [External Secrets Operator (ESO)](https://external-secrets.io/).

Reference them by name in `secretEnvFromNames`:

```kotlin
secretEnvFromNames = listOf("orders-db", "orders-oauth2"),
```

The component loads these as `envFrom.secretRef`, giving them higher precedence than ConfigMap values.

---

## Dependency Graph

```
services/orders-infra
    └── platform-k8s-springboot
            └── platform-k8s-core
                    └── com.pulumi:kubernetes (Pulumi Java SDK)
```

---

## Roadmap / Suggested Extensions

| Feature | Description |
|---------|-------------|
| `HorizontalPodAutoscaler` | Add `hpa: HpaArgs?` to `SpringBootServiceArgs`; auto-create HPA based on CPU/memory targets |
| `Ingress` | Add `ingress: IngressArgs?` with hostname, path, TLS, and annotation conventions |
| `NetworkPolicy` | Default deny-all with an allow rule for known consumers |
| `PodDisruptionBudget` | Auto-create with `minAvailable = replicas - 1` for production stacks |
| Vault ESO integration | Add helper to create `ExternalSecret` CRDs alongside the deployment |
| Startup time override | Expose `startupMaxSeconds` to compute `failureThreshold` dynamically |
| Custom liveness overrides | Allow per-service probe tuning for non-standard health endpoints |

---

## Design Principles

**Convention over configuration** — the component knows what a Spring Boot microservice on Kubernetes looks like. Developers specify only the delta from those conventions.

**Platform as internal API** — `SpringBootServiceArgs` is a versioned contract. Breaking changes to argument names or defaults should be treated with the same care as a public API change.

**No YAML** — all Kubernetes resources are expressed as typed Kotlin objects via the Pulumi Java SDK. IDE autocompletion, type checking, and refactoring work as expected.

**Escape hatches over generality** — the component is deliberately narrow. When a service genuinely needs something the component does not support, add a focused override argument rather than making the component fully generic.
