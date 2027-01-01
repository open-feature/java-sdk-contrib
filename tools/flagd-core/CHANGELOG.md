# Changelog

## [4.0.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v3.0.0...dev.openfeature.contrib.tools.flagdcore-v4.0.0) (2026-12-28)


### `resolve` targeting operator

This release adds support for `resolve`, a terminal targeting operator: wherever a rule would return a variant name, it can return `resolve` instead, ending evaluation with that variant plus a custom reason and metadata ([ADR](https://github.com/open-feature/flagd/blob/main/docs/architecture-decisions/targeting-variant-metadata.md)).

Currently every rule-driven result reports `TARGETING_MATCH`, so consumers can't tell which branch of a rule fired, or why. With `resolve`, each branch can say so, e.g. reason `BETA_TESTER` with `details: "internal beta list"`.

> [!IMPORTANT]
> Upgrade flagd and all in-process providers before using `resolve` in flag configurations. Older versions don't support it, and fail to evaluate flags that use it.

See [flagd/#2090](https://github.com/open-feature/flagd/issues/2090) for the supported versions.

### ⚠ BREAKING CHANGES

* **flagd-core:** stop narrowing a number to an integer when that loses something ([#1957](https://github.com/open-feature/java-sdk-contrib/issues/1957))

### 🐛 Bug Fixes

* **flagd-core:** stop narrowing a number to an integer when that loses something ([#1957](https://github.com/open-feature/java-sdk-contrib/issues/1957)) ([5f144ad](https://github.com/open-feature/java-sdk-contrib/commit/5f144ad47c76e8023c79425c4e7e563b9e475f78))
* **flagd-core:** treat an empty targeting key as missing in fractional ([#2001](https://github.com/open-feature/java-sdk-contrib/issues/2001)) ([a908461](https://github.com/open-feature/java-sdk-contrib/commit/a90846158315fcc36ecd65a1ceb8ae9f65b7e386))


### ✨ New Features

* **flagd-core:** add resolve operator ([#1979](https://github.com/open-feature/java-sdk-contrib/issues/1979)) ([a6c8bd7](https://github.com/open-feature/java-sdk-contrib/commit/a6c8bd72538049e46db97d1ad123b78fb687ea81))
* json-logic++ (precompilation), improve e2e ([#1968](https://github.com/open-feature/java-sdk-contrib/issues/1968)) ([ad4ad04](https://github.com/open-feature/java-sdk-contrib/commit/ad4ad04f7ba23eb7e34fca8dcc21237ce30e1ba2))
* lossless numeric coercion and safe range ([#1959](https://github.com/open-feature/java-sdk-contrib/issues/1959)) ([d69a23f](https://github.com/open-feature/java-sdk-contrib/commit/d69a23fc9578a4ec03348f299753b61f3914794d))

## [3.0.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v2.0.4...dev.openfeature.contrib.tools.flagdcore-v3.0.0) (2026-10-15)


### ⚠ BREAKING CHANGES

* bucket on any context type; (fractional re-assignment) ([#1831](https://github.com/open-feature/java-sdk-contrib/issues/1831))

### ✨ New Features

* bucket on any context type; (fractional re-assignment) ([#1831](https://github.com/open-feature/java-sdk-contrib/issues/1831)) ([a6cc606](https://github.com/open-feature/java-sdk-contrib/commit/a6cc606b03a1a23986117f62f80157a2c7c935c9))

## [2.0.4](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v2.0.3...dev.openfeature.contrib.tools.flagdcore-v2.0.4) (2026-10-15)


### 🐛 Bug Fixes

* README, and update publish plugin ([16bd172](https://github.com/open-feature/java-sdk-contrib/commit/16bd172336eca43a1ba8b63b219bc5a3ece75742))

## [2.0.3](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v2.0.2...dev.openfeature.contrib.tools.flagdcore-v2.0.3) (2026-10-15)


### 🐛 Bug Fixes

* remove SBOM from maven bundle, README typo ([5eecf75](https://github.com/open-feature/java-sdk-contrib/commit/5eecf75229cf5cce2e54954cbc20049ec6132512))

## [2.0.2](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v2.0.1...dev.openfeature.contrib.tools.flagdcore-v2.0.2) (2026-10-15)


### 🐛 Bug Fixes

* **security:** update dependency com.fasterxml.jackson.core:jackson-databind to v2.22.2 [security] ([#1873](https://github.com/open-feature/java-sdk-contrib/issues/1873)) ([6be185a](https://github.com/open-feature/java-sdk-contrib/commit/6be185a5611a322292578f52c76dd2a677291d94))
* **security:** update vulnerability-updates to v2.22.3 [security] ([#1882](https://github.com/open-feature/java-sdk-contrib/issues/1882)) ([c8f021d](https://github.com/open-feature/java-sdk-contrib/commit/c8f021dd40760790d0ddd93f4f2dc58dc4b3f449))

## [2.0.1](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v2.0.0...dev.openfeature.contrib.tools.flagdcore-v2.0.1) (2026-08-20)


### 🐛 Bug Fixes

* **security:** update dependency com.fasterxml.jackson.core:jackson-databind to v2.22.1 [security] ([#1823](https://github.com/open-feature/java-sdk-contrib/issues/1823)) ([4f1ae9b](https://github.com/open-feature/java-sdk-contrib/commit/4f1ae9b5ac1bba9242aa3ff2ec5c43c94f7989fe))

## [2.0.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v1.2.0...dev.openfeature.contrib.tools.flagdcore-v2.0.0) (2026-06-02)


### ⚠ BREAKING CHANGES

* DISABLED is a successful evaluation (still defaults) ([#1800](https://github.com/open-feature/java-sdk-contrib/issues/1800))

### ✨ New Features

* DISABLED is a successful evaluation (still defaults) ([#1800](https://github.com/open-feature/java-sdk-contrib/issues/1800)) ([d732c35](https://github.com/open-feature/java-sdk-contrib/commit/d732c355597f85cbd914107f4ff63e9ef73d677d))

## [1.2.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v1.1.0...dev.openfeature.contrib.tools.flagdcore-v1.2.0) (2026-05-11)


### ✨ New Features

* intelligent enum for rule pre-compilation  ([#1791](https://github.com/open-feature/java-sdk-contrib/issues/1791)) ([d79f27c](https://github.com/open-feature/java-sdk-contrib/commit/d79f27cb38c09cd82a5e807ed04f5e583195e75f))

## [1.1.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v1.0.2...dev.openfeature.contrib.tools.flagdcore-v1.1.0) (2026-05-07)


### ✨ New Features

* switch to io.github.gzsombor json logic lib ([#1786](https://github.com/open-feature/java-sdk-contrib/issues/1786)) ([4f2c023](https://github.com/open-feature/java-sdk-contrib/commit/4f2c023a233f8a898b232cb18effd920a91dd64f))

## [1.0.2](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v1.0.1...dev.openfeature.contrib.tools.flagdcore-v1.0.2) (2026-04-30)


### 🐛 Bug Fixes

* various custom operator conformance fixes ([#1778](https://github.com/open-feature/java-sdk-contrib/issues/1778)) ([cced215](https://github.com/open-feature/java-sdk-contrib/commit/cced215af4ecbff010ae7bb4af82072224bc6eb0))

## [1.0.1](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v1.0.0...dev.openfeature.contrib.tools.flagdcore-v1.0.1) (2026-04-21)


### 🐛 Bug Fixes

* fixing null pointer exception error ([#1709](https://github.com/open-feature/java-sdk-contrib/issues/1709)) ([03d7966](https://github.com/open-feature/java-sdk-contrib/commit/03d796679e4cbc311c42413563fb8571be69da82))

## [1.0.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v0.2.0...dev.openfeature.contrib.tools.flagdcore-v1.0.0) (2026-04-02)


### ✨ New Features

* 1.0 flagd core transitive deps ([#1758](https://github.com/open-feature/java-sdk-contrib/issues/1758)) ([f81f2a9](https://github.com/open-feature/java-sdk-contrib/commit/f81f2a9ec8cd5e52fe7a2efd8b86466f2fc2c99b))

## [0.2.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v0.1.0...dev.openfeature.contrib.tools.flagdcore-v0.2.0) (2026-04-01)


### ⚠ BREAKING CHANGES

* fractional bucketing improvements ([#1740](https://github.com/open-feature/java-sdk-contrib/issues/1740))

### 🐛 Bug Fixes

* testkit dep hierarchy ([df3aa5b](https://github.com/open-feature/java-sdk-contrib/commit/df3aa5b61dbac91e9d8932a6ff25071500c5dd57))


### ✨ New Features

* add flagd-api-testkit module ([#1742](https://github.com/open-feature/java-sdk-contrib/issues/1742)) ([20e7181](https://github.com/open-feature/java-sdk-contrib/commit/20e71814c5d007a25ffe0fc2cf3f8ebe442e1eb1))
* fractional bucketing improvements ([#1740](https://github.com/open-feature/java-sdk-contrib/issues/1740)) ([0f0c440](https://github.com/open-feature/java-sdk-contrib/commit/0f0c44057c99840bb45c6e4f4d6dc135362f9329))

## [0.1.0](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v0.0.2...dev.openfeature.contrib.tools.flagdcore-v0.1.0) (2026-03-11)


### ⚠ BREAKING CHANGES

* graceful fallback to code default when no default variant resolved ([#1707](https://github.com/open-feature/java-sdk-contrib/issues/1707))

### ✨ New Features

* graceful fallback to code default when no default variant resolved ([#1707](https://github.com/open-feature/java-sdk-contrib/issues/1707)) ([71fd7d0](https://github.com/open-feature/java-sdk-contrib/commit/71fd7d052c87da24a657cc39bd91ae9be64245b9))

## [0.0.2](https://github.com/open-feature/java-sdk-contrib/compare/dev.openfeature.contrib.tools.flagdcore-v0.0.1...dev.openfeature.contrib.tools.flagdcore-v0.0.2) (2026-02-26)


### 🐛 Bug Fixes

* **security:** update dependency org.assertj:assertj-core to v3.27.7 [security] ([#1700](https://github.com/open-feature/java-sdk-contrib/issues/1700)) ([57e6287](https://github.com/open-feature/java-sdk-contrib/commit/57e6287200117ba6c994bd2b289e6b4bf7ab5f11))


### ✨ New Features

* extract core flagd evaluation and API modules ([#1696](https://github.com/open-feature/java-sdk-contrib/issues/1696)) ([fe98d88](https://github.com/open-feature/java-sdk-contrib/commit/fe98d88361a5c42ea6753e0828b66e0c6356c81a))

## Changelog
