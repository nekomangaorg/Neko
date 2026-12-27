# Technical Proposal: Migrate Unit Tests from JUnit 4 to JUnit 5 (Jupiter)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Testing Modernization  
**Implementation State:** 🔴 Completely New Migration (244 Test Files Currently on JUnit 4)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) bundles `junit = "junit:junit:4.13.2"`, `mockk`, `kotest-assertions`, and `robolectric`. All 244 test files in `app/src/test/` import `org.junit.Test`, `org.junit.Before`, `org.junit.After`, and `org.junit.Assert.*`.
>
> **What This Proposal Adds:**
> This proposal introduces the JUnit 5 Platform (`junit-jupiter` + `junit-vintage-engine`) so new and migrated unit tests can use `@ParameterizedTest`, `@Nested` Given-When-Then hierarchies, `@DisplayName`, and parallel test execution while existing Robolectric tests continue running seamlessly via Vintage.

---

## 1. Executive Summary & Vision

JUnit 4 has been in maintenance mode for years. Many of Neko's core domain tests—such as chapter number parsing, missing-chapter gap detection, search operator parsing, backup row combining, and tracker status mapping—test large input/output matrices that require boilerplate loops in JUnit 4.

### The Objective
Enable JUnit Platform (`useJUnitPlatform()`) across modules, migrate pure Kotlin/MockK unit tests incrementally from JUnit 4 to JUnit 5 Jupiter, and keep Robolectric tests working cleanly via `junit-vintage-engine` until Robolectric's JUnit 5 support is adopted.

### Key Highlights
1. **Zero Big-Bang Rewrite**: `junit-vintage-engine` runs all 244 existing JUnit 4 tests immediately with zero breakage on Day 1.
2. **Table-Driven `@ParameterizedTest`**: Cuts test boilerplate for parsers, validators, mappers, and UseCases.
3. **Structured `@Nested` Grouping**: Organizes complex ViewModel and controller suites cleanly by Given-When-Then scenarios.
4. **Faster CI Runs**: Enables JUnit 5 parallel execution for pure stateless domain tests while keeping stateful/Injekt tests isolated via `@Isolated` or shared base extensions.

---

## 2. Migration Architecture

```mermaid
flowchart TD
    Gradle["Gradle testOptions { unitTests.all { it.useJUnitPlatform() } }"]
    Gradle --> Jupiter["junit-jupiter-engine\n(New & Migrated Pure Unit Tests)"]
    Gradle --> Vintage["junit-vintage-engine\n(Unmigrated JUnit 4 + Robolectric Tests)"]

    Jupiter --> PureTests["UseCases, Mappers, Parsers,\nViewModels, Controllers"]
    Vintage --> RoboTests["DatabaseMigrationsTest,\nRoom DAO Robolectric Suites"]
```

---

## 3. Technical Specifications

### 3.1 Version Catalog Additions

Add JUnit 5 BOM and engines to [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml):

- `junit5-bom = { group = "org.junit", name = "junit-bom", version.ref = "junit5Version" }`
- `junit5-jupiter-api` / `junit5-jupiter-params` / `junit5-jupiter-engine`
- `junit5-vintage-engine` (keeps `@RunWith(RobolectricTestRunner::class)` and JUnit 4 suites executing under `useJUnitPlatform()`)

### 3.2 Standardized JUnit 5 Test Extensions

Create reusable extensions in `app/src/test/java/org/nekomanga/testing/`:

- **`MainDispatcherExtension`**: Replaces JUnit 4 `@Rule` / `@Before` + `@After` boilerplate for `Dispatchers.setMain(...)` / `Dispatchers.resetMain()`.
- **`InjektResetExtension`**: Resets and cleans up `Injekt` test overrides (`Injekt = InjektScope(DefaultRegistrar())`) automatically after each test so tests never leak DI bindings into sibling tests.

### 3.3 Migration Rules

- Replace `org.junit.Test` -> `org.junit.jupiter.api.Test`.
- Replace `@Before` / `@After` -> `@BeforeEach` / `@AfterEach`.
- Replace `org.junit.Assert.*` with `org.junit.jupiter.api.Assertions.*` or Kotest assertions (already in `libs.bundles.tests`).
- Keep Robolectric `@RunWith(RobolectricTestRunner::class)` tests on Vintage until Robolectric JUnit 5 extension support is validated.

---

## 4. Phased Execution Plan

- [ ] **Step 1**: Add JUnit 5 BOM, Jupiter, and Vintage dependencies to [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml), enable `useJUnitPlatform()`, and verify all 244 existing tests pass unchanged.
- [ ] **Step 2**: Implement `MainDispatcherExtension` and `InjektResetExtension` test utilities.
- [ ] **Step 3**: Migrate pure Kotlin domain/usecase/mapper/parser tests first, converting repetitive test loops to `@ParameterizedTest`.
- [ ] **Step 4**: Migrate ViewModel, Controller, and Repository MockK tests to Jupiter.
- [ ] **Step 5**: Update the `test-pilot` subagent guidelines to default new non-Robolectric tests to JUnit 5 Jupiter.
