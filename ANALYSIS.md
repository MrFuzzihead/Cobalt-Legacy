# Cobalt-Legacy Analysis

**Snapshot reviewed:** `Cobalt-Legacy` at `a8c0113` (2026-10-16), version `0.9.9`, Java 17 bytecode. The checkout is a fork of `cc-tweaked/Cobalt`; the consumer is `Computercraft-Legacy` (Minecraft 1.7.10, GTNH build conventions).

**Method:** Read the full build, source, tests, CI, and consumer integration; ran `./gradlew test`, `./gradlew assemble`, `./gradlew checkerDoubles checkerNonNull`, and dependency reports on Windows with a JDK 25 launcher/Gradle toolchain 17. In parallel I used Plan/Explore/general-purpose subagents for build/JitPack, core runtime, libraries/compiler/API, dead code, and testing. Findings below were cross-checked against the source; a few subagent claims that did not hold up were dropped or corrected (for example, `Pause`/`UnwindState` are used by bytecode instrumentation and `LuaString` really does implement ropes).

---

## 1. Executive summary

- **The library is clean and small:** 102 main Java files (~22.7k lines), one Kotlin build-tools module (~1.9k lines), **zero external runtime dependencies**, and a working Java 17 build. `assemble` produces `cobalt-0.9.9.jar` (187 classes, major version 61, including `module-info.class`) and `cobalt-0.9.9-sources.jar`.
- **CI does not publish jars:** `.github/workflows/main-ci.yml` only runs `./gradlew build --no-daemon` on Ubuntu/Java 17. The jars exist only on the ephemeral runner. Add artifact upload and a tag release job.
- **JitPack is not ready yet:** there is no `jitpack.yml`, no git tags, and the version is hardcoded to `0.9.9` (two commits past the 0.9.9 bump). JitPack defaults to a JDK too old for Gradle 9.5.1. Add a `jitpack.yml` that selects JDK 17, tag a fork release, and verify the JitPack coordinate.
- **GTNH convention plugin is not appropriate here:** Cobalt is not a Minecraft mod. Borrow GTNH patterns (tag-driven versioning, CI artifacts, release workflow, publishing hygiene), not `gtnhconvention`/RFG/Jabel.
- **Tests are broad but have real gaps and are Windows-fragile:** about 640 test cases cover Lua semantics, upstream Lua 5.1/5.3 scripts, bytecode goldens, coroutine scripts, spec tests, and doubles. On this Windows checkout, 7 tests fail for platform/harness reasons (5 CRLF golden listings, 2 file-system tests). There is no JaCoCo, no coverage floor, no fuzz/property suite, and several subsystems lack direct tests.
- **The highest-value code fixes are safety and coroutine-state issues:** malformed `BytecodeLoader` input can crash/OOM, `table.create` can allocate absurd sizes, `string.gsub` loses its offset across yields, and `LuaThread`/`DebugState` error cleanup has state leaks/truncation. Standard-library edge cases (negative zero, `bit32.arshift`, `string.pack`, `%x/%u` with NaN/Inf, hex exponent overflow) are also worth fixing.
- **Big easy wins:** remove unused build-tools coroutines dependency, fix the build-tools jar `Main-Class`, fix the checker output-directory collision, add `.gitattributes`, clean unreferenced test fixtures, and add JaCoCo + CI report artifacts.

### Priority cheat sheet

| Priority | Work |
|---|---|
| P0 | Add CI artifact/release jobs; add `.gitattributes` and fix Windows test portability; add `jitpack.yml` + tag/versioning. |
| P0 | Fix `BytecodeLoader` validation, `table.create`/table allocation bounds, `gsub` yield state, and `LuaThread` error-frame cleanup. |
| P1 | Add JaCoCo + coverage report artifacts; add tests for the bugs above and for interrupt/unwind/debug/compiler errors. |
| P1 | Fix `string.format` NaN/Inf, negative zero, `bit32.arshift`, `string.pack`, `table.unpack` slow path, hex exponent overflow, resume paths. |
| P1 | Harden build: checker output dir, explicit clean task, build-tools manifest, drop unused deps, config cache. |
| P2 | Performance work (frame stack pooling, FORLOOP boxing, `LuaDouble` formatting, metatable cache), refactors, feature ports. |

---

## 2. Gradle build, CI, JitPack, and GTNH comparison

### 2.1 Current build setup

| Area | Finding |
|---|---|
| Plugins | Only `java` and `maven-publish` (`build.gradle.kts:3-6`). No `java-library`, no convention plugin. |
| Coordinates | `group = "cc.tweaked"`, `version = "0.9.9"` hardcoded (`build.gradle.kts:8-9`). `settings.gradle.kts` sets `rootProject.name = "cobalt"` and includes `build-tools`. |
| Toolchain | Java 17 toolchain; `withSourcesJar()` (`build.gradle.kts:11-17`). No `foojay-resolver`, `gradle.properties`, or daemon JVM pin. Gradle wrapper is 9.5.1 (`gradle-wrapper.properties:3`), which itself requires a JDK 17+ launcher. |
| Repositories | `mavenCentral()` only (`build.gradle.kts:19-21`). |
| Compile/instrument flow | `compileJava` emits to `build/classes/uninstrumentedJava/main`, then `instrumentJava` (a `JavaExec` running `cc.tweaked.cobalt.build.MainKt`) rewrites classes into `build/classes/java/main` (`build.gradle.kts:106-131`). The ASM pass generates coroutine/unwind classes and lambda classes; verified 164 uninstrumented vs 187 final classes. `mainSource.compiledBy(instrumentJava)` wires consumers to the instrumented output. |
| Fragility in instrumentation | `instrumentJava` depends on the string-named `cleanInstrumentJava` (`build.gradle.kts:113`), which is not declared in the repo; it resolves through Gradle's implicit `clean<TaskName>` rule. The hardcoded directory string (`:110`) and configuration-time `.get()` calls (`:122-123`) are also brittle. Replace with an explicit `Delete` task or cleaner build wiring. |
| Checker Framework | Two `JavaCompile` tasks run `-proc:only`: `checkerDoubles` (SignednessChecker on `cc.tweaked.cobalt.internal.doubles`) and `checkerNonNull` (NullnessChecker on `cc.tweaked.cobalt`), using Checker Framework 4.1.0 and JDK compiler `--add-exports`/`--add-opens` (`build.gradle.kts:54-104`). Both use the same output directory `classes/java/mainDoubles` (`:65`) even though the second is named `mainNonNull`; this is an output collision waiting to cause cache/up-to-date weirdness. Both passed locally. |
| Lint/compiler | `-Xlint` is applied to every `JavaCompile` (`:170-172`) with no `-Werror`; local build emits 15 warnings (missing explicit constructors, `OP_TFORLOOP` fallthrough, unchecked cast in `BaseLib:348`, etc.). |
| Tests | `useJUnitPlatform()`, logging only skipped/failed (`:174-179`). Test deps above. No test task heap/timeout/parallel configuration. |
| Benchmark | `benchmark` task runs `cc.tweaked.cobalt.benchmark.BenchmarkFull` on the test runtime classpath (`:181-186`), not attached to `build`. |
| Publishing | Publication `maven` from `components["java"]`; POM still points at upstream `cc-tweaked/Cobalt` URLs (`:138-157`), lists only MIT (not `LICENSE.doubles`), and publishes to `https://maven.squiddev.cc` with `PasswordCredentials` (`:162-167`). No local/GitHub Packages/JitPack repository, no signing, no javadoc jar. Verified no runtime/test/build deps leak into the POM or Gradle module metadata. |
| Build-tools | Kotlin JVM 2.3.21 + application plugin (`build-tools/build.gradle.kts:1-26`); Java 17; ASM 9.9 bundle; SLF4J 2.0.17; Kotlin stdlib + unused `kotlinx-coroutines-core` 1.10.2. `tasks.jar` sets `Main-Class` to `cc.tweaked.cobalt.build.Main` (`:25`) but the compiled top-level class is `MainKt`; the root build uses the correct `MainKt` (`build.gradle.kts:118`), while the build-tools jar/start scripts are wrong. |
| CI | `.github/workflows/main-ci.yml`: push/PR on Ubuntu, setup-java 17 Temurin, `./gradlew build --no-daemon`. No Gradle cache action, no `chmod +x`, no artifact upload, no test report upload, no tag/release job, no permissions/concurrency block. |
| Reproducibility | No explicit `isPreserveFileTimestamps=false` / `isReproducibleFileOrder=true`; the local jar happened to have normalized 1980 timestamps, but make this explicit. `gradlew` is committed executable (`100755`). No `.gitattributes` and no `gradle.properties`. |

**Verified local results:**

- `./gradlew assemble --no-daemon`: success. Produced `build/libs/cobalt-0.9.9.jar` (357,718 bytes, 187 classes, all major 61, includes `module-info.class`) and `build/libs/cobalt-0.9.9-sources.jar` (253,750 bytes).
- `./gradlew checkerDoubles checkerNonNull --no-daemon`: both tasks succeed (with warnings).
- `./gradlew test --no-daemon`: 640 tests completed per Gradle output (641 test cases in JUnit XML), **7 failed, 48 skipped** (~586 passed). Details in section 4.

### 2.2 GTNH-ecosystem comparison

Inspected `Computercraft-Legacy`, `CCTweaks-Legacy`, `SolarFlux-Legacy`, `Sync-Legacy`, and `AdditionalPipes-Legacy`.

| GTNH fork convention | Cobalt today | Applicability |
|---|---|---|
| `com.gtnewhorizons.gtnhconvention` in `build.gradle.kts`, `gtnhsettingsconvention` in `settings.gradle.kts` | Plain `java` + `maven-publish` | **Do not apply.** The convention is built around RetroFuturaGradle, Minecraft userdev, mod metadata, Mixin/AT, and Java 8/Jabel assumptions. Cobalt is a pure Java 17 library. |
| Shared `GTNewHorizons/GTNH-Actions-Workflows` build/test and release-tags workflows; per-repo game-test/smoke workflows | Single hand-written Ubuntu job | **Borrow the pattern, not the reusable workflow:** custom build + artifact + release jobs fit Cobalt better. |
| Tag-derived versioning (Palantir git-version / `VERSION`) and release workflows | Hardcoded `0.9.9`, no tags | **Adopt:** derive version from tag/`VERSION`, tag releases. |
| Java 25 daemon, JvmDowngrader down to Java 8, shadow + minimize + relocate under `dan200.computercraft.shadow` | Java 17 target, plain jar | **Keep Cobalt at Java 17.** CC-Legacy already downgrades the shadowed Cobalt jar (`enableModernJavaSyntax = jvmDowngrader`, `downgradeTargetVersion = 8`, `shadowImplementation("cc.tweaked:cobalt:0.9.9")`). If a direct Java 8 artifact is ever required, produce a secondary downgraded jar; do not rewrite Cobalt's source for Java 8. |
| Spotless/Blowdryer, Checkstyle (`AvoidStarImport`), checkstyle on Java 25 | Tabs per `.editorconfig`; 108 wildcard imports | **Don't import GTNH's style rules blindly** — they would fail on existing wildcard imports and formatting. Adopt only if separately configured and accepted. |
| CurseMaven/Modrinth/CurseForge repos and publishing | Maven Central; publishes to SquidDev Maven | **Not applicable**; keep Maven Central + JitPack/GitHub Packages. |
| `jitpack.yml`: CCTweaks/SolarFlux/AdditionalPipes use `setupCIWorkspace` (GTNH tasks); Sync uses `jdk: openjdk17` and `install: ./gradlew publishToMavenLocal -x test -x check` | Missing | **Adopt Sync's pattern** adapted to Cobalt (no `setupCIWorkspace`). |
| Wrappers vary (Gradle 9.7.1 / 9.3.1) and `.java-version`/daemon pin 25 | Gradle 9.5.1, no pin | Optional: pin daemon JVM or add toolchain resolver; CI/JitPack can simply install JDK 17. |

**Takeaway:** keep Cobalt's lightweight build. Add only the portable conventions: CI caching/artifact upload, tag-driven versioning/release, publishing metadata for the fork, `.gitattributes`, config cache, reproducible archives, and javadoc jar.

### 2.3 CI jar production and JitPack for `CC-Legacy`

**CI today:** `./gradlew build` does run `assemble` + `check` (tests + checkers), so a green build proves the jar builds, but Actions discards `build/libs`. It is not downloadable through the Actions UI/API. Recommended workflow:

```yaml
name: Build
on:
  push:
    branches: [ main ]
    tags: [ '*' ]
  pull_request:
  workflow_dispatch:

permissions:
  contents: read

concurrency:
  group: ${{ github.workflow }}-${{ github.ref }}
  cancel-in-progress: true

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'
      - uses: gradle/actions/setup-gradle@v4
      - name: Make wrapper executable
        run: chmod +x ./gradlew
      - name: Build, test, and run Checker Framework
        run: ./gradlew build --stacktrace
      - name: Upload jars and reports
        uses: actions/upload-artifact@v4
        with:
          name: cobalt-jars-${{ github.sha }}
          path: |
            build/libs/*.jar
            build/reports/tests/test/
            build/reports/jacoco/
          if-no-files-found: error
      - name: Upload test results on failure
        if: failure()
        uses: actions/upload-artifact@v4
        with:
          name: cobalt-test-results
          path: build/test-results/test/
```

Add a tag job (`permissions: contents: write`) that downloads the jars and creates a GitHub Release, or publish to a repository the fork controls with secrets. `cobalt-0.9.9.jar` and its sources jar are the artifacts users need.

**JitPack:**

- Missing: `jitpack.yml`, git tags, fork-aware versioning. JitPack defaults to an old JDK; Gradle 9.5.1 will not run on it, and Cobalt's toolchain requires JDK 17. A minimal config:

```yaml
jdk:
  - openjdk17
before_install:
  - chmod +x ./gradlew
install:
  - ./gradlew publishToMavenLocal -x test -x check --no-daemon
```

`-x test -x check` keeps JitPack fast and avoids downloading JUnit/JMH/Checker Framework there; GitHub Actions should remain the verification gate. If you want JitPack to verify as well, drop those exclusions.

