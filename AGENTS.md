# platform-k8s

Convention-over-configuration Pulumi Kotlin SDK for deploying Spring Boot microservices to Kubernetes.

## Build & dev

```bash
./gradlew build                 # builds all modules
./gradlew :platform-k8s-core:build
./gradlew :platform-k8s-springboot:build
./gradlew :services:orders-infra:build
./gradlew :services:payments-infra:build
```

Wrapper version: Gradle 8.13 (defined in `gradle/wrapper/gradle-wrapper.properties`). No tests exist in the repo yet.

## Module dependency chain

```
services/*-infra → platform-k8s-springboot → platform-k8s-core → com.pulumi:kubernetes
```

## Known quirks

- **Toolchain mismatch:** root `build.gradle.kts` sets `jvmToolchain(8)`; all submodules set `jvmToolchain(21)`. Root is likely wrong.
- **Single initial commit** — project scaffolding; expect missing infrastructure (CI, formatters, etc.).

## Adding a new service

1. Create `services/<name>-infra/build.gradle.kts` with `kotlin("jvm")` + `application` plugins, `mainClass.set("com.example.services.<name>.MainKt")`, and `jvmToolchain(21)`.
2. Register in `settings.gradle.kts` as `include("services:<name>-infra")`.
3. Add `implementation(project(":platform-k8s-springboot"))` dependency.
4. Deploy: `cd services/<name>-infra && pulumi stack init <env> && pulumi config set env <env> && pulumi up`.

## Architecture notes

- `SpringBootServiceComponent` — Pulumi `ComponentResource` creating ConfigMap + Deployment + ClusterIP Service.
- Only **2 required args**: `namespace` (Output<String>) and `image` (String). Everything else has production-safe defaults.
- Secrets are **pre-existing cluster resources** (managed by External Secrets Operator / Vault), referenced by name via `secretEnvFromNames`.
- Stack config `env` controls profile, replicas, and resource sizing per environment.
- See `README.md` for full args reference and deployment workflow.