- **Coordinates:** JitPack's GitHub coordinates are `com.github.MrFuzzihead:Cobalt-Legacy:<tag-or-branch-or-commit>`. Because the build includes a `build-tools` subproject, JitPack may expose the root module as `com.github.MrFuzzihead.Cobalt-Legacy:cobalt:<tag>`; verify on the first tag build (`https://jitpack.io/com/github/MrFuzzihead/Cobalt-Legacy/<tag>/build.log`). `build-tools` has no publication and should not appear. JitPack re-hosts under `com.github.*` regardless of `group = "cc.tweaked"`, as demonstrated by CCTweaks-Legacy consuming CC-Legacy as `com.github.MrFuzzihead:Computercraft-Legacy:3.5.0:dev`.
- **Tags/version:** no tags exist (`git tag -l` empty). `HEAD` is two commits past the 0.9.9 version bump (`5df90f0`), so publishing this tree as `0.9.9` would collide in meaning with the upstream SquidDev release. Tag a fork version (e.g. `0.9.10` or `0.9.9-fork.1`) and derive `version` from `VERSION`/tag rather than hardcoding, or at least bump it per release.
- **How CC-Legacy consumes Cobalt:** `Computercraft-Legacy/dependencies.gradle:51` uses `shadowImplementation("cc.tweaked:cobalt:0.9.9")` from `maven.squiddev.cc` (`repositories.gradle:4`). To consume this fork instead: add `maven { url = uri("https://jitpack.io") }` to CC-Legacy's repositories and change the dependency coordinate to the fork's JitPack coordinate. The fork cannot publish to `maven.squiddev.cc` without SquidDev's credentials; the existing `publishing { repositories { maven("https://maven.squiddev.cc") ... } }` block should be gated/replaced for fork releases.
- **Java 17 integration:** Cobalt uses records, sealed/non-sealed classes, pattern matching, switch expressions, `var`, and Java 9+ APIs (`Arrays.mismatch/equals`, `Objects.requireNonNullElse`); its jar classes and `module-info.class` are major version 61. CC-Legacy handles this by compiling at Java 25 and downgrading shadowed code to Java 8 with JvmDowngrader (`addon.gradle.kts:356-360` explicitly notes Cobalt's Java 17 class files and `java.lang.Record`; check `Computercraft-Legacy/gradle.properties` for `enableModernJavaSyntax = jvmDowngrader` and `downgradeTargetVersion = 8`). The downgraded CC jar contains relocated Cobalt classes under `dan200/computercraft/shadow/...` at major 52 with no `module-info.class`. Direct consumers must be Java 17+ or use the same shadow + downgrade approach. If a direct Java 8 artifact is needed later, adding a JvmDowngrader-produced secondary jar is more realistic than rewriting Cobalt to Java 8.

### 2.4 Build recommendations

**P0**
1. Replace the CI workflow with artifact upload (+ report upload) and add a tag release workflow; use `gradle/actions/setup-gradle@v4`.
2. Add `jitpack.yml`, tag a fork release, derive version from tag/`VERSION`, and test the JitPack coordinate in CC-Legacy (add JitPack repo).
3. Add `.gitattributes` (`* text eol=lf`, binary jars) to fix Windows CRLF snapshot failures and preserve LF for `gradlew`.
4. Gate/replace the SquidDev publishing repository and update POM URLs/issues/license info to the fork; include `LICENSE` and `LICENSE.doubles` in jars.

**P1**
5. Fix checker output collision (`build.gradle.kts:65` use a per-checker directory), make `cleanInstrumentJava` explicit, and fix `build-tools/build.gradle.kts:25` `Main-Class` to `cc.tweaked.cobalt.build.MainKt` (or configure `application { mainClass = ... }`).
6. Add `gradle.properties` with configuration cache/parallel/build cache after verifying `./gradlew build --configuration-cache`; add `withJavadocJar()`, reproducible archive settings, artifact manifest metadata, and license inclusion.
7. Remove unused `kotlinx-coroutines-core` from build-tools `kotlin` bundle and unused `kotlin-platform` alias; consider dependency locking.
8. Reduce instrumentation log noise (INFO per generated class) and add a verification task asserting instrumented class count/major version.

---

## 3. Dependencies (current, concise)

**Published `cc.tweaked:cobalt:0.9.9` artifact:**

| Kind | Dependency | Notes |
|---|---|---|
| Runtime | **None** | Main source imports only JDK classes, own `org.squiddev.cobalt.*`/`cc.tweaked.cobalt.*`, and Checker Framework annotations. Verified upstream POM/module has no dependencies and jar has no third-party classes. The jar does contain `cc.tweaked.cobalt.internal.*` classes (not exported in `module-info`). |
| Compile-only | `org.checkerframework:checker-qual:4.1.0` | Annotation only; `requires static transitive` in `module-info.java`. Not needed at runtime on the classpath; modular consumers may need it on the module path. Not in POM. |
| JDK | Java 17 (class major 61) | Records/sealed classes/switch expressions and Java 9+ APIs are used. |

**Build tooling (not shipped):**

| Where | Dependencies |
|---|---|
| Build-tools (`:build-tools`) | Kotlin JVM plugin 2.3.21; `kotlin-stdlib:2.3.21`; `kotlinx-coroutines-core:1.10.2` (**declared but unused**); ASM 9.9 (`asm`, `asm-analysis`, `asm-commons`, `asm-tree`, `asm-util`); `slf4j-api:2.0.17` (implementation); `slf4j-simple:2.0.17` (runtimeOnly). |
| Checker/tooling | `org.checkerframework:checker:4.1.0` in custom `checkerFramework` configuration; `checker-qual:4.1.0`; Gradle 9.5.1 wrapper. |
| Tests | JUnit BOM 6.0.3 (`junit-jupiter-api`, `junit-jupiter-params`, `junit-jupiter-engine`, `junit-platform-launcher`), Hamcrest 2.2, JMH 1.37 (`jmh-core` + `jmh-generator-annprocess` annotation processor; transitive jopt-simple 5.0.4, commons-math3 3.6.1). No Mockito, JaCoCo, or AssertJ. |
| Test resources | ~18 MB: upstream Lua 5.1/5.3 scripts, spec suite, compare/golden outputs, bytecode `.lc` snapshots, double-conversion corpora. No external Lua interpreter is required to build or test. |
| License files | Main MIT (`LICENSE`); V8-derived doubles code BSD-3 (`LICENSE.doubles`). POM only mentions MIT and jars do not embed either license file. |

**Transitive/leak check:** test and build-tools dependencies do not leak into the published POM/module metadata; Gradle metadata exposes `org.gradle.jvm.version=17`.

---

## 4. Testing situation and improvements

### 4.1 What exists now

- **Code under test:** 102 main files (~22.7k lines); 46 test files (~9.8k lines), of which 25 contain tests; 21 are helpers/fakes/benchmarks/test-only `IoLib`/`OsLib`/`PackageLib`/`SystemLibraries` implementations.
- **Frameworks:** JUnit 6.0.3 (Jupiter API/params/engine + platform launcher), Hamcrest 2.2, JMH 1.37. No JUnit Vintage. No JaCoCo, Mockito, or property/fuzz library.
- **Mechanisms:**
  - `LuaSpecTest`: dynamic JUnit factory walking 14 `spec/*_spec.lua` files (~310 `it` cases), with Java `describe`/`it`/`pending`/`fail` shims. Tags `:!cobalt` are wrapped in a `PendingTest` that expects failure and aborts as skipped; version tags (`:lua>=5.4`) are not actually gated.
  - `AssertTests`: 35 invocations running 12 top-level Lua assert scripts, 2 table-hash scripts, 18 upstream Lua 5.1 tests (3 skipped by name), and 3 Lua 5.3 tests.
  - `CompareTest`: 26 golden-output comparisons (17 libs + 8 error-argument scripts) against committed `.out` files; `ScriptHelper` normalizes CRLF for `.out` text comparisons.
  - `CompilerUnitTests`: 36 golden bytecode tests (23 Lua 5.1 sources, 8 regressions, 5 human-readable listings) plus bytecode dump/reload round-trip. `cobalt.update=true` can silently rewrite snapshots; restrict this to a manual task.
  - `CoroutineTest` (9 scripts × normal/suspend = 18), `CoroutineLoopTest` (2), `ProtectionTest` (3, timed interrupts), `TableTest`/`TableArrayTest`/`TableHashTest` (32 total), `vm.*` tests (68 including Type 29, UnaryBinaryOperators 30), `internal/doubles` (36 tests plus V8 corpora), and benchmarks (`benchmark` task, `PerformanceBenchmark`, disabled `PerformanceTest`).
- **Coverage strengths:** Lua value/type/operator behavior, table array/hash mechanics, string library, parser/bytecode generation goldens, coroutine yield tests including `gsub`/pcall/xpcall/debug/load, doubles conversion. Very good foundation for a small runtime.
- **Reported run:** on this Windows checkout at `a8c0113`, **7 failures, 48 skipped** (47 LuaSpec pending tests + disabled `PerformanceTest`), ~586 passing.
  - `CompilerUnitTests.listings` ×5: committed `.lc` listing blobs are LF, but this working tree has CRLF (`git ls-files --eol` shows `i/lf w/crlf`) because there is no `.gitattributes` and `core.autocrlf=true`; `Files.readString` preserves CRLF while `Print` emits LF. On a clean Linux CI checkout these should pass.
  - `AssertTests` `files`: Windows `os.rename` fails with "file is being used by another process" at `files.lua:58` (LoL test leaves a file handle to be closed by GC/collectgarbage; Windows releases handles differently).
  - `CompareTest` `oslib`: Windows `os.rename`/`os.remove` semantics differ from the Linux-generated `.out` snapshot (the test IoLib/OsLib implementation and/or open temp files). These two are environment/test-harness issues, not evidence of a core Lua regression.

### 4.2 Gaps and risks

- **Untested or lightly tested directly:** `interrupt/InterruptHandler`, `unwind/*`, `internal/unwind/*`, `DebugHook`/`FunctionDebugHook`/`DebugState` hooks/upvalues, `BytecodeLoader`/`BytecodeFormat` error paths and malformed chunks, `NumberParser`/`CharProperties` direct behavior, `LegacyEnv`, `GlobalRegistry`, `ProtectedCall`, `Resumable`, `NonResumableException`, `ResourceLoader`, `SystemBaseLib`, table-size/stack/memory limits, thread safety / multiple independent `LuaState`s, and Lua 5.4/5.5 conformance edge cases.
- **Portability:** no `.gitattributes`; snapshot/golden strategy depends on checkout line endings; tests write into the working tree (`libs/P1` and root scratch files such as `abc.txt`, `seektest.txt`, `string`, `tmp1.out`, `tmp2.out` were created by this run and cleaned), `TimeZone.setDefault(UTC)` is process-global and not restored, `LuaSpecTest` shares one mutable `LuaState`/`env` across all dynamic tests, and `cobalt.update` can rewrite fixtures in place.
- **Dead/duplicate test code:** `PerformanceTest` is `@Disabled`; `PerformanceBenchmark` and `cc.tweaked.cobalt.benchmark.*` overlap; `TableTest` duplicates ~12 `TableArrayTest` method bodies; 9 `lua5.1` fixture files are byte-identical between `assert/lua5.1` and `bytecode-compiler/lua5.1`; unreferenced fixtures (`compare/tmp1.out`, `tmp2.out`, `compare/errors/args.*`, `perf/*.out`, `assert/table/table-hash-03.lua`, `bytecode-compiler/lua5.1/verybig.*`, `bytecode-compiler/regressions/controlchars.l`). The last one is a stray binary-like duplicate.
- **No fuzz/property tests:** malformed bytecode, random Lua programs, numeric boundaries, and pattern matching are natural fuzz targets.

### 4.3 Recommendations

**P0 — reliability and visibility**
1. **Add JaCoCo** measuring the **instrumented** main classes (`build/classes/java/main`, not `uninstrumentedJava/main`). Generate HTML+XML, upload the report in CI, and add a coverage verification floor after measuring the real baseline. Also verify the report is non-empty (a mismatched class-id tree can look "green" with zero coverage):

```kotlin
plugins {
    java
    jacoco
    `maven-publish`
}

jacoco { toolVersion = "0.8.16" } // check latest compatible with Java 17

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "1g"
    timeout.set(java.time.Duration.ofMinutes(15))
    maxParallelForks = 1
    testLogging {
        events("skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = true
        showCauses = true
    }
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    violationRules {
        rule {
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = java.math.BigDecimal("0.00") // replace with measured baseline minus margin
            }
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = java.math.BigDecimal("0.00")
            }
        }
    }
}

tasks.check { dependsOn(tasks.jacocoTestCoverageVerification) }
```

2. **Nail down test portability:** add `.gitattributes` (`*.lua`, `*.out`, `*.lc` as `text eol=lf`); normalize newlines in `CompilerUnitTests.listings` (or compare with `Files.readString(...).replace("\r\n", "\n")`); use `@TempDir` instead of `new File("libs")`/cwd files in `AssertTests` and `ScriptHelper`; restore `TimeZone`/`Locale` after each test; isolate or reset state in `LuaSpecTest`; add a Windows CI matrix entry. Fix or mark the two file-semantics tests explicitly for Windows.
3. **CI artifacts + reports:** upload `build/libs/*.jar`, `build/reports/tests/test`, `build/test-results/test`, and JaCoCo reports; keep `./gradlew build` as the gate.

**P1 — close behavior gaps**
4. Add focused tests for the bugs in section 5: malformed/truncated/huge bytecode, `table.create`/`unpack` boundaries, `gsub` yielding replacement (including nil/false and empty matches), `math.random` wide ranges, `LuaThread` error cleanup, `DebugState.shrinkStackIfError`, `string.format` NaN/Inf with `%x/%o/%u`, `-0.0`, `bit32.arshift`, `string.pack` exact 2^(8n) boundary and unterminated `z`, hex exponent overflow, `debug.setmetatable` return value, and resume paths after yielding comparisons/concats.
5. Add direct tests for interrupt actions (continue/suspend, interrupt during unwind/hook), unwind shapes, `DebugHook` call/line/count/return hooks, `ResourceLoader`/`SystemBaseLib` loaders with in-memory streams, nested `ProtectedCall`, and independent `LuaState` isolation.
6. Replace hand-maintained `@ValueSource` lists in `AssertTests`/`CompareTest`/`CompilerUnitTests` with `@MethodSource` resource discovery so new fixtures are automatically exercised; add parameterized numeric/string edge matrices.

**P2 — conformance, fuzz, benchmarks**
7. Port selected `origin/feature/lua-tests` (Lua 5.3 suite) and run a non-blocking differential conformance job against system `lua5.2/5.3/5.4` for `spec/_run.lua`/compare fixtures. Document fixture provenance.
8. Add deterministic seeded fuzz/property tests (Java JUnit test generating small Lua programs/expressions; round-trip `tonumber(tostring(x))`; malformed bytecode mutation). No need for jqwik unless it proves JUnit 6 compatible.
9. Keep benchmarks out of `check`; move to a manual `workflow_dispatch` job uploading JMH JSON; remove/retire disabled `PerformanceTest` and consolidate benchmark suites.
10. Optional consumer integration job: publish a local Cobalt snapshot and build `Computercraft-Legacy` against it to catch binary/API breaks.

**Framework relevance for Cobalt:**
- **JUnit:** already used and still the right choice; keep JUnit 6/Jupiter, use `@TempDir`, `@Timeout`, parameterized tests. No need to downgrade to CC-Legacy's JUnit 5.8.
- **JaCoCo:** directly applicable and valuable; measure instrumented classes and enforce a measured floor. CC-Legacy's floor (32% line / 27% branch) is game-coupled and not a target for Cobalt; set Cobalt's own baseline.
- **Mockito:** low value here. Cobalt is mostly pure, state construction is cheap, and real Lua states + fake lambdas/streams give higher fidelity than mocks. Hand-written fakes are enough for `InterruptHandler`/`ResourceLoader`; mocking `LuaValue`/`LuaState`/`LuaThread` would be counterproductive. Not needed for a first pass.
- **gameTestMod:** not applicable to a non-Minecraft library; its checks target Forge registries/peripherals/a live server. The analogous idea is the optional headless consumer integration test against CC-Legacy, or a "smoke" Lua program corpus, not a game test.

---

## 5. Code audit: bugs and correctness

Findings below are grouped by severity; all top items were checked against the cited code, and the fix direction is included. Some are latent/host-dependent; confidence notes are explicit.

### Higher severity / high impact

| # | Severity | Location | Issue and fix |
|---|---|---|---|
| 1 | **High** | `compiler/BytecodeLoader.java:126-138,166-178,200-208,236-243,262-288,289-292` | **Malformed bytecode crashes instead of returning a Lua `CompileException`.** Unchecked lengths in `loadIntArray` (`n << 2`, `new int[n]`), `loadString` (`new byte[size]`, size cast from 64-bit), `loadConstants`/`loadChildren`; unchecked upvalue-name count indexing `upvalues[i]`; `checkSignature` throws `IllegalArgumentException`; `maxStackSize > LuaC.MAXSTACK (250)` overruns `NILS` in `LuaInterpreter.createStack`; `numParams > maxStackSize` is accepted. Untrusted `load()` of binary chunks can throw Java exceptions/OOM. Default `LuaState` has `bytecodeFormat == null` and CC-Legacy does not enable it, so this is gated on hosts that opt into `LuaBytecodeFormat`/a custom format (tests do); still validate every count against remaining input and max limits, require NUL-terminated strings, reject `maxStackSize > 250`/`parameters > maxStackSize`, wrap failures in `CompileException`, and add fuzz tests. |
| 2 | **High** | `lib/TableLib.java:118-124`, `LuaTable.java:105-110,385-387,452-460,475-512` | **`table.create(seq, rest)` allows absurd allocations and overflows `setNodeVector`.** The new guard only rejects `>= Integer.MAX_VALUE - 1`; `table.create(0, 1073741825)` reaches `log2(...)=31`, `1 << 31` becomes negative and throws `NegativeArraySizeException`; `table.create(2000000000)` attempts multi-GB allocation/OOM. `setNodeVector` should reject sizes where `1 << log2(size)` overflows; cap preallocation to a sane/configurable maximum (e.g. `1 << 24`) and report argument 2 for the `rest` error. Also validate in `presize`/resize rather than assuming safe input. |
| 3 | **High** | `lib/StringMatch.java:153-199,285-317,355-360` | **`gsub` loses its offset across yields.** `GSubState` stores `count`/`n` but not `soffset`; resume restarts `soffset = 0`. A yielding replacement that returns `nil`/`false` calls `finishAddValue(lbuf, 0, res, ...)`, duplicating the prefix; empty matches after resume also repeat/advance incorrectly. Add `int offset` to `GSubState`, save it before invoking replacement, restore it on resume, and add coroutine `gsub` tests with nil/false and empty-match patterns. |
| 4 | **High/Medium** | `LuaThread.java:363-374`, `debug/DebugState.java:190-208` | **Error cleanup leaks/retains debug frames, and stack shrink can truncate active frames.** On uncaught error, `LuaThread` calls `cleanup()` on each frame only, never `popInfo()`/`clear()`/`top` reset, so a thread after an unhandled error (including the main thread if a caller retries on the same state) retains stack/closure/value references; reusing/reporting tracebacks can expose stale frames. Separately, `shrinkStackIfError` copies to `Math.min(top * 2, MAX_SIZE)`; if the error-handler frame is at index 0 (`top == 0`), this copies to length 0 while frame 0 is active, causing `ArrayIndexOutOfBoundsException`. Reset the stack to `top == -1` (popping/clearing frames, updating `javaCount`) on death, and shrink to at least `top + 1` (e.g. `Math.min(Math.max(top + 1, top * 2), MAX_SIZE)`). |
| 5 | **Medium-High** | `lib/StringMatch.java:334-353,511-565,621-651` | **Pattern matching has unbounded backtracking/recursion and invalid replacement handling.** The "DDoS fix" only added interrupt checks in `singlematch`/`match`; no `matchdepth`/step limit means pathological patterns can spin until an external interrupt fires or overflow the Java stack (`StackOverflowError`). `add_s` treats a non-digit after `%` as a literal (including trailing `%` as NUL) instead of raising `"invalid use of '%' in replacement string"`. Add a depth/step counter with a Lua error (`"pattern too complex"`), validate replacement escapes, and poll interrupts in `matchbalance`/`max_expand`/`min_expand` and UTF-8/string length loops (`StringMatch.java:566-581`, `StringLib.java:262-295`, `Utf8Lib.java:109-145,229-255`). |
| 6 | **Medium-High** | `lib/StringFormat.java:141-156` | **`string.format("%x"/"%o"/"%u", NaN/Inf)` leaks a Java `NumberFormatException`.** `toUnsignedLong` falls through `asDouble < Long.MAX_VALUE` for NaN/±Inf and calls `new BigDecimal(asDouble)`, which rejects non-finite values. Also `U64_MAX` comparison uses `<= 0`, accepting `2^64` and wrapping to 0; valid range is `0..2^64-1`. Reject non-finite values with `ErrorFactory.argError`, cap at `2^64 - 1`, and add tests. |
| 7 | **Medium** | `lib/StringPacker.java:268-274,355-401` | **`string.pack`/`unpack` boundary and malformed-data bugs.** `pack` rejects only `string.length() > (1 << (8*n))`; length exactly `2^(8n)` passes and wraps (should be `>=`). `unpack` variable-length string converts `long len` to `int` without checking negative/overflow (`info.size + len + pos` can pass with negative `len`), and `z` without a NUL does not error (`"unfinished string for format 'z'"`) and advances past the end. Validate ranges in `long`, check `len >= 0`/`<= Integer.MAX_VALUE`, and require NUL for `z`. |
| 8 | **Medium** | `lib/Bit32Lib.java:120-124` (also `103-106,114-117`) | **`bit32.arshift` is wrong for `|disp| >= 32`.** Java masks int shift distances, so `arshift(1, 32)` returns 1 instead of 0 and `arshift(1, -32)` likewise. Add explicit `disp >= 32 -> 0`/`disp <= -32 -> 0` handling (or compute modulo 32 per Lua spec — verify PUC Lua's exact rule for 5.2) and test positive and negative displacement boundaries. `extract`/`replace` `field + width` int overflow can also bypass `> 32`. |
| 9 | **Medium** | `lib/MathLib.java:187-199,225-243` | **`math.random(low, high)` overflows for wide ranges.** `high - low` can overflow negative (e.g. `math.random(-2^62, 2^62)`); `nextLong(negative)` then returns 0 (biased / not the requested distribution) rather than rejecting the range. Fix the interval check using overflow-safe/unsigned arithmetic and make `nextLong` reject negative `n`; add extreme-range tests. |
| 10 | **Medium** | `lib/TableLib.java:387-415` | **`table.unpack` slow path lacks result-count validation.** The fast path checks `long size` and throws `"too many results to unpack"`, but the metamethod/userdata slow path does `new LuaValue[end - start + 1]` with int arithmetic. Explicit huge `start`/`stop` or a proxy `__len` can overflow/allocate massively. Share the long-based bounds check before allocating. |
| 11 | **Medium** | `cc/tweaked/cobalt/internal/string/NumberParser.java:102-172` | **Hex-float exponent overflows `int`, and >30 significant hex digits are rejected.** `givenExponent * 10 + digit` and `exponent += givenExponent` wrap (e.g. `tonumber("0x1p4294967296")` can return 1 instead of `math.huge`); `scanHexDouble` returns NaN for valid long hex mantissas >30 digits. Accumulate/saturate the exponent in `long` and handle excess digits by adjusting the exponent rather than rejecting. |
| 12 | **Medium** | `LuaDouble.java:90-93` | **Negative zero is destroyed at construction.** `int id = (int) d; return d == id ? LuaInteger.valueOf(id) : new LuaDouble(d);` turns `-0.0` into integer 0, breaking `tostring(-0.0)`, `1 / -0.0`, sign-sensitive formatting (`%a`/`%q`). Check the sign bit (`Double.doubleToRawLongBits`) before the integer fast path; update the tests currently marked `:!cobalt`. |
| 13 | **Medium** | `function/LuaInterpreter.java:675-744`, normal path `305-329,570-589` | **Coroutine resume paths diverge from normal execution.** On resuming a yielded comparison, the code adds `GETARG_sBx` and increments `di.pc` directly instead of calling `doJump`, skipping `frame.closeUpvalues(a - 1)` for branches that close captured locals. On resuming `OP_CONCAT`, it sets `di.top = top` (pre-concat top minus 1) whereas normal execution sets `di.top = b`; later multret instructions can see stale slots. Route resumed jumps/concat finalization through the same helpers as the normal path and add yield-inside-comparison/concat tests. |
| 14 | **Medium** | `Buffer.java:168-171` | **`Buffer.append(LuaString, int, int)` reserves the wrong capacity.** It calls `ensure(length)` instead of `ensure(srcLength)`, so appending to a short buffer with a longer slice can write past the backing array (`ArrayIndexOutOfBoundsException`). Latent in current callers, but public API. Fix to `ensure(srcLength)` and test appending slices to empty/short buffers. |
| 15 | **Medium** | `LuaString.java:79-159,356-358` | **String cache concurrency and two utility bugs.** `LuaString.Cache.instance` is a single mutable static `recentShortStrings` array shared across all `LuaState`s with unsynchronized get/put; concurrent states on different threads can race on cache state and `contents` publication (`contents` is non-final and mutated during rope flattening). Make the cache `ThreadLocal`/synchronized and ensure safe publication/immutability. Also `substring(int beginIndex)` returns `valueOf(..., length - 1)` instead of `length - beginIndex` (wrong result and out-of-range reads for `beginIndex > 0`; currently unused internally) — fix or remove; `valueOf(byte[],off,len)` misses interning for 16..31-byte slices taken from arrays >=32 bytes because it checks source array length (`bytes.length < RECENT_STRINGS_MAX_LENGTH`) rather than `len`. |

### Other semantic/API edge cases

| # | Severity | Location | Issue and fix |
|---|---|---|---|
| 16 | Medium | `lib/TableLib.java:130-138,186-229`; `src/test/resources/spec/table_spec.lua:478-486,544-545` | **`table.insert`/`table.remove` accept invalid positions and can corrupt/misbehave.** Fast paths only reject some out-of-range positions; `insert(t, 0, x)` shifts `t[0]` into `t[1]`. PUC Lua 5.2 bounds checks are commented out in tests. Add `1 <= pos <= #t+1` (insert) / `1 <= pos <= #t+1` (remove semantics per Lua version) checks and enable tests. |
| 17 | Medium | `LuaState.java:194-207` | **`handleInterrupt` can crash on an empty debug stack.** For `InterruptAction.SUSPEND`, `currentThread.getDebugState().getStackUnsafe()` uses `stack[top]`; if an interrupt is raised during host compilation before any frame is pushed (`top == -1`, and `LuaC`/input readers poll interrupts), this throws `ArrayIndexOutOfBoundsException`. Guard empty stack/host boundary and use atomic clear (`getAndSet(false)`) so an interrupt arriving during the handler is not lost. |
| 18 | Low-Medium | `lib/DebugLib.java:293-308`; `src/test/resources/compare/debuglib.out` | **`debug.setmetatable` returns `true` instead of the object.** Lua 5.2/5.3 return the object `a` (and `pcall(debug.setmetatable, 1, {})` returns `true, 1`); the golden snapshot currently encodes `set=true,false` and `true,true`. Fix the return value and update the snapshot after verifying against PUC Lua. |
| 19 | Low-Medium | `cc/tweaked/cobalt/internal/string/CharProperties.java:25-27`, `compiler/Lex.java:573-575` | **Lexer treats NUL and arbitrary control bytes as whitespace.** `isSpace` is `c <= ' '`, so raw control bytes outside strings are skipped instead of producing an error; PUC Lua whitespace is only space, `\t`, `\n`, `\v`, `\f`, `\r`. Tighten the predicate and add lexer tests. Note `isSpace` is also used by `\z` handling (`Lex.java:455`), so verify both call sites. |
| 20 | Low-Medium | `lib/TableLib.java`/`Utf8Lib.java:126` etc. | **Unbounded result arrays from user-controlled ranges.** `utf8.codepoint(s, 1, -1)` allocates `new LuaNumber[j-i+1]` based on string length; `string.byte`/similar batch helpers also need stack/result limits. Enforce a configurable stack/result cap consistently with `table.unpack`. |
| 21 | Low | `compiler/FuncState.java:795-816` | **Stale divide-by-zero guard in constant folding.** After `OperationHelper.div` stopped special-casing zero, `constFolding` still rejects `v2 == 0` for `OP_DIV`/`OP_MOD`, so `1/0` is not folded (runtime still correct). Either remove the guard or document why infinities/NaN are intentionally skipped. |
| 22 | Low/design | `LuaUserdata.java:61-64`; `OperationHelper.java:277-283` | **Userdata equality uses raw Java object equality** (`Object.equals`), so distinct wrappers around equal Java objects compare equal without invoking `__eq`. May be intentional for CC wrappers; document it or move policy into the embedding layer. |

### Additional verification notes

- `OperationHelper` arithmetic/unary error helpers (`:176-218`, `:366-390`) decode the current instruction to name the bad operand; they bound-check `pc <= code.length` (should be `<`) and assume the opcode is an arithmetic/unary instruction. Make the decoder defensive and centralize the duplicated logic (see refactors).
- `StringMatch.match` and `singlematch` poll interrupts per character (volatile read per char) but `matchbalance`/repetition loops do not; the interrupt design is sound for CC's timeout handler but a standalone library has no default limit.
- `LuaThread.loop` catches `Exception | VirtualMachineError` and wraps it in `LuaError`; catching `OutOfMemoryError`/`StackOverflowError` is intentional for recovery in some cases but can mask JVM failure and lets Lua `pcall` continue after severe conditions. Consider narrowing or documenting.
- `Origin/feature/persistence` and `origin/feature/memory-accounting-benchmark` exist on remote branches; they are not merged and are discussed in section 8.

---

## 6. Performance optimization opportunities

1. **Per-call stack allocation (`LuaInterpreter.java:44-46,402-403`):** every Lua-to-Lua call allocates `new LuaValue[maxStackSize]` and fills it from `NILS`. Pool/reuse frame stacks (DebugFrame is already pooled) with cleanup-to-NIL on pop; likely the largest GC reduction for call-heavy scripts.
2. **`OP_FORLOOP` boxing (`LuaInterpreter.java:484-492`):** each numeric loop iteration boxes `valueOf(idx)` outside the small integer cache and calls `checkDouble()` three times. Keep primitive loop state or add a specialized integer loop path, and widen the small-integer cache.
3. **Arithmetic round-trips (`OperationHelper.java:47-105`):** `add`/`sub`/`div`/`mod`/`pow` convert integers to `double` and back through `LuaDouble.valueOf`, allocating boxed values; only `mul` has an integer fast path. Add integer fast paths with overflow handling and avoid double conversion for same-type operands.
4. **Double-to-string hot path (`LuaDouble.java:125-159`):** `toLuaStringAuto` allocates a `Buffer`, creates a `LuaString`, converts to a Java `String`, parses it with `Double.valueOf` to test round-trip, and may format a second time at precision 17 — the source's own `FIXME`. Add shortest-round-trip generation or compare directly on the converter's buffer; avoid `String` round-trips. This affects `tostring`, concat, formatting, and error messages.
5. **Metatable cache invalidation (`LuaTable.java:632-635`):** `setNodeValue` sets `metatableFlags = 0` on every write, so any field update invalidates all cached `__index`/`__newindex`/`__len`/`__eq` entries. Invalidate only the affected cached metamethod key or use per-key versions.
6. **Table lookup/allocation (`LuaTable.java:795-864,462-467,517,334-336`):** `trySet`/`rawsetImpl` call `getNode` and then `rawset`/`newKey` can look up again; fuse lookup with insertion. `setNodeVector` allocates/fills three arrays per resize and `rehash` allocates `new int[32]`; reuse scratch arrays or use null-sentinel nodes where safe. `hashmod` uses integer modulo per lookup; benchmark mask/multiply alternatives.
7. **Per-instruction overhead (`LuaInterpreter.java:175-178`, `DebugState.java:329-334`):** every bytecode instruction does a volatile `state.isInterrupted()` read and a virtual `ds.onInstruction` even with no hooks/interrupt handler. Hoist the common no-hook/no-interrupt fast path into locals and refresh when hooks change; keep polling guarantees at call/back-edge/explicit points.
8. **Pattern matching hot path (`StringMatch.java:511-530,621-651`):** per-character volatile interrupt checks are expensive for long matches; check interrupts per N steps and add a depth/step limit, which also fixes the exponential/stack-overflow risk.
9. **String interning/ropes (`LuaString.java:93-113,242-308`):** move the recent-string cache to a `ThreadLocal` (also fixes concurrency) and avoid flattening both operands in `compareTo`; extend rope/fast paths where possible. Keep rope behavior (it is real: `contents` is `byte[]` or `LuaString[]`).
10. **Table utilities (`LuaTable.java:182-187` TODO; `TableLib.java:318-351`):** use `System.arraycopy`/overlap handling in `table.move` for plain tables, and add a fast path for `table.sort` on plain tables with no comparator/metatable (falling back to the yielding path when metamethods are present).
11. **Number formatting scratch (`DoubleToStringConverter.java:399-465,516-530`, `BigNumDtoa.java:106-115`):** per-call `DecimalRepBuf`/`Bignum`/`FormatOptions` allocations; reuse per-thread scratch buffers and avoid `new FormatOptions` per conversion in `FormatDesc`.
12. **Lexer/parser allocations (`Lex.java:95-105,185-217,438-464`):** each chunk creates a `HashMap<ByteBuffer, LuaString>` and allocates `ByteBuffer.wrap` per identifier lookup; use a byte-slice interner/reusable table and geometric token-buffer growth.

---

## 7. Dead code, cleanup, and refactors

### 7.1 Dead or likely-dead code

| Item | Confidence | Notes |
|---|---|---|
| `Parser.LUA_COMPAT_VARARG` (`compiler/Parser.java:47`) | High | Unused private constant; Lua 5.1 vararg compatibility is gone. |
| `DebugHook.TAILRETURN` (`debug/DebugHook.java:42`) | High | Unused constant; no `tail return` hook outside LuaJ legacy. |
| `BytecodeLoader.NUMBER_FORMAT_*` (`compiler/BytecodeLoader.java:44,49,54`) and shadowed field `luacNumberFormat` (`:59`, local at `:314`) | High | Constants are unused internally; field is never assigned/read (only local shadows it). Constants are public in an exported package, so deletion is a low-risk API break; consider deprecating instead. |
| `Doubles.asNormalizedDiyFp(long)` (`cc/tweaked/cobalt/internal/doubles/Doubles.java:56-60`) | High | `@Deprecated` method that unconditionally throws; no callers. Delete. |
| Unused import `SignednessGlb` (`cc/tweaked/cobalt/internal/doubles/DecimalRepBuf.java:36`) | High | Remove. |
| `LuaState.reportInternalError(Throwable)` (`LuaState.java:229-232`) | High | Deprecated, no callers; `Supplier` overload is used. Public exported API; remove/deprecate with intent. |
| `ValueFactory.varargsOf(LuaValue)` (`ValueFactory.java:164-167`) | High | Deprecated, no internal/test callers; signature API break if removed. |
| Stale `@Deprecated` on `LuaValue.first()` (`LuaValue.java:701-704`) | High | Method is actively used (`Dispatch`, interpreter, etc.); remove the annotation or migrate callers to `arg(1)`. |
| `LuaTable.rawsetImpl` public (`LuaTable.java:872`) / `rawset` parameter `valueOf` (`:845`) | High | `rawsetImpl` is an implementation detail leaking as public API; rename parameter that shadows `ValueFactory.valueOf`. |
| `FormatDesc.ofUnsafe` (`lib/FormatDesc.java:134`) | High | Only used by test `src/test/java/.../lib/system/OsLib.java:261-263`; move the test helper or make the API intentional. |
| `LuaString.substring(int)` (`LuaString.java:356-358`) | High | Broken and unused internally; fix or delete (see section 5). |
| `Pause`, `UnwindState` (`internal/unwind/*`) | **Not dead** | `@Deprecated` in source but referenced by generated bytecode and build-tools (`CoroutineInstrumentation.kt:67-69`, `MethodRewriter.kt:60,95,...`). Do not delete; remove misleading `@Deprecated` or document as an instrumentation contract. |
| `CharProperties.isSpace` | **Not dead** | Used by `Lex` (`:455,573`). The issue is its overly broad range, not deadness. |
| `isReserved` / `Parse` helpers | Live | `Lex.isReserved` is called by `Parser:490`; don't remove. |

### 7.2 Test fixtures, artifacts, and working tree

- **Test-created scratch files:** tests create `abc.txt`, `seektest.txt`, `string`, `tmp1.out`, `tmp2.out` in the repo root and `libs/P1` in cwd during a run; they were created during this analysis and cleaned up here. Move test I/O to `@TempDir` and add `string`/`seektest`-style names to ignore or fix the tests that write them.
- **Unreferenced fixtures:** `src/test/resources/compare/tmp1.out`, `compare/tmp2.out`, `compare/errors/args.{lua,out}`, `perf/*.out` (5), `assert/table/table-hash-03.lua`, `bytecode-compiler/lua5.1/verybig.{lua,lc}`, `bytecode-compiler/regressions/controlchars.l`. Verify no directory-glob discovery catches them (only `LuaSpecTest` walks `spec/`).
- **Duplicates:** 9 Lua 5.1 fixtures are byte-identical between `assert/lua5.1` and `bytecode-compiler/lua5.1`; `TableTest` duplicates ~12 `TableArrayTest` methods; `PerformanceTest`/`PerformanceBenchmark` vs `cc.tweaked.cobalt.benchmark.*` overlap. Deduplicate via shared resources or test-time copy; retire dead performance code.
- **Staged harness files:** `.pi/agents/Explore.md`, `Plan.md`, `general-purpose.md` are staged in the index (`git diff --cached`); unstage unless deliberately committing agent configs.
- **Ignored/build files:** `build/`, `build-tools/build/`, `libs/`, `.gradle/` are correctly ignored; no tracked IDE/log files. `build-tools` jar manifest bug and unused debug utilities (`InMemoryClassEmitter` in `ClassEmitter.kt:20`, `Block.dump`/GraphViz helpers, `Extensions.kt:17-20`) should be cleaned or gated behind a debug flag.
- **Unused build deps:** `kotlinx-coroutines-core` and `kotlin-platform` alias (see section 3).

### 7.3 Duplication and refactors

1. **Break the `internal.string` ↔ `lib` cycle:** `NumberParser` imports `StringLib.isWhitespace` for trimming while `StringLib`/`StringMatch` depend on `internal.string`/`internal/doubles`. Move the whitespace predicate into `CharProperties`/`NumberParser` and decide one definition (lexer whitespace and Lua pattern whitespace intentionally differ in *what* counts; keep explicit helpers rather than a cycle). `NumberParser.scanDouble` also builds `char[]`/`String` and calls `Double.parseDouble`; a direct byte parser could reduce allocations and improve error semantics.
2. **Deduplicate bytecode error decoding:** `OperationHelper.createArithmeticError` (`:171-200`) and `createUnaryOpError` (`:364-394`) repeat the current-instruction register lookup nearly line-for-line. Extract a shared operand-finding helper; add bounds checks (`pc < code.length`, not `<=`).
3. **Consolidate number/varargs factories:** many files mix `ValueFactory.valueOf` with direct `LuaInteger.valueOf`/`LuaDouble.valueOf`; `Varargs`/`ValueFactory` repeat depth/flattening logic. Pick one canonical factory path, document integer narrowing/negative-zero/NaN behavior, and add focused tests.
4. **Encapsulate mutable API:** `LuaState` exposes public mutable metatable fields (`:45-70`), `DebugFrame` exposes public mutable `func`/`closure`/`stack`/`pc`/`flags`/`state`, `Prototype` exposes raw arrays, and `LuaUserdata.metatable` is public. Add setters/accessors while preserving test/CC usage; `DebugLib` currently writes the fields directly.
5. **Split large monoliths carefully:** `LuaTable` (955 lines) mixes storage/hash, weak references, metatable cache; `Parser` (1459) and `FuncState` (956) are C-transliteration monoliths; `LuaString` mixes ropes, interning, byte operations, and number conversion; `LuaValue` contains `Varargs` implementation classes. Reasonable incremental extractions: `LuaTable.WeakReferences`, a `Rope` helper, moving `ValueFactory`/`Varargs` internals, and unifying instruction metadata (`Lua.java` opmodes vs `LuaC.java` SETARG helpers). Avoid changing public records/sealed hierarchies or emitted bytecode assumptions without rerunning instrumentation and coroutine tests.
6. **`LuaInterpreter` resume duplication:** `execute` (`:157-584`) and `resume` (`:675-744`) duplicate opcode post-processing and have already diverged (see bug #13). Extract shared jump/close-upvalue, concat, and call-result helpers.
7. **Build-tools brittleness:** `Names.kt:9-51` and `DefinitionData.kt:57-87` hardcode class/method descriptors; `MethodRewriter` fails with `UnsupportedConstruct` when signatures drift. Document the contract and add a build-time self-check test; fix typos `refernece` (`:456`) and `clase` (`:563`).

### 7.4 Documentation, spelling, and packaging

- Stale LuaJ-era Javadocs: `LuaValue.java:51-84` (`LuaValue.valueOf`, `globals.get(...).call`, `JsePlatform`), `LuaTable.java:55-83,264-268` (`isnil()`, `arg1()`), `Varargs.java:31-73`, `LibFunction.java:68-91` (`org.luaj.vm2.LuaValue`, `OneArgFunction`, `x.checkdouble()`), `LuaInterpretedFunction.java:54-84` (`LuaC.INSTANCE`, `LuaJC`), `LoadState.java:46-56` (nonexistent `JsePlatform.standardGlobals()`; misstates compiler default), `LuaState.java:261` (builder says default compiler is `LuaC`, actual default is `LoadState::interpretedFunction`), `LuaDouble.java:38-44` links private `JSTR_*` constants. Fix broken Javadoc before adding `withJavadocJar()`.
- Typos/American English: `LuaState.java:50` "threstate"; `ValueFactory.java:150` "metatble"; `LuaInteger.java:64` "eithe"; `LegacyEnv.java:52` and `ErrorFactory.java:52` "behaviour"; `TableLib.java:132,192,208` and `OperationHelper.java:403,450` "Optimised"; `TableOperations.java:114` "behaviour"; `YieldPoint.kt:118` "optimisations". Repo standard is American English.
- README: the "Efficient concatenation of strings using ropes" claim is accurate (`LuaString.contents` stores `LuaString[]`). However "Using: Don't" is outdated for a fork that integrates this into CC-Legacy; add a fork section with Java 17 requirement, Gradle coordinates/JitPack usage, build/test commands, and the fact that output is Java 17 bytecode. Also note `gradlew`/POM license URL uses `master` while default branch may be `main`.
- Many newer files lack a license header (e.g. `internal/LegacyEnv.java`, `internal/string/*`, `compiler/Lex.java`, `compiler/BytecodeFormat.java`, several `lib/*`, `build-tools/**/*.kt`); inconsistent with MIT headers elsewhere. Add headers and include `LICENSE`/`LICENSE.doubles` in jars/POM.
- No package-info for most exported packages (only `function/package-info.java`); add brief package docs since the module exports 8 packages.

---

## 8. Feature ideas

| Idea | Value / notes |
|---|---|
| **Sandbox/resource limits (highest fit)** | Validate bytecode headers/counts; cap `table.create`/`table.unpack`/`utf8.codepoint`/`string.rep`/format widths; add match depth/step limits; expose optional per-state instruction/memory budgets. CC executes player Lua, so allocation bombs and malformed `load()` input are directly relevant. |
| **Memory accounting** | `origin/feature/memory-accounting-benchmark` (`836c86b`, `dfbe962`, ...) adds `cc.tweaked.cobalt.memory.*`/`MarkedLuaValue`/`DepthVarargs`/benchmark. The implementation is naive (identity/visited sets, depth cutoffs, ignores static string cache/weak refs/concurrency). Use it as a starting point for an opt-in measurement API, then a conservative per-computer limit. |
| **Persistence** | `origin/feature/persistence` (`f9ad51a`, `63a8ff3`) adds `org.squiddev.cobalt.persist` (`ValueWriter`/`ValueReader`, `Serializer`, formats for tables/closures/prototypes/upvalues/stacks/threads) with persistence tests/resources. It is a 2020 branch against old APIs (`DebugHandler`, old `ProtectedCall`, no `Resumable`/`BytecodeFormat`), so port selectively; avoid deserialization DoS with limits and serialize `Resumable`/`DebugFrame` state carefully. Directly useful for saving CC computer state. |
| **Lua 5.3/5.4/5.5 conformance** | Port the Lua 5.3 test suite from `origin/feature/lua-tests` (~15k lines) with unsupported areas tagged, not expected all-green. Fix current gaps: `coroutine.close`; `warn` (5.4); richer `collectgarbage` options (`stop`, `restart`, `isrunning`, `setpause`, `setstepmul`, generational/incremental); `utf8` lax mode; `debug.setmetatable` return; `-0.0`; `table.create`/`unpack` validation; `string.pack` exactness. |
| **Source maps / diagnostics** | `Prototype.columnInfo` is populated (`FuncState.java:69,330-335`, `Prototype.columnAt`) and exposed via `debug.getinfo` when `currentcolumn > 0`, but `BytecodeDumper`/`BytecodeLoader` discard it (`BytecodeDumper.java:130-143`, `BytecodeLoader.java:284-285`). Extend the bytecode format with versioning to preserve columns, and add token start/end positions for syntax errors (useful for CC editor diagnostics). |
| **Java 8 secondary artifact** | `origin/java-6` contains a `CompatibilityChecker.kt` + `downgrade/Downgrade.kt` build-tools experiment that removes `module-info` and downgrades bytecode. Prefer a JvmDowngrader-produced secondary jar if direct Java 8 consumption is needed; keep the Java 17 jar primary. |
| **Fuzzing/differential testing** | Random Lua program/expression generator under instruction/time limits; malformed-bytecode corpus; differential output vs PUC Lua 5.2/5.3; test `table.insert/remove` bounds and pattern depth. |
| **API/embedding ergonomics** | Document instrumentation contract for `Pause`/`UnwindState`; make public mutability explicit; add iterator fast paths for `pairs`/`table.foreach` to avoid per-entry `PairVarargs`/`LuaInteger` allocations; provide reusable per-state conversion buffers. |

**Remote branches not merged:** `origin/feature/persistence` (old, potentially useful), `origin/feature/memory-accounting-benchmark` (naive but useful basis), `origin/feature/lua-tests` (Lua 5.3 tests), `origin/java-6` (downgrade/compatibility tooling), `origin/feature/lib-lambda` (old lambda-refactor experiment), `origin/truffle` (no unique content/ancestor).

---

## 9. Suggested sequence

1. **Immediately:** add `.gitattributes`; make CI upload jars/reports and add tag release; add `jitpack.yml`/tag/version derivation; fix Windows tests; add JaCoCo and a measured baseline floor; clean root scratch/staged `.pi` files.
2. **Safety/correctness sprint:** fix `BytecodeLoader` validation, `table.create`/`table.unpack`/`utf8.codepoint` limits, `gsub` yield state, `LuaThread` error cleanup, `DebugState.shrinkStackIfError`, `string.format` non-finite handling, negative zero, `bit32.arshift`, `string.pack`, hex exponent overflow, and resumed comparison/concat paths; add regression tests for each.
3. **Build hygiene (completed in section 12):** fix checker output directory, explicit instrumentation cleanup, build-tools `Main-Class`/unused deps, javadoc jar/reproducible archives/POM metadata, gradle.properties config cache.
4. **Testing and refactor pass (completed in section 14):** cover interrupt/unwind/debug/compiler-error/resource-limit paths; parameterize fixture discovery; split duplicate test resources; extract `OperationHelper` error helper and `LuaInterpreter` resume helpers; fix stale Javadocs/spelling.
5. **Later:** performance work (completed in section 15: stack pooling, FORLOOP/arithmetic fast paths, formatting/table/string/pattern/lexer work, plus a repo-local JMH harness); testing and documentation P2 polish (completed in section 16); persistence/memory-accounting/5.3-test branches, sandbox budgets, source maps, optional Java 8 secondary artifact, consumer integration test against `Computercraft-Legacy`.

---

## 10. Implementation notes: runtime hardening batch

**Branch:** `fix/runtime-hardening` (cut from `main` after PR #1). Scope was items 1–15 from section 5; no feature work was added.

### Verification corrections to the initial analysis

- **Item 4 (LuaThread error cleanup):** The `DebugState.shrinkStackIfError` truncation bug was confirmed and fixed. The proposed clearing of all debug frames on error was **not** applied: `assert/lua5.1/db.lua` intentionally checks `debug.traceback(co)` on a dead coroutine after an error, which requires the suspended stack frames to remain available for debugging. `LuaThread` still closes upvalues on error death.
- **Item 5 (StringMatch replacement escapes):** The `add_s` "invalid use of '%'" behavior is Lua 5.3+ semantics, not a Lua 5.2 bug. Existing `assert/string-issues.lua` explicitly asserts the Lua 5.2 behavior, so it was left unchanged. The confirmed high-severity parts — unbounded recursion depth and missing interrupt polling in `matchbalance` — were fixed.
- **Item 9 (MathLib.random):** The analysis claimed a possible infinite loop. Re-verification showed the overflow produced a biased result (typically always returning `low`) or an assertion failure under `-ea`, not an infinite loop. The fix handles the unsigned range width correctly and preserves existing seeded outputs.
- **Item 12 (negative zero):** Fixing `LuaDouble.valueOf` alone was insufficient; `FuncState.numberK`, `DoubleToStringConverter.shouldEmitMinus`, and `StringFormat.addQuoted` also normalized or suppressed `-0.0`. All four sites are fixed and covered. `LuaTable` also canonicalizes numeric keys so `-0.0` and `0` remain the same table key.

### Milestones and regression coverage

1. **Build/re-verification:** branch cut from `main`; each item re-checked against source and existing tests. Results for every new regression test were also run against base commit `c2d6c70`; the tests fail there as expected (including the bytecode loader crash on malformed counts).
2. **Core safety fixes:** `BytecodeLoader` count/string/stack/parameter validation and depth guard; `table.create` preallocation cap and `LuaTable` overflow guard; shared `table.unpack` range validation; `Buffer.append` capacity fix. Tests: `BytecodeLoaderTest`, `TableTest.testInvalidPreallocationsAreRejected`, `table_spec.lua` (`table.create`, `table.unpack` proxy ranges), `BufferTest`.
3. **Runtime/coroutine fixes:** `gsub` yield offset state and resumed-last-match handling; `LuaInterpreter` resumed comparison upvalue closing and concatenation stack top; `DebugState.shrinkStackIfError` active-frame retention; `StringMatch` recursion depth guard and `matchbalance` interrupt polling. Tests: `coroutine/gsub.lua`, `coroutine/regressions.lua`, `ResumeStateTest`, `DebugStateTest`, and `string_spec.lua` pattern-depth test.
4. **Semantics/stdlib fixes:** `StringFormat` non-finite/`2^64` handling; negative zero preservation across parsing/formatting; `Bit32Lib.arshift` out-of-range shifts and `extract`/`replace` overflow checks; `StringPacker` exact length bounds and malformed `s`/`z` handling; `NumberParser` saturated hex exponents and long mantissas; `LuaString` thread-local cache, negative-zero-safe slice interning, and `substring` bounds; `MathLib` unsigned random range projection. Tests: `bit32_spec.lua`, `math_spec.lua`, `parser_spec.lua`, `string_spec.lua`, `LuaStringTest`, and a negative-zero table-key spec.
5. **Final verification:** `./gradlew clean build --no-daemon` passes all tests, Checker Framework, JaCoCo report/floor, and both Windows portability skips remain explicit.

### Deferred (lower-severity/other edge items)

Items 16–22 from section 5 remain deferred per the requested scope: `table.insert`/`remove` position validation, `LuaState.handleInterrupt` empty-stack guard, `debug.setmetatable` return value, lexer control-byte whitespace, result-array caps beyond `table.unpack`, constant-folding divide-by-zero cleanup, and `LuaUserdata.equals` policy. No feature/roadmap items from sections 6–8 were started.

---

## 11. Implementation notes: edge-case hardening batch

**Branch:** `fix/runtime-hardening` (stacked on the section 10 commit). Scope was items 16–22 from section 5; no feature work was added.

### Re-verification corrections

- **Item 16 (table positions):** Confirmed and fixed per PUC Lua 5.2–5.4 (`insert` requires `1 <= pos <= #t+1`; `remove` validates only when `pos != #t`, accepting `1 <= pos <= #t+1`, and returns one `nil` at `#t+1`). The legacy LuaJ comparison fixture `compare/tablelib.lua` used invalid positions (`insert(t,10,…)`, `remove(t,10/-1)`) and was changed to assert errors via `pcall`; `compare/tablelib.out` and the PUC spec assertions were updated accordingly. `assert/lua5.1/nextvar.lua` only uses valid positions and is unaffected.
- **Item 17 (interrupt handling):** The empty-debug-stack crash was confirmed and fixed by using `DebugState.getStack()` and treating `SUSPEND` as a no-op when no Lua frame exists (a host compile has nowhere to suspend to). `AtomicBoolean`/`getAndSet(false)` was adopted for the interrupted flag as cleanup; the original clear-before-handler already preserved interrupts raised during the handler, so only the empty-stack path is a deterministic regression test.
- **Item 18 (debug.setmetatable):** Confirmed PUC returns its first argument for tables, userdata and all primitive types. `compare/metatags.out` (34 print calls) was also affected in addition to `compare/debuglib.out`; both snapshots were regenerated to the corrected return values and `debug_spec.lua` covers the behavior directly.
- **Item 19 (lexer whitespace):** Confirmed PUC Lua only treats space and `\t\n\v\f\r` as whitespace. `CharProperties.isSpace` is now limited to those six characters; raw control bytes are rejected outside strings and preserved by `\z` instead of being silently skipped.
- **Item 20 (result limits):** Confirmed for `string.byte` and `utf8.codepoint`; the `utf8.codes` mention in the initial report was overstated because it returns an iterator and allocates nothing proportional to input. Added a shared `MAX_RESULTS = 1_000_000` matching PUC Lua's `LUAI_MAXSTACK` stack check for `string.byte`, `utf8.codepoint`, and `table.unpack` (with the existing `"too many results to unpack"` message for the latter).
- **Item 21 (constant-fold divide-by-zero guard):** **Dropped as a bug.** The guard matches PUC Lua 5.2's `constfolding` (`if (op == OP_DIV || op == OP_MOD) && v2 == 0`), and Lua 5.3/5.4 `validop` also rejects folding these operations. Removing it would produce bytecode that diverges from PUC. Documented the intentional guard with a comment instead.
- **Item 22 (userdata equality):** **Documented, not behavior-changed.** Equality by metatable identity plus underlying Java `Object.equals` is an intentional embedding policy; existing `UnaryBinaryOperatorsTest` explicitly asserts two wrappers around the same Java object compare equal without invoking `__eq`, and `rawequal`/table-key behavior follows from it. Switching to wrapper identity would be an API/behavior change requiring ComputerCraft review, so it is deferred; `LuaUserdata.equals` now documents the policy.

### Milestones and regression coverage

1. **Re-verification:** items 16–22 checked against PUC Lua 5.2/5.3/5.4 sources and existing Java/Lua snapshots; corrections recorded above.
2. **Fixes/tests:** `table.insert`/`remove` bounds + one-nil return for `remove` at `#t+1`; interrupt empty-stack guard; `debug.setmetatable` return + updated `debuglib`/`metatags` snapshots + `debug_spec` test; lexer whitespace + `\z`/control-byte parser tests; shared `MAX_RESULTS` limit + `string.byte`/`utf8.codepoint`/`table.unpack` limit tests; constfolding comment; userdata equality documentation.
3. **Base verification:** the new unit/spec/compare tests were run against commit `c005904`; 20 fail there as expected (including `LuaStateInterruptTest`, bounds tests, whitespace tests, result limits, and the updated snapshots). Item 21 and 22 have no behavior regression test because they were correctly dropped/documented.
4. **Final verification:** `./gradlew clean build --no-daemon` passes all tests (including `LuaStateInterruptTest`, updated compare snapshots, Checker Framework, and JaCoCo floor).


---

## 12. Implementation notes: build hygiene

**Branch:** `fix/runtime-hardening` (stacked on section 11). Scope was section 2.4 build recommendations and sequence step 3; no runtime behavior or feature work was added.

### Changes

- **Checker output isolation:** checker tasks now emit to distinct `build/classes/java/checker/doubles` and `build/classes/java/checker/nonNull` directories, and task naming no longer uses Gradle's internal `uppercaseFirstChar` helper.
- **Instrumentation lifecycle and verification:** registered an explicit `cleanInstrumentJava` `Delete` task for `build/classes/java/main`; added a `verifyInstrumentedClasses` verification task (wired into `check`) that asserts source classes are all present, `module-info.class` exists, generated classes exist, source classes retain the toolchain's class-file major version, and generated classes stay within valid Java class-file versions (currently 164 source + 23 generated = 187 classes at Java 61).
- **Build-tools cleanup:** corrected jar `Main-Class` and `application` main class to `cc.tweaked.cobalt.build.MainKt`; removed the unused `kotlinx-coroutines-core` dependency from the `kotlin` bundle and removed the unused `kotlin-platform` alias; added `simplelogger.properties` defaulting to `warn`, removing per-class instrumentation INFO noise.
- **Gradle configuration and reproducibility:** added `gradle.properties` with configuration cache, parallel execution, and build cache enabled; enabled dependency locking for root and `build-tools` (`gradle.lockfile`, `build-tools/gradle.lockfile`, `settings-gradle.lockfile`); enabled reproducible file order/timestamps for archives.
- **Publishing and packaging:** added `withJavadocJar()`, fixed 31 Javadoc doclint errors (malformed HTML in `DoubleToStringConverter` and stale LuaJ links in six files; 100 missing-comment warnings remain for the documentation pass), embedded `LICENSE` and `LICENSE.doubles` under `META-INF/` in jars, added manifest metadata, updated POM URLs/issues/SCM/licenses to the fork (MIT + BSD-3-Clause), and gated the upstream SquidDev publishing repository behind `-PpublishSquidDev` so `publishToMavenLocal`/JitPack no longer attempts to use upstream credentials.

### Verification

- `./gradlew clean build --no-daemon`: **682 tests, 0 failures, 49 expected skips**; Checker Framework, JaCoCo floor (95.8% line, 81.5% branch), and `verifyInstrumentedClasses` all pass. Configuration cache stored and reused; parallel execution and build cache verified.
- `./gradlew javadoc`: succeeds after fixing doclint errors; `cobalt-0.9.9-javadoc.jar`, `-sources.jar`, and main jar all contain `META-INF/LICENSE` and `META-INF/LICENSE.doubles`; main jar manifest has implementation metadata.
- `./gradlew publishToMavenLocal -x test -x check -Dmaven.repo.local=<temp>` (JitPack command shape): publishes main, sources, and Javadoc artifacts plus fork POM metadata and both licenses.
- Repeated `./gradlew clean jar` builds produced identical main jar SHA-256 (`01238732a194e1e93db8e368ed5dbffa169970eb807b64b37b38df12fe85b9c6`), confirming reproducible archives.
- `./gradlew :build-tools:assemble`: distribution contains `kotlin-stdlib` only (no `kotlinx-coroutines-core` jar), and jar/start script use `MainKt`.

### Remaining release follow-through (not part of this batch)

- Bump the fallback/version for the fork release, create the release tag, push the branch/open the PR, verify the JitPack coordinate build log, and switch `Computercraft-Legacy` to the JitPack coordinate (deferred per request not to submit the PR yet).


---

## 13. Implementation notes: Windows test portability

**Branch:** `fix/runtime-hardening` (stacked on section 12). Removed the last two Windows-specific test skips.

### Changes

- **`AssertTests.lua51` / `files.lua`:** removed the Windows assumption and made the Lua 5.1 I/O test portable by closing the output/default-input and opened/line handles before platform-sensitive `os.rename`/`os.remove` calls, draining `io.lines` iterators so their files close, and restoring `io.stdin`. The repeated file-handling loop still exercises 600 opens and `collectgarbage()` calls without relying on Windows GC timing to release OS file locks.
- **`CompareTest.libs` / `compare/oslib.lua`:** removed the Windows assumption; the fixture now uses actual `os.tmpname()` paths and closes the opened handle before rename/remove instead of relying on the `pcall` wrapper dropping a userdata handle. The golden snapshot is unchanged, and the test no longer creates a repository-root `string` scratch file.

### Verification

- `./gradlew clean build --no-daemon`: **682 tests, 0 failures, 47 expected skips** (only LuaSpec pending tests remain); Windows `files` and `oslib` tests pass.


---

## 14. Implementation notes: testing, refactor, and documentation pass

**Branch:** `fix/runtime-hardening` (stacked on section 13). Scope was section 9 step 4 plus the section 7.4 documentation work needed to make the fork usable outside CC-Legacy. No feature work or public behavior changes were added.

### Scope audit

Every candidate was checked against the current tree before implementation.

| Area | Audit result | Action taken |
|---|---|---|
| Already completed in earlier batches | Windows `files`/`oslib` skips (section 13), build hygiene (section 12), CI/JaCoCo/`.gitattributes` (section 2), section 5 regression tests, resumed comparison/concat correctness (bug #13) | Not redone; refactors preserve that behavior and add missing coverage only |
| Direct interrupt, unwind, debug, loader, protected-call, and state-isolation tests | Confirmed genuine gaps: no direct Java tests for active-frame suspend/resume, `handleInterruptWithoutYield` re-arm, interrupt during hook, `UnwindThrowable` shapes/guards, `DebugHook` callbacks, in-memory `ResourceLoader`/`SystemBaseLib`, nested `ProtectedCall`, or `LuaState` isolation | Added 8 focused new test classes |
| Remaining compiler/resource limits | Confirmed remaining `BytecodeLoader` header/count/string/endianness branches, lexer/compiler limits, `LoadState.checkMode`, and bytecode-format error mapping; existing ten `BytecodeLoaderTest` cases and script limits already covered | Added `BytecodeLoaderLimitsTest` and `CompilerErrorLimitsTest`; did not duplicate existing tests |
| Fixture discovery | `AssertTests`, `CompareTest`, and `CompilerUnitTests` still used hand-maintained `@ValueSource` lists; directory listings contained explicit exclusions and junk companions | Replaced with sorted `@MethodSource` discovery and guard tests |
| Fixture/test cleanup | Confirmed duplicate `TableTest` methods, unreferenced junk fixtures, cwd `libs`/root scratch writes, global `TimeZone` mutation, and shared `LuaSpecTest` state | Deduplicated `TableTest`, removed confirmed junk, moved relative test I/O into per-test temp directories, restored time zones, isolated spec environments per file |
| `OperationHelper` error decoding | Confirmed duplicated frame/instruction decoding, `pc <= code.length` off-by-one, and assert-only opcode validation | Extracted shared defensive decoder using `pc < code.length` and explicit operand-mode checks |
| `LuaInterpreter` resume/normal duplication | Confirmed duplicated conditional jumps, concat finalization, and call-result distribution; bug #13 correctness fixes were already present | Extracted shared helpers preserving existing semantics and added repeated-yield/call-result regressions |
| Documentation | Confirmed README still said "Using: Don't", 7 exported packages lacked `package-info.java`, stale LuaJ examples/claims remained in public Javadocs, and listed typos were present | Rewrote README, added package docs, corrected stale Javadocs/contracts, and fixed typos |
| License headers | Missing-header files all exist in upstream/master (including LuaJ/Lua/V8-derived code); none are fork-new | No banner headers added to existing upstream files; existing MIT/BSD license files and jar embedding retained |
| Outside step 4 / intentionally deferred | Broad section 7.3 refactors (internal.string cycle, factory consolidation, mutable API encapsulation, monolith splits, build-tools self-check), dead-code removals, benchmark consolidation, fuzzing/differential conformance, performance and feature work | Deferred unchanged; no scope creep |

### Implemented changes

- **Interrupt/unwind/debug/loader coverage:** added `InterruptUnwindTest` (15 tests), `DebugHookTest` (6), `SystemBaseLibTest` (8), `ProtectedCallTest` (8), `LuaStateIsolationTest` (3), `LuaThreadErrorCleanupTest` (1), `BytecodeLoaderLimitsTest` (11), and `CompilerErrorLimitsTest` (6).
- **Refactors:** `OperationHelper` now shares `InstructionOperands`/`getInstructionOperands` with strict `pc < code.length` bounds and safe opcode-mode fallbacks; `LuaInterpreter` shares `conditionalJump`, `finishConcat`/`resumeConcat`, and `writeCallResults` between normal and resumed execution. `OperationHelperTest` (5 tests) and extra `coroutine/regressions.lua` cases cover error attribution, repeated concat yields, fixed/multret calls, and tail calls.
- **Fixture discovery and tests:** added `TestResources` and discovery guards; retained the existing `verybig` exclusion because its golden `.lc` is stale (documented in code); consolidated duplicate `TableTest` bodies into `TableArrayTest` coverage; removed confirmed junk fixtures (`table-hash-03.lua`, `controlchars.l`, `args.out`, `tmp1.out`, `tmp2.out`, and orphan `perf/*.out`).
- **Test portability:** `ScriptHelper` now accepts `@TempDir` working directories, closes tracked test files, restores the previous default time zone, and resolves relative test I/O against the temp directory; `IoLib`/`OsLib` test shadows honor that directory. `AssertTests`/`CompareTest`/other `ScriptHelper` users close helpers; `LuaSpecTest` creates one fresh state per spec file; snapshot updates require explicit `-Pcobalt.update` forwarding.
- **Documentation:** rewrote `README.md` with fork provenance, Java 17/bytecode and instrumentation requirements, build/test/Javadoc/publish commands, JitPack/CC-Legacy coordinate caveats, embedding quick-start, interrupts, module/jar/license details, and real limitations. Added `package-info.java` for all 7 previously undocumented exported packages, fixed stale LuaJ-era docs in `LuaValue`, `LuaTable`, `Varargs`, `LibFunction`, `LuaInterpretedFunction`, `LoadState`, `LuaState`, `LuaDouble`, `LuaC`, and `LuaError`, documented `AutoUnwind`/`SuspendedAction`/`Pause`/`UnwindState`/`DebugFrame.state` and build-tools descriptor contracts, and fixed the listed American English typos (including test `TableOperations` and build-tools typos).

### Verification

- `./gradlew clean build --no-daemon`: **736 tests, 0 failures, 0 errors, 47 expected skips** (46 LuaSpec `:!cobalt` pending cases + disabled `PerformanceTest`); Checker Framework, JaCoCo floor (**96.3% line / 82.6% branch**), `verifyInstrumentedClasses` (**188 classes: 165 source, 23 generated; Java 61**), and `javadoc` all pass.
- `./gradlew test --rerun-tasks --no-daemon`: **736 tests, 0 failures, 47 expected skips**; no root scratch files (`abc.txt`, `seektest.txt`, `tmp1.out`, `tmp2.out`, `libs`) are left behind.
- `./gradlew javadoc --no-daemon`: succeeds with no doclint errors and no stale public LuaJ references in touched docs; missing-comment warnings remain for later documentation polish.
- Configuration cache stored and reused (including dependency-lock/build-cache setup); `git diff --check` passes; Windows `files`/`oslib` remain enabled and passing.

### Deliberate residuals

- The 9 byte-identical lua5.1 fixtures are kept in `assert/lua5.1` and `bytecode-compiler/lua5.1`: they load through different resource roots/roles (runtime script loader vs bytecode golden compiler input) and `files.lua` already has platform-specific divergence; merging them would require changing loader semantics. Duplicate `TableTest` method bodies were safely removed without losing coverage.
- `verybig.lua/.lc` remains present and excluded from discovery because its golden bytecode metadata is stale; regenerating it was out of scope for this pass.
- `LuaSpecTest` isolation is per spec file (deterministic order within each file), not per individual `it`; full per-test cloning was not needed because tests within each file intentionally share setup state.
- Compiler limits that require very large scripts (control-structure offset over ~131k instructions, constructor/function count limits near `MAX_INT`, label/goto limits near 32k) are not unit-tested to avoid slow, memory-heavy fixtures.
- Multi-return helper asymmetry discovered during the refactor is now explicit and documented in `writeCallResults` (`clearExtrasOnFixed`): normal fixed-result calls leave extras untouched, while resumed calls clear them to `NONE`, matching prior behavior exactly.


---

## 15. Implementation notes: performance work and repo-local benchmarking

**Branch:** `fix/runtime-hardening` (stacked on section 14). Scope was all 12 opportunities in section 6 plus repo-local performance testing. No feature work or public behavior changes were added.

### Repo-local benchmark harness

- Replaced the leaky legacy script benchmark and disabled timing test with the consolidated JMH suite in `src/test/java/cc/tweaked/cobalt/benchmark/`: **80 benchmark declarations / 127 measured parameterized configurations** covering call stacks, numeric loops, direct arithmetic, formatting, tables (lookup/churn/metatable cache/move/sort), strings and patterns, compiler inputs, interpreter overhead, and the `perf/` Lua scripts (`binarytrees`, `fannkuch`, `nbody`, `nsieve`, `primes`).
- Added `./gradlew benchmarkFast`, `./gradlew benchmark`, and `./gradlew benchmarkFull` with Java 17 toolchain launch, optional `-PbenchmarkFilter`, `-PbenchmarkResult`, and `-PbenchmarkProf=gc`, and JSON output under `build/reports/benchmarks/`. Benchmarks remain excluded from `check`/`build`; there are no timing assertions in the normal test suite.
- README's **Benchmarks** section documents commands, coverage, output, and the hardware/noise caveat; production performance validation remains in ComputerCraft-Legacy.
- Fixed benchmark integrity issues: mutating table/sort benchmarks avoid invocation-level setup contamination, `TableOps` uses a fixed seed, `StringBenchmarks.equalsFlat` compares distinct equal-byte strings, and the loop-invariant `MetatableCacheBenchmarks.cacheHit` method was removed after independent review confirmed JIT hoisting made it invalid. `TableSortBenchmarks` includes the shared fresh-table copy cost in both baseline and post-change runs, so sort speedups are conservative. Baseline artifacts remain under ignored `build/reports/benchmarks/`; raw JSON is not committed.

### Baseline methodology and environment

- Initial pre-optimization baseline: commit `7af0841` on Windows 11 Pro (131 GB RAM), Gradle 9.5.1, launcher JDK 25.0.5.1, Java 17 compilation/runtime toolchain, JMH 1.37.
- `BenchmarkFast` default settings: 1 fork, 1 warmup iteration at 250 ms, 2 measurement iterations at 250 ms, all classes in one fork. The initial full fast run took 2m42s and produced 127 entries; the final full fast run after all harness fixes produced 127 entries in 2m53s.
- Per-package comparisons used the same benchmark classes and filters against a baseline worktree at `7af0841` (benchmark-only fixes and benchmark source updates were applied there without changing production code), plus repeated runs/medians for noisy cases. The final full-fast run was also recorded, but absolute cross-time full-run comparisons showed environment drift on unchanged benchmarks, so retained-change conclusions rely on the near-time paired comparisons rather than one early-vs-late full run.
- **Noise caveat:** these runs are desktop-class local measurements, not isolated benchmark hardware. Short 250 ms iterations and CPU/JIT/background variation produced 10-30% swings even on unchanged microbenchmarks; representative wins below were reproducible where noted, and slow/utility paths were not treated as regressions unless consistent. Use same-machine relative comparisons and validate production impact in ComputerCraft-Legacy.

### Item audit and disposition

| # | Item | Disposition | Implementation / evidence |
|---|---|---|---|
| 1 | Per-call stack allocation | **Retained** | Added non-exported `cc.tweaked.cobalt.internal.StackPool`: per-thread, exact-length (`1..NILS.length`), capped (64 arrays / 4096 slots), clears every slot to `Constants.NIL` on release; `LuaInterpreter.createStack` acquires, `DebugState.popInfo` releases only after frame detach/clear. Active/suspended/error-retained frames are never recycled. `StackPoolingTest` covers reuse/clearing, hooks, recursion/tail/varargs/upvalues, coroutine yields, errored retention, and state isolation; `DebugState.popInfo` documents the stack-clearing/recycling contract. `CallBenchmarks.directRecursion` GC allocation dropped from **102,345 B/op to 138 B/op**; paired pre/post stack runs showed tail recursion **1.34x**, scripts **1.13-1.62x** on binarytrees/fannkuch/nsieve/primes while short direct-recursion throughput was noisy (~1.05x). |
| 2 | `OP_FORLOOP` boxing / integer cache | **Retained** | Added `LuaInteger` fast path in `OP_FORLOOP` using `long` step/limit arithmetic with existing double fallback, plus widened `LuaInteger` cache from `[-256,255]` to `[-1024,1023]`. `ForLoopTest` covers integer/fractional/zero/NaN/inf/negative steps, boundary overflow, `-0.0`, and debug local visibility; adjusted one cache-identity test sample. Final fast comparison: numeric loops ~**1.05-1.08x**, Lua arithmetic loop **1.37x**; targeted runs observed up to **1.5x** on outside-cache loops; noise understood. |
| 3 | Arithmetic round-trips | **Retained (narrowed)** | Added `long` integer fast paths to `OperationHelper.add`/`sub` mirroring existing `mul`; left `div`/`mod`/`pow` on IEEE/double paths to avoid semantics risk. `ArithmeticFastPathTest` covers overflow, types, mixed/string coercion, `-0.0`, NaN/inf, cache boundaries, metamethod yields. Repeated paired add/sub medians: int add **1.78x**, int sub **1.51x**; non-int microbench varied roughly 0.8-1.2x (no consistent regression; direct microtest confirmed no systematic non-int slowdown). |
| 4 | Double-to-string hot path | **Retained (output-preserving)** | Replaced `LuaDouble` 15/17-precision `Buffer -> LuaString -> String -> Double.valueOf` round trip with direct `DoubleToStringConverter.toPrecisionBytes`, reusable thread-local scratch, and one parse String; exact 15-then-17 fallback semantics preserved. `NumericFormattingTest` + converter tests cover golden/subnormal/boundary corpus, roundtrips, `-0.0`, specials, reentrant/yielding `%s`, concurrency; differential check against baseline matched 4,000 random bit patterns and 24,846 targeted outputs. Paired medians: checkLuaString **1.17x**, toString **1.20x**, string.format float **1.44x**; fixed typical **1.56x**, precision typical **1.12x**, slow/exponential paths ~0.94-1.10 (noise). |
| 5 | Metatable cache invalidation | **Retained** | `LuaTable.setNodeValue` now invalidates only the matching `CachedMetamethod` flag (fast underscore/length guard then exact key check), preserving unrelated cached absences; all write/reinsert/clear paths covered. `TableOptimizationTest` verifies per-key invalidation and unrelated writes. Paired runs: unrelated write invalidation **1.54-1.93x**, churn write lookup **1.12-1.41x**. A separate read-only cache-hit microbenchmark was removed after review because JIT loop hoisting made its score meaningless; the retained optimization is evidenced by the real write/lookup paths above. |
| 6 | Table lookup/allocation | **Partially retained** | Fused `trySet` lookup/insertion with array fast path hoisted; added validation/error preservation and `OperationHelper.setTable` benchmark (`operationSetExisting` ~1.05x). **Dropped** ThreadLocal `rehash` scratch (no clear win, possible regression) and `setNodeVector`/hash-function/pairs-order changes (high correctness/golden risk, no safe measurable win). Table/weak/collision/rehash/-0.0 tests pass. |
| 7 | Per-instruction overhead | **Partially retained** | `LuaState.isInterrupted()` now short-circuits `false` when the final `interruptHandler` is null, avoiding the volatile `AtomicBoolean` read while preserving polling with a handler; Proof documented in code/test reasoning. **Dropped** hook-version/loop hoisting: `DebugState.onInstruction` is already tiny and final, and mid-run `sethook`/yield/resume state makes hoisting subtle; no compelling JIT win was established. Paired hook/overhead runs improved **1.15-1.54x** on no-handler hook loops; no-handler/idle loops noisy; interrupt/suspend/hook tests all pass. |
| 8 | Pattern matching hot path | **Dropped (already partially fixed)** | Batch-1 depth guard (`MAX_MATCH_DEPTH = 200`) remains; no additional change retained. Attempted batched interrupt polling + backtracking step budget showed no consistent benchmark win (quiet paired runs were mixed/regressive, e.g. long find/gmatch below baseline) and added a 2.2s failure-mode test/behavior limit; reverted cleanly with evidence. Existing `ProtectionTest`/string specs pass. |
| 9 | String interning/ropes | **Race fix retained; rope-perf candidate dropped** | ThreadLocal short-string cache was already fixed in batch 1 (not redone). Fixed real `flatten()` concurrent class-cast race by passing captured contents into `flatten(rootContents)` and publishing `this.contents = out`; kept flat/rope equality/compare/hash/concurrency tests. Attempted non-flattening rope cursor for compare/equals/hash but it regressed benchmark paths to **0.37-0.67x**; reverted. Flat paths remain baseline; no regression retained. |
| 10 | Table utilities (`move`/`sort`) | **Retained** | `LuaTable.move` uses overlap-safe `System.arraycopy` for non-weak array ranges; `TableLib.move` uses raw fast accesses for plain-table moves (same/cross-table) with fallback. `table.sort` fast path now handles plain tables with unique `LuaInteger` values via primitive `long[]` keys (preserves value objects and falls back on duplicates/non-integers/strings/metatables/comparators). Paired runs: move array **1.25-1.43x**, overlap **1.20-1.43x**, cross-table **1.15x**; default sort random **3.48-3.66x**, sorted **6.45-7.72x**; comparator path unchanged/noisy. Tests/goldens preserve Lua semantics and tie-order fallback. |
| 11 | Number formatting scratch | **Retained** | Added synchronized borrowed thread-local scratch to `DoubleToStringConverter`, `BigNumDtoa`, `FastDtoa`, and `FixedDtoa` with reentrant fresh-scratch fallback; `FormatDesc` reused per `StringFormat` state (`FormatOptions` allocations removed from double conversions); inlined 128-bit fixed loop and cached immutable `DiyFp`. Checker Framework nullness annotations resolved; generator/concurrency/yield/reentrant tests pass; differential corpus matched baseline exactly. Formatting measurements above include scratch gains; slow paths ~1.0x. |
| 12 | Lexer/parser allocations | **Retained** | Replaced per-`Lex` `HashMap<ByteBuffer,LuaString>` with private open-addressing byte-slice interner (no `ByteBuffer.wrap`/copy on hits), reserved-word lookup now allocation-free length/prefix switch (exact keyword set incl. `goto` contextual), safe geometric token-buffer growth guard. `LexHardeningTest` covers reserved words, boundary growth, long strings/comments, UTF-8/non-ASCII, thread/chunk isolation; golden bytecode/listings unchanged. Paired runs: identifier-heavy **1.26-1.27x**, comment-heavy **1.13-1.30x**, string-heavy **1.09x**, number-heavy ~0.88-1.02 (noise). |

### Verification

- `./gradlew clean build --no-daemon`: **779 tests, 0 failures, 46 expected LuaSpec pending skips** (disabled legacy `PerformanceTest` removed; no new skips), Checker Framework (`checkerDoubles` + `checkerNonNull`), JaCoCo floor (**96.3% line / 82.9% branch**), `verifyInstrumentedClasses` (**195 classes: 172 source, 23 generated; Java 61**), Javadoc/Javadoc jar, and configuration cache all pass.
- `./gradlew benchmarkFast` full suite ran successfully (2m42s baseline / 2m53s final, 127 measured configurations each); filtered `benchmarkFast` and `benchmarkFull` runs verified filters, JSON result paths, GC profiler, and both fast/full runners. No timing assertions exist in `test`/`check`; no root scratch files remain.
- `git diff --check` clean; all work local on `fix/runtime-hardening`; no PR opened.

### Intentional residuals

- No timing gates were added to `check`/CI; local fast runs are noisy relative indicators only. Production validation remains ComputerCraft-Legacy's job.
- Dropped experiments are documented above: hook hoisting/version cache, pattern batching/step budget, rope cursor, rehash scratch, `setNodeVector`/hash changes, and broad arithmetic changes for `div`/`mod`/`pow`. New helper APIs live only in the non-exported `cc.tweaked.cobalt.internal.*` package; exported public behavior/API was left unchanged (aside from the intentional `LuaInteger` cache identity widening).
- `table.move` cross-table still uses raw per-element access rather than `System.arraycopy` (private storage in another package); same-table arraycopy is retained. String/comparator/non-integer sort paths still use the original yielding heap sort.
- `Bignum` arithmetic still delegates to mutable `BigInteger`; only allocation hot spots/scratch were reduced. `LuaDouble` still allocates one parse `String` for the precision-roundtrip check because `Double.parseDouble` requires a `String`.


---

## 16. Implementation notes: testing and documentation P2 polish

**Branch:** `fix/runtime-hardening` (stacked on section 15). Scope was section 4.3 P2 and the remaining documentation polish. No production feature work or runtime behavior changes were added.

### Testing and CI polish

- **Lua 5.3 fixture selection:** ported `vararg.lua` from `upstream/feature/lua-tests` commit `92d81fa` into `src/test/resources/assert/lua5.3/` alongside the existing `db.lua`, `nextvar.lua`, and `tpack.lua`; evaluated the remaining upstream files and documented concrete exclusion reasons (unsupported Lua 5.3 syntax/semantics, C API/interpreter harness, version-specific diagnostics) in `src/test/resources/assert/lua5.3/README.md`. `AssertTests.lua53` discovery guard now requires all four fixtures.
- **Differential conformance:** added `scripts/differential-conformance.sh` and manual `.github/workflows/conformance.yml` (`workflow_dispatch`, non-blocking/continue-on-error). It tests available system `lua5.2`/`lua5.3`/`lua5.4`/`lua` binaries against `spec/_run.lua` and `compare` fixtures, stages `args.lua` for legacy `package.path` resolution, runs fixtures in isolated temporary work directories, writes logs/diffs to `build/conformance/`, and skips missing interpreters while always exiting 0. Validated script syntax and graceful missing-interpreter behavior locally; it is diagnostic and not a merge gate.
- **Seeded fuzz/property tests:** added `SeededNumericRoundTripPropertyTest` (4,208 finite double patterns plus NaN/special strings; bitwise round trips through direct parser and Lua `tonumber`), `SeededExpressionPropertyTest` (400 generated arithmetic/boolean programs compared to Java expectations and checked for bitwise deterministic reruns), and `SeededBytecodeMutationPropertyTest` (450 deterministic mutations/truncations/header/count corruptions required to compile or throw only `CompileException`/`LuaError`). Fixed seeds, @Timeout, no skipped tests, total added test time ~0.1s.
- **CI workflows:** added manual `.github/workflows/benchmarks.yml` (fast/full suite choice, optional filter/GC profiler, Java 17, uploads JMH JSON) and `.github/workflows/consumer-integration.yml` plus `scripts/consumer-integration.sh` (publishes a local Cobalt snapshot, temporarily patches CC-Legacy's Cobalt coordinate/repositories, runs `compileJava compileTestJava`, restores consumer files on exit). Script validates version/tasks safely and was tested with a stub consumer; YAML parsed successfully, wrappers/scripts syntax-checked, and local publish of `0.9.9-local` succeeded. Consumer CI is optional/manual and compile-only (does not run CC-Legacy tests or shading).

### Documentation polish

- Removed all Javadoc/compiler warnings from the main source: **0 warnings / 0 errors** on `./gradlew javadoc --rerun-tasks --no-daemon --console=plain`. Added accurate Javadocs to public classes/methods/fields/constructors and package/module declarations across 64 files, including explicit no-arg constructors preserving existing implicit public constructor signatures (`LuaState.Builder`, `VarArgFunction`, `ResumableVarArgFunction`, `LuaClosure`) and narrow compiler suppression annotations for existing intentional fallthrough/unchecked code. No runtime behavior changes.
- Updated README with testing/fuzzing/conformance/CI workflow documentation and links to Lua 5.3 fixture provenance; corrected provenance wording that `all.lua` is upstream-only rather than copied locally.
- Public API behavior remains unchanged (new explicit constructors are signature-equivalent to prior implicit constructors); scripts are executable in git index.

### Verification

- `./gradlew clean build --no-daemon`: **784 tests, 0 failures, 46 expected LuaSpec pending skips**; Checker Framework (`checkerDoubles` + `checkerNonNull`), JaCoCo floor (**96.4% line / 82.9% branch**), `verifyInstrumentedClasses` (**195 classes: 172 source, 23 generated; Java 61**), Javadoc/Javadoc jar, and configuration cache all pass.
- `./gradlew javadoc --rerun-tasks --no-daemon`: **0 warnings, 0 errors**.
- `.github/workflows/{conformance,benchmarks,consumer-integration}.yml`: parsed with PyYAML; only `workflow_dispatch` triggers, expected inputs/permissions, no PR timing gate. `scripts/differential-conformance.sh` and `scripts/consumer-integration.sh` pass `bash -n`; differential script exits 0 with missing interpreters and writes `build/conformance/summary.txt`; consumer script verified against a stub consumer and local publish `0.9.9-local`.
- No root scratch files left; `git diff --check` clean; all work local on `fix/runtime-hardening` with no PR opened.

### Intentional residuals

- Differential conformance remains diagnostic only and is expected to report differences against system Lua versions; selected Lua 5.3 fixtures exclude unsupported syntax/harness files rather than patching Cobalt semantics.
- Consumer integration is compile-only/manual and depends on the public Computercraft-Legacy `main` layout; full consumer tests/game runtime remain outside this repository.
- Local system Lua interpreters are not installed on this Windows machine, so the differential script's actual interpreter results remain a CI/manual diagnostic rather than locally verified conformance results.


---

## 17. Implementation notes: Git-describe versioning

**Branch:** `chore/git-describe-versioning` (created from `main` after PR #2). This changes version metadata only; no runtime behavior changes.

### Changes

- `build.gradle.kts` now derives the version without a `VERSION` file:
  - `VERSION` environment variable (normalized by stripping a leading `v` before a digit), then `-PcobaltVersion` (same normalization), then Git history.
  - Git fallback uses `git describe --tags --always --first-parent --long --abbrev=10 HEAD` plus branch/status detection, formatted similarly to GTNH's `GitVersionModule`: exact clean tag `v0.9.10` -> `0.9.10`; commits after tag `0.9.10-<branch>.<distance>+<hash>`; dirty worktree `-dirty` suffix; dirty exact tag `0.9.10-<branch>+<hash>-dirty`; no tags -> `0.0.0-<branch>+<hash>`; Git unavailable -> `0.0.0`.
  - GitHub `GITHUB_HEAD_REF`/`GITHUB_REF_NAME` and JitPack `GIT_BRANCH` provide branch fallbacks on detached checkouts; branch names are sanitized to `[A-Za-z0-9-]`.
  - Git commands run through Gradle `providers.exec`, and configuration-cache behavior was verified: clean runs reuse the cache, while dirty/tagged state changes invalidate/recompute the version.
- `jitpack.yml` no longer passes the raw tag/`VERSION` through `-PcobaltVersion`; it invokes `publishToMavenLocal -x test -x check`, letting the build normalize `VERSION`/derive the clean version.
- GitHub workflows use full-history checkouts (`fetch-depth: 0`) for Git-derived versions: `main-ci.yml` and `benchmarks.yml`; `consumer-integration.yml` also uses full history for the Cobalt and Computercraft-Legacy checkouts (the latter's GTNH Git-version plugin requires tags). `main-ci.yml` no longer injects the raw tag name as `VERSION`.
- README documents the Git-describe/GTNH-style resolution, clean tag behavior, snapshots/dirty format, and clean JitPack coordinates (`v0.9.10` tag -> `0.9.10` artifact).

### Verification

- Version checks: clean branch -> `0.9.5-git.<distance>+<hash>` (detached fallback) / branch-aware with branch present; local dirty -> `-dirty`; temporary exact tag `v0.9.10` -> `0.9.10`; tag dirty -> `0.9.10-<branch>+<hash>-dirty`; commit after tag -> `0.9.10-<branch>.1+<hash>` (plus `-dirty` when dirty); `VERSION=v0.9.10` and `-PcobaltVersion=v0.9.12` normalize to `0.9.10`/`0.9.12`.
- Configuration-cache test in an isolated worktree confirmed dirty-state changes trigger version recomputation and repeated clean builds reuse the cache.

---

## 18. Implementation notes: low-risk overflow and fuzzing batch

**Branch:** `fix/fuzz-overflow-hardening` (cut from `main` at `2158192`). The first commit (`0434902`) carries the staged `.pi` sub-agent configuration updates onto the branch. The remaining commits contain only low-risk hardening, tests, and documentation; no feature/API/behavior changes beyond safer overflow errors were added.

### Scope audit

| Candidate | Disposition | Reason |
|---|---|---|
| Issue #79: fuzz format strings, patterns, `string.pack`/`unpack`, parser | **Implemented** | High value, test-only, deterministic seeds; aligned with existing seeded property-test pattern. |
| Issue #67: remaining string/table length overflows | **Implemented** | Direct safety win for player Lua; targeted guards avoid multi-GB allocations and unchecked array/capacity overflow. |
| Release/JitPack/README status | **Updated** | Current `0.10.0` tag is verified on JitPack and consumed by Computercraft-Legacy; the previous README still described that follow-through as pending. |
| Issue #91 (`ipairs` vs `pairs` error text) | **Deferred** | Changes observable Lua 5.2-style error behavior and existing compare snapshots; best paired with an explicit error-message compatibility decision. |
| Issue #31 (detailed argument errors) | **Deferred** | Cross-cutting error text/function-name plumbing affects snapshots and consumer-visible diagnostics; higher regression risk than this batch. |
| Issue #66 (memory limits via allocation sampling), #3 (persistence) | **Deferred** | Large design/feature efforts with adversarial/security and API implications; remain roadmap items. |
| Issues #82 (busted-style test port), #81 (benchmarking) | **Not selected** | #82 is test-maintenance with low runtime value; #81 is already substantially addressed by the existing JMH suite and manual workflow. |
| Existing ANALYSIS residuals (feature/refactor roadmap, `verybig` fixture, etc.) | **Unchanged** | Intentionally deferred; no scope creep into broad refactors or feature work. |

### Implemented changes

- **`Buffer.ensure` overflow hardening:** `ensure(int)` now rejects negative space and uses `long` arithmetic for required capacity and growth, preventing `length + space` from wrapping negative and silently bypassing array bounds. Added `Buffer.length()` for checked callers and `BufferTest.ensureRejectsOverflowInsteadOfWrappingLength`.
- **`table.concat` length validation:** `TableLib.concatImpl` resolves values once into a part list, tracks the total length in a `long` with an overflow check, and raises `LuaError("string length overflow")` before allocating a buffer. Metamethod/yield evaluation order is preserved. Added `OverflowHardeningTest.tableConcatRejectsTotalLengthOverflowWithoutAllocating` (2048 references to one 1 MiB string, no multi-GB allocation) plus normal/empty range coverage.
- **`string.gsub` checked appends:** `StringMatch` routes all `gsub` output through checked append helpers, keeping byte/string appends within `Integer.MAX_VALUE` and raising the same Lua length-overflow error instead of overflowing a `Buffer`.
- **`string.pack`/`unpack` overflow guards:** `StringPacker` uses a `long`-checked private buffer `ensure`, checks `(long) string.length() + 1` for `z` strings, and computes `unpack` required-end bounds in `long` so a huge `c` size cannot wrap the previous int check. `OverflowHardeningTest.unpackRejectsLengthOverflowCheckForHugeCharSize` covers the wrapped-size case.
- **Seeded property/fuzz tests (issue #79):**
  - `SeededFormatPropertyTest`: 900 deterministic iterations over generated/malformed `string.format` specs and mixed primitive arguments; successful calls must return a string, failures must be `LuaError`. Also covers 300 generated valid conversion specs.
  - `SeededPatternPropertyTest`: 350 deterministic pattern/subject/replacement combinations across `find`, `match`, `gmatch`, and `gsub`, including malformed patterns/escapes and an iterator termination bound.
  - `SeededStringPackPropertyTest`: 400 generated valid pack/unpack formats with `packsize` and final-position checks, plus 400 malformed format/data iterations requiring Lua-error-only failures.
  - `SeededParserPropertyTest`: 800 mutated valid Lua sources/random byte inputs requiring `LuaC.compile` to either return a valid prototype (stack size within `LuaC.MAXSTACK`) or throw `CompileException`/`LuaError`.
  - Added package-private `SeededPropertySupport` for shared standard-state setup, direct string-library invocation, and bounded random input generation.
- **Documentation:** README now lists the new seeded/fuzz and overflow test suites, documents the verified `com.github.MrFuzzihead:Cobalt-Legacy:0.10.0` JitPack coordinate and Computercraft-Legacy integration, and updates the version/JitPack examples from `0.9.10` to `0.10.0`.

### Verification

- `./gradlew clean build --no-daemon --console=plain`: **794 tests, 0 failures, 0 errors, 46 expected LuaSpec pending skips**; Checker Framework (`checkerDoubles` + `checkerNonNull`), JaCoCo floor (**96.4% line / 83.1% branch**), `verifyInstrumentedClasses` (**195 classes: 172 source, 23 generated; Java 61**), and Javadoc/Javadoc jar all pass.
- New focused tests: `BufferTest` (3), `OverflowHardeningTest` (3), and the four new seeded suites (6 tests) all pass; added seeded/overflow tests total ~0.07 s in the test report.
- `./gradlew javadoc --rerun-tasks --no-daemon --console=plain`: succeeds with 0 warnings/errors.
- `git diff --check` clean; no scratch files remain; JitPack API check reports `0.10.0` as `ok` and its POM is reachable; sibling Computercraft-Legacy uses the verified JitPack coordinate.

### Deferred items / deliberate residuals

- Issues #91, #31, #66, #3, #82, and #81 are intentionally not included; reasons are recorded in the scope audit above.
- `table.concat` now retains resolved string references until total-length validation completes, a small bounded temporary allocation; it is not covered by the existing JMH suite. No production allocation behavior changes outside oversized/error paths.
- Existing residuals from sections 14–16 remain: `verybig` fixture excluded as stale, large compiler-limit cases untested, differential conformance diagnostic-only, consumer integration manual/compile-only, and no CI benchmark timing gates.
- No PR was opened until this verification completed; the branch includes the `.pi` sub-agent configuration commit as requested.

---

## 19. Implementation notes: cleanup and test-hygiene batch

**Branch:** `chore/cleanup-test-hygiene` (cut from `main` at `a761374`, after PR #5). This is a cleanup/test-only batch; no public exported API or runtime behavior was changed.

### Scope audit

| Item | Disposition | Implementation / evidence |
|---|---|---|
| Regenerate and re-enable stale `verybig` bytecode fixture | **Completed** | Removed the exclusion in `CompilerUnitTests.lua51Fixtures()`, regenerated `verybig.lc` via explicit `-Pcobalt.update=true`, updated discovery guard from 23 to 24 fixtures and asserted `verybig` is present. Golden bytecode and round-trip checks pass. |
| Break `internal.string` -> `lib` dependency cycle | **Completed** | Added `CharProperties.isWhitespace(byte)` as a distinct number/pattern whitespace contract (currently matching ASCII Lua whitespace) and switched `NumberParser` to it; `StringLib.isWhitespace(byte)` remains as a public compatibility wrapper over the internal predicate. `StringMatch` no longer exposes the unused helper; pattern `%s` still uses its char-class table. `internal.string` no longer imports `org.squiddev.cobalt.lib`. |
| Safe dead-code cleanup without public API removal | **Completed** | Removed unused `SignednessGlb` import, deprecated throwing internal `Doubles.asNormalizedDiyFp(long)`, unused private `Parser.LUA_COMPAT_VARARG`, unused package-private `BytecodeLoader.NUMBER_FORMAT_*` constants, and the stale `@Deprecated` annotation on `LuaValue.first()`. Left exported API such as `DebugHook.TAILRETURN`, `ValueFactory.varargsOf(LuaValue)`, `LuaState.reportInternalError(Throwable)`, and `FormatDesc.ofUnsafe` untouched. |
| Build-tools descriptor self-check | **Completed** | Exposed `DefinitionData.builtinMethods` as internal and added `DescriptorSelfCheck.kt` in build-tools. It scans compiled classes with ASM, validates every `Names.kt` class, every `DefinitionData.kt` builtin method descriptor, `Varargs.first`/`LuaValue.toBoolean` lambdas, `SuspendedAction`/`Pause`/`UnwindState`/`DebugFrame` contracts, and includes an internal negative check that removes a builtin method and asserts detection. Added `verifyBuildToolDescriptors` (wired into `check`) using existing build-tools dependencies only; no dependency or lockfile changes. |
| Focused tests and documentation | **Completed** | Added `CharPropertiesTest` (all 256 byte values for both whitespace predicates; number-parser trim and NUL rejection) and updated README build/testing documentation. |

### Verification

- `./gradlew clean build --no-daemon --console=plain`: **797 tests, 0 failures, 0 errors, 46 expected LuaSpec pending skips**; Checker Framework (`checkerDoubles` + `checkerNonNull`), JaCoCo floor (**96.4% line / 83.1% branch**), `verifyInstrumentedClasses` (**195 classes: 172 source, 23 generated; Java 61**), `verifyBuildToolDescriptors` (**172 classes, 14 builtin methods** plus negative drift check), and Javadoc/Javadoc jar all pass.
- `./gradlew test --tests org.squiddev.cobalt.compiler.CompilerUnitTests -Pcobalt.update=true --no-daemon --console=plain` regenerated only `verybig.lc`; the subsequent clean build passes all 38 `CompilerUnitTests` cases (24 Lua 5.1 fixtures including `verybig`).
- `./gradlew javadoc --rerun-tasks --no-daemon --console=plain`: succeeds with 0 warnings/errors.
- `git diff --check` clean; working tree contains only batch changes; no new dependencies or lockfile modifications.

### Deferred items / deliberate residuals

- Public exported API cleanup remains intentionally untouched (`DebugHook.TAILRETURN`, `ValueFactory.varargsOf(LuaValue)`, `LuaState.reportInternalError(Throwable)`, `FormatDesc.ofUnsafe`, and related deprecated API); removing those would be an API break outside this low-risk batch.
- The stale `verybig` residual from sections 14/16 is now resolved; all other residuals from those sections remain (duplicate Lua 5.1 fixtures kept for loader roles, large compiler-limit tests omitted, differential conformance diagnostic-only, consumer integration manual/compile-only, no CI benchmark timing gates).
- Remaining feature/refactor roadmap items from sections 7/8 remain unchanged (monolith splits, factory consolidation, mutable API encapsulation, persistence, memory accounting, broader Lua conformance, source maps, optional Java 8 artifact).

---

## 20. Implementation notes: residual safety and test-debt batch

**Branch:** `chore/residual-safety-test-debt` (cut from `main` at `dd27476`, after PR #6). This batch covers the remaining low-risk residuals identified after the cleanup batch; no public exported API or runtime behavior was intentionally changed outside controlled overflow/error paths.

### Scope audit

| Item | Disposition | Implementation / evidence |
|---|---|---|
| `StringPacker.getNum` integer overflow | **Completed** | Rewrote digit accumulation to check overflow before multiplying; stops with the offending digit unconsumed so callers report their existing `invalid format`/limit errors instead of wrapping to a negative or zero size. Added `OverflowHardeningTest.packNumericOptionsRejectIntegerOverflow` covering `c`, `i`, `s`, and `!` oversized options plus the maximum valid `c2147483647` size. |
| Extended seeded fuzzing for `utf8`, `tonumber` bases, and table operations | **Completed** | Added `SeededUtf8PropertyTest` (450 random byte/operation iterations plus 250 valid codepoint round trips), `SeededTonumberPropertyTest` (600 generated valid base 2..36 values checked bitwise against Java plus 600 malformed/random base iterations), and `SeededTablePropertyTest` (600 iterations over insert/remove/move/sort/concat with bounded tables). Extended `SeededPropertySupport` with library/global invocation helpers. All tests accept only valid results or `LuaError` and complete under `@Timeout(15)` with fixed seeds; no unchecked exceptions were found. |
| Build-tools dead-code cleanup and extended self-check | **Completed** | Removed unused `InMemoryClassEmitter`, `Block.dump`/GraphViz helpers (`escapeForGraphViz`, `quoteForGraphViz`, `Block.dumpInstructions`). Replaced the private `ClassEmitter.subclassRelations` map with an internal `SubclassRelation` list plus lookup map; extended `DescriptorSelfCheck` to scan supertypes/interfaces, validate all `ClassEmitter` subclass relations (including supertype assignability), and add a negative missing-class detection check alongside the missing-method check. |
| Documentation and tracker | **Completed** | README documents the new seeded suites and numeric-option overflow coverage; `FuzziKB/Agent/SKILL_CANDIDATES.md` records this batch's recurring patterns and updated counts. |

### Verification

- `./gradlew clean build --no-daemon --console=plain`: **803 tests, 0 failures, 0 errors, 46 expected LuaSpec pending skips**; Checker Framework (`checkerDoubles` + `checkerNonNull`), JaCoCo floor (**96.4% line / 83.3% branch**), `verifyInstrumentedClasses` (**195 classes: 172 source, 23 generated; Java 61**), `verifyBuildToolDescriptors` (**172 classes, 14 builtin methods** plus negative method/class drift checks), and Javadoc/Javadoc jar all pass.
- New focused tests: `SeededUtf8PropertyTest` (2), `SeededTonumberPropertyTest` (2), `SeededTablePropertyTest` (1), and the added `OverflowHardeningTest` case (4 total in class); all pass with no skipped tests (~0.09 s combined in the report).
- `./gradlew javadoc --rerun-tasks --no-daemon --console=plain`: succeeds with 0 warnings/errors.
- `git diff --check` clean; no new dependencies or lockfile changes.

### Deferred items / deliberate residuals

- Public exported API cleanup remains untouched (`DebugHook.TAILRETURN`, `ValueFactory.varargsOf(LuaValue)`, `LuaState.reportInternalError(Throwable)`, `FormatDesc.ofUnsafe`).
- Larger roadmap items remain deferred (persistence, memory accounting/sandbox budgets, broader Lua conformance, source maps, optional Java 8 artifact, broader monolith/API refactors) along with the intentional duplicate Lua 5.1 fixture set, diagnostic-only differential conformance, manual compile-only consumer integration, and lack of CI benchmark timing gates.
- Upstream issue #91 still deferred because changing `ipairs` error behavior would alter observable Lua 5.2/PUC-style snapshots; #31 remains cross-cutting.

---

## 21. Implementation notes: skipped-spec and string-edge follow-ups

**Branch:** `fix/string-rep-concat-edge-cases` (cut from `main` at `8fa4d1d`, after PR #7). This batch closes the remaining low-risk string/table skipped-spec gaps; behavior changes are limited to fixing integer truncation/overflow paths and aligning one documented table.concat error string.

### Scope audit

| Item | Disposition | Implementation / evidence |
|---|---|---|
| `string.rep` large-count overflow | **Completed** | `StringLib.rep` now reads counts with `checkLong()` and uses `Math.multiplyExact`/`addExact` around the total-length calculation, throwing `LuaError("resulting string too large")` on arithmetic overflow or lengths above `MAX_LEN`. Re-enabled the skipped `string_spec.lua` overflow test (`:lua>=5.3`, no longer `:!cobalt`). |
| `table.concat` integer-boundary audit and skipped specs | **Completed** | Fixed `TableLib.concatImpl`'s `while (++i <= j)` wrap at `Integer.MAX_VALUE` by using `while (i < j) { i++; ... }`; re-enabled "avoids integer overflow" and added a two-element top-boundary range case. |
| `table.concat` non-string error alignment | **Completed** | Added `checkConcatValue` to accept string/number values via `checkLuaString()` and report `invalid value (<type>) at index <index> in table for 'concat'` for others using `ErrorFactory.typeName` (preserving Cobalt's `__name` handling). Re-enabled the PUC-style spec expectation, added a named-table case, and removed the duplicate `:cobalt` test that asserted the old `bad argument` message. |
| Seeded string invariant tests | **Completed** | Added `SeededStringOperationPropertyTest` with fixed seed, `@Timeout(15)`, 500 bounded iterations each for `string.sub`, `string.byte`, and `string.rep` checked against Java-computed bytes/values, plus explicit oversized-count `LuaError` regressions for `2^62` counts and the `2^31`-byte boundary. |
| Documentation and tracker | **Completed** | README documents the new seeded suite and re-enabled spec coverage; `FuzziKB/Agent/SKILL_CANDIDATES.md` records this batch's recurring patterns and counts. |

### Verification

- `./gradlew clean build --no-daemon --console=plain`: **806 tests, 0 failures, 0 errors, 43 expected LuaSpec pending skips**; Checker Framework (`checkerDoubles` + `checkerNonNull`), JaCoCo floor (**96.4% line / 83.3% branch**), `verifyInstrumentedClasses` (**195 classes: 172 source, 23 generated; Java 61**), `verifyBuildToolDescriptors` (**172 classes, 14 builtin methods** plus negative method/class drift checks), and Javadoc/Javadoc jar all pass.
- New focused tests: `SeededStringOperationPropertyTest` (4 tests, ~0.02 s); re-enabled string/table spec tests pass in `LuaSpecTest` and `CompareTest`.
- `./gradlew javadoc --rerun-tasks --no-daemon --console=plain`: succeeds with 0 warnings/errors.
- `git diff --check` clean; no new dependencies or lockfile changes.

### Deferred items / deliberate residuals

- Public exported API cleanup remains untouched (`DebugHook.TAILRETURN`, `ValueFactory.varargsOf(LuaValue)`, `LuaState.reportInternalError(Throwable)`, `FormatDesc.ofUnsafe`).
- Larger roadmap items remain deferred (persistence, memory accounting/sandbox budgets, broader Lua conformance, source maps, optional Java 8 artifact, broader monolith/API refactors), along with the intentional duplicate Lua 5.1 fixture set, diagnostic-only differential conformance, manual compile-only consumer integration, and lack of CI benchmark timing gates.
- Upstream issue #91 remains deferred because changing `ipairs` error behavior would alter observable Lua 5.2/PUC-style snapshots; #31 remains cross-cutting.
