# Cobalt-Legacy

Cobalt-Legacy is a fork of [Cobalt], the Lua implementation used by CC: Tweaked, maintained for use by
[Computercraft-Legacy] (CC-Legacy) in Minecraft 1.7.10. Cobalt itself is based on [LuaJ 2.0] and has diverged
significantly over the years.

The fork keeps the existing Cobalt runtime APIs and focuses on runtime hardening, reproducible builds, and
consumable release metadata. It is not a general-purpose replacement for LuaJ or a stable standalone Lua API;
see [Limitations and compatibility](#limitations-and-compatibility).

## Features

Cobalt is a mostly compliant implementation of Lua 5.2 with several additional features:

- Backwards compatibility with Lua 5.1 (`getfenv`/`setfenv`, `goto` as an identifier).
- Backports of much of the Lua 5.3 and 5.4 standard library.
- Yielding anywhere within a Lua program, including debug hooks and native functions.
- Support for cooperative interruption and resuming the VM at arbitrary points.
- Efficient string concatenation using ropes.

## Requirements

- **Java 17** is required to build and run Cobalt. The build uses a Java 17 toolchain and produces Java 17 class files
  (class file major version 61), including `module-info.class`.
- Consumers that need Java 8 bytecode must downgrade the classes themselves. CC-Legacy shadows and relocates Cobalt
  and runs it through JvmDowngrader; Cobalt itself remains a Java 17 artifact.
- There are **no runtime dependencies**. Checker Framework `checker-qual` is compile-only (`compileOnly` and a
  `requires static transitive` module dependency).
- The Gradle wrapper is Gradle 9.5.1, which also requires a JDK 17 or newer launcher.

## Building and testing

Use the wrapper from the repository root:

```bash
./gradlew clean build --no-daemon
./gradlew test --no-daemon
./gradlew assemble --no-daemon
./gradlew javadoc --no-daemon
./gradlew verifyBuildToolDescriptors --no-daemon
```

`clean build` is the full verification path. It compiles the sources, verifies the build-tools instrumentation
descriptors and subclass relations (`verifyBuildToolDescriptors`), runs the bytecode instrumentation task
(`compileJava` -> `instrumentJava`), runs the test suite, runs Checker Framework (doubles and nullness), generates the
JaCoCo coverage report and enforces coverage floors, and verifies that instrumented classes were produced for Java 17
without dropping source classes. `assemble` builds the main, sources, and Javadoc jars.

The instrumentation step is required: plain `compileJava` output in `build/classes/uninstrumentedJava/main` is
**not** the runtime artifact. Do not skip `instrumentJava` when packaging classes.

### Testing, fuzzing, and conformance

The normal `test` task runs the JUnit Java tests, the Lua `spec/` suite, selected upstream Lua 5.1 and Lua 5.3
assertion suites, golden compare/bytecode fixtures, coroutine tests, and deterministic seeded property tests:

- `SeededNumericRoundTripPropertyTest` checks seeded finite double bit patterns through formatting,
  parsing, and Lua `tonumber` round trips, plus special-value canonical strings.
- `SeededExpressionPropertyTest` generates bounded Lua arithmetic/boolean programs and compares deterministic
  execution against Java-evaluated expected values.
- `SeededBytecodeMutationPropertyTest` mutates/truncates a valid binary chunk with fixed seeds and requires every
  mutant to either load or fail with a Lua compile error, never an unchecked Java exception.
- `SeededFormatPropertyTest` fuzzes valid and malformed `string.format` specifications with mixed primitive
  arguments and requires either a string result or a Lua error.
- `SeededPatternPropertyTest` fuzzes generated Lua patterns, subjects, and replacements across `find`, `match`,
  `gmatch`, and `gsub`, including malformed patterns and replacement escapes.
- `SeededStringPackPropertyTest` round-trips generated valid `string.pack`/`string.unpack` formats, checks
  `string.packsize`, and fuzzes malformed formats for Lua-error-only failures.
- `SeededParserPropertyTest` mutates valid Lua snippets and random byte input, requiring `LuaC.compile` to either
  return a valid prototype or throw a compile/Lua error without unchecked exceptions.
- `SeededUtf8PropertyTest` fuzzes UTF-8 decoding/encoding, offsets, iterators, and valid code point round trips.
- `SeededTonumberPropertyTest` checks generated valid base-2..36 numbers against Java expectations and fuzzes malformed
  base inputs and invalid bases.
- `SeededTablePropertyTest` fuzzes `table.insert`, `remove`, `move`, `sort`, and `concat` with bounded tables.
- `SeededStringOperationPropertyTest` checks generated `string.sub`, `string.byte`, and `string.rep` results against
  Java-computed expectations and covers oversized `string.rep` counts.
- `OverflowHardeningTest` and `BufferTest` cover length/numeric-option overflow guards for `Buffer.ensure`,
  `table.concat`, `string.gsub`, `string.unpack`, and `string.pack` format sizes without allocating multi-GB strings.
- The Lua spec suites also cover oversized `string.rep` counts, `table.concat` integer-boundary ranges, and the
  PUC-compatible `invalid value (...) at index ... in table for 'concat'` error.
- `CompilerUnitTests` exercises all 24 Lua 5.1 golden bytecode fixtures, including the regenerated `verybig` fixture,
  with round-trip checks.
- `CharPropertiesTest` verifies the lexer and number/pattern whitespace predicates plus number-parser trimming over
  every byte value.

Selected Lua 5.3 fixtures are documented with their upstream provenance and exclusion rationale in
[`src/test/resources/assert/lua5.3/README.md`](src/test/resources/assert/lua5.3/README.md).

A diagnostic differential conformance run is available manually via `.github/workflows/conformance.yml` or locally:

```bash
bash scripts/differential-conformance.sh
# or select interpreters explicitly:
LUA_BINARIES="lua5.2 lua5.3 lua5.4" bash scripts/differential-conformance.sh
```

It runs `spec/_run.lua` and the compare fixtures against available system Lua interpreters, writing logs and unified
diffs under `build/conformance/`. It is intentionally non-blocking/diagnostic: missing interpreters are skipped,
version differences are expected, and the script always exits zero rather than acting as a merge gate.

Other optional manual workflows:

- `.github/workflows/benchmarks.yml` runs a fast/full benchmark suite and uploads JMH JSON results.
- `.github/workflows/consumer-integration.yml` publishes a local Cobalt snapshot and uses
  `scripts/consumer-integration.sh` to compile Computercraft-Legacy main/test sources against it. It catches
  API/classpath breaks only (not a full consumer test/shading run) and restores the consumer checkout on exit.

The `javadoc` task builds with no warnings.

### Version selection

The project version is derived from Git history (following GTNH's Git-versioning approach) rather than stored in a
`VERSION` file. Leading `v` prefixes on version tags are stripped so a tag such as `v0.10.0` produces the clean
artifact version `0.10.0`.

Resolution order:

1. The `VERSION` environment variable, if set and non-blank (used by JitPack/tag overrides; a leading `v` before a
   digit is stripped).
2. The `-PcobaltVersion` Gradle property, if set and non-blank (also strips a leading `v` before a digit).
3. `git describe --tags --always --first-parent --long --abbrev=10 HEAD`:
   - exact clean tag `v0.10.0` -> `0.10.0`;
   - commits after a tag on branch `main` -> `0.10.0-main.<distance>+<hash>`;
   - dirty working tree -> `-dirty` suffix;
   - dirty exact tag -> `0.10.0-<branch>+<hash>-dirty`;
   - no reachable tags -> `0.0.0-<branch>+<hash>`;
   - if Git is unavailable -> `0.0.0`.

JitPack and GitHub workflows use full-history checkouts (`fetch-depth: 0`) so tags and commit distance are
available.

For example:

```bash
./gradlew assemble --no-daemon                          # version from Git describe
./gradlew assemble -PcobaltVersion=0.10.0 --no-daemon  # explicit clean override
VERSION=v0.10.0 ./gradlew assemble --no-daemon          # leading v stripped
```

## Benchmarks

A repository-local JMH benchmark harness lives in `src/test/java/cc/tweaked/cobalt/benchmark` and is not part of
`test`/`check` or any CI timing gate. It covers call-heavy and numeric loops, `OperationHelper` arithmetic, number
formatting, tables (lookup, churn, metatable caches, `table.move`, `table.sort`), strings and patterns, compiler
inputs, interpreter hook/interrupt overhead, and the representative Lua scripts under `src/test/resources/perf`.

Run the bounded fast suite during development:

```bash
./gradlew benchmarkFast --no-daemon
```

Target a single benchmark class or method with a plain substring filter or regex (comma-separated filters are
supported):

```bash
./gradlew benchmarkFast -PbenchmarkFilter=FibLoop --no-daemon
./gradlew benchmarkFast -PbenchmarkFilter="cc\\.tweaked\\.cobalt\\.benchmark\\.TableSortBenchmarks\\..*" --no-daemon
```

Run the full suite with either command:

```bash
./gradlew benchmark --no-daemon
./gradlew benchmarkFull --no-daemon
```

All three tasks use the Java 17 toolchain and write JSON results under `build/reports/benchmarks/` (`fast.json` and
`full.json` by default). A manual `workflow_dispatch` workflow (`.github/workflows/benchmarks.yml`) can run the
fast/full suite in CI and upload the JSON artifact; benchmarks remain absent from normal push/PR CI and checks.
Optional Gradle properties:

- `-PbenchmarkFilter=...` selects benchmark classes or methods (comma-separated fragments or regex).
- `-PbenchmarkResult=build/reports/benchmarks/custom.json` overrides the JSON result path.
- `-PbenchmarkProf=gc` adds the JMH GC profiler.

Local benchmark numbers are highly sensitive to hardware, JVM warmup, background load, and noise, so treat them as
relative comparisons on the same machine rather than absolute figures. Production performance validation belongs in
ComputerCraft-Legacy rather than in this repository.

See `ANALYSIS.md` section 15 for the retained optimization audit, baseline/post-change measurements, methodology, and
documented residuals.

## Using Cobalt-Legacy in another project

### Via JitPack

The repository contains a `jitpack.yml` that selects OpenJDK 17 and publishes to Maven Local with tests and checks
skipped. Version derivation stays in `build.gradle.kts` (JitPack's `VERSION` environment value is normalized by
stripping a leading `v`), so no explicit `-PcobaltVersion` is passed in `jitpack.yml`:

```bash
./gradlew publishToMavenLocal -x test -x check --no-daemon
```

The verified JitPack coordinate for the `0.10.0` release (a leading `v` on a tag is normalized away) is:

```groovy
repositories {
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    implementation("com.github.MrFuzzihead:Cobalt-Legacy:0.10.0")
}
```

The `0.10.0` tag has been built by JitPack: the JitPack API reports the version as `ok`, the POM is reachable under
`com.github.MrFuzzihead:Cobalt-Legacy`, and Computercraft-Legacy consumes this exact coordinate. The subproject-qualified
`com.github.MrFuzzihead.Cobalt-Legacy:cobalt:<version>` variant is not used. Branches and commit hashes can still be
resolved by JitPack as snapshots, but stable releases should use a verified tag.

### CC-Legacy integration

The sibling Computercraft-Legacy project consumes this fork from JitPack as
`shadowImplementation("com.github.MrFuzzihead:Cobalt-Legacy:0.10.0")`. Its repositories configuration includes only the
`com.github.MrFuzzihead` group from `https://jitpack.io`.

Keep CC-Legacy's shadow relocation and JvmDowngrader configuration: Cobalt's classes are Java 17 bytecode and are
downgraded as part of the shadowed mod jar. Do not expect a direct Java 8 Cobalt artifact.

The JitPack build skips tests and checks (`-x test -x check`) for speed; the full CI/build commands above remain the
verification gate.

### Publishing locally

```bash
./gradlew publishToMavenLocal -x test -x check --no-daemon
```

This publishes the fork's main, sources, and Javadoc artifacts under the local Maven coordinates
`cc.tweaked:cobalt:<version>`, where `<version>` is the clean version derived by the version selection order above (for example `0.10.0` for tag `v0.10.0`). Publishing to the
upstream SquidDev repository (`https://maven.squiddev.cc`) is disabled by default because it requires upstream
credentials. Passing `-PpublishSquidDev` enables that repository for compatibility, but fork releases should use
JitPack or a local/other repository instead.

## Embedding quick start

The public entry points are `LuaState`, `LoadState`, `LuaThread`, `Dispatch`, and the value/varargs types in
`org.squiddev.cobalt`. The default compiler configured on `LuaState.builder()` is
`LoadState::interpretedFunction`; `LoadState.load` compiles or reads a chunk with `LuaC.compile` and then applies
that function factory.

```java
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.interrupt.InterruptAction;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class EmbedExample {
    public static void main(String[] args) {
        LuaState state = LuaState.builder()
            .interruptHandler(() -> InterruptAction.CONTINUE)
            .build();

        try {
            CoreLibraries.standardGlobals(state);
            InputStream source = new ByteArrayInputStream(
                "return 1, 2".getBytes(StandardCharsets.UTF_8)
            );
            LuaClosure chunk = LoadState.load(state, source, "example.lua", state.globals());
            Varargs result = LuaThread.runMain(state, chunk);
            System.out.println(result.arg(1).checkInteger() + ", " + result.arg(2).checkInteger());
        } catch (CompileException | LuaError e) {
            e.printStackTrace();
        }
    }
}
```

Key points:

- `LuaState.builder()` supports `compiler`, `interruptHandler`, `errorReporter`, and `bytecodeFormat` before `build()`.
- `CoreLibraries.standardGlobals(state)` installs the base, table, string, coroutine, math, and UTF-8 libraries.
  `CoreLibraries.debugGlobals(state)` additionally installs the debug library. `Bit32Lib` is separate, and
  `SystemBaseLib` (in `org.squiddev.cobalt.lib.system`) adds host system helpers and is not part of the standard set.
- `LoadState.load(LuaState, InputStream, String, LuaValue)` returns a `LuaClosure` and throws checked
  `CompileException` or `LuaError`. `LuaC.compile(state, stream, name)` returns a `Prototype` if you want to apply a
  custom `LoadState.FunctionFactory` yourself.
- `LuaThread.runMain(state, closure)` (optionally with a `Varargs` argument list) runs the main thread and throws
  checked `LuaError`.
- `LuaError` is a checked exception extending `Exception`. Any Lua operation may throw it; catch or declare it at the
  host boundary.

### Multiple return values

Use `Dispatch.call` when only the first result is needed, or `Dispatch.invoke` to keep all results as a `Varargs`:

```java
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.function.Dispatch;

static Varargs callMathModf(LuaState state, LuaValue modf, LuaValue x)
        throws LuaError, UnwindThrowable {
    return Dispatch.invoke(state, modf, x);
}
```

`Dispatch.invoke(state, function, args)` returns all results; read them with `result.arg(1)`, `result.arg(2)`, and
`result.count()`. Use `ValueFactory.varargsOf(...)` to build argument lists with multiple values. `Dispatch` methods
declare checked `UnwindThrowable` because the called function may yield or suspend; host code should propagate or
handle it, or drive execution through `LuaThread.runMain`.

### Binary chunks

Reading or writing compiled Lua bytecode requires a `BytecodeFormat` on the state:

```java
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.compiler.LuaBytecodeFormat;

LuaState state = LuaState.builder()
    .bytecodeFormat(LuaBytecodeFormat.instance())
    .build();
```

Without a bytecode format, loading a stream that starts with the binary chunk signature fails with a
`CompileException` ("attempt to load a binary chunk").

### Interrupts

Interruption is cooperative. Configure an `InterruptHandler` on the builder and call `state.interrupt()` from another
thread:

```java
LuaState state = LuaState.builder()
    .interruptHandler(() -> InterruptAction.CONTINUE)
    .build();

// From another thread:
state.interrupt();
```

`state.interrupt()` is the cross-thread interrupt entry point and throws `IllegalStateException` if no interrupt
handler was configured. The runtime calls the handler at interrupt checkpoints; `CONTINUE` resumes normally, while
`SUSPEND` suspends execution when the current context allows it. A handler can also throw `LuaError` to terminate the
current Lua execution. This is not a preemptive thread kill and is not a resource quota mechanism.

## Module, jars, and licenses

The module descriptor is:

- Module name: `cc.tweaked.cobalt`
- Exported packages: `org.squiddev.cobalt`, `org.squiddev.cobalt.compiler`, `org.squiddev.cobalt.debug`,
  `org.squiddev.cobalt.function`, `org.squiddev.cobalt.interrupt`, `org.squiddev.cobalt.lib`,
  `org.squiddev.cobalt.lib.system`, and `org.squiddev.cobalt.unwind`.
- `cc.tweaked.cobalt.internal.*` is **not** exported.

Every jar (main, sources, and Javadoc) embeds `META-INF/LICENSE` and `META-INF/LICENSE.doubles`. The POM lists the
fork's GitHub URL, issue tracker, SCM, and the MIT and BSD-3-Clause licenses. The main jar manifest includes
`Implementation-Title` (`Cobalt-Legacy`), `Implementation-Version`, and `Implementation-Vendor`.

Licensing:

- Main project code: MIT, see [LICENSE](LICENSE).
- V8-derived doubles conversion code: BSD-3-Clause, see [LICENSE.doubles](LICENSE.doubles).

## Limitations and compatibility

- **Lua 5.2 focus.** Cobalt is primarily a Lua 5.2 implementation with selected 5.1 compatibility and 5.3/5.4 library
  backports. Do not assume full compatibility with other Lua versions.
- **No API stability promise.** Cobalt-Legacy is developed alongside CC-Legacy and may change according to its needs.
  APIs may change between versions; pin a specific tag or artifact version.
- **Instrumentation is required.** The Gradle build rewrites compiled classes for the suspend/resume and unwind
  contract. Use the published/instrumented jar, not raw `compileJava` classes. Internal types under
  `cc.tweaked.cobalt.internal.*` are runtime/build contracts and are not API for embedders.
- **No built-in general sandbox.** Cobalt does not add memory, instruction, or file-system isolation beyond the
  existing libraries. Choosing which libraries to expose (for example omitting `SystemBaseLib` and `DebugLib`) is the
  embedder's responsibility; `standardGlobals` is not a security boundary.
- **State and thread usage.** Each `LuaState` owns its globals, registry, metatables, and main thread. Use one state
  per execution/thread and do not share states or Lua values across threads without external synchronization; there
  is no general thread-safety or sharing guarantee. Use `state.interrupt()` as the cross-thread interrupt entry point.
- **Java 17 runtime.** Direct consumers need Java 17 or newer (or must downgrade the classes, as CC-Legacy does).
- **Pin a verified release tag.** The `0.10.0` tag is verified on JitPack and used by Computercraft-Legacy. Future
  release tags must be pushed and checked against JitPack before use; snapshots/branch coordinates are less stable.
  Local publishing (`publishToMavenLocal`) remains available for integration testing.

[CC-Legacy]: https://github.com/MrFuzzihead/Computercraft-Legacy "MrFuzzihead/Computercraft-Legacy"
[Cobalt]: https://github.com/cc-tweaked/Cobalt "cc-tweaked/Cobalt"
[LuaJ 2.0]: https://github.com/luaj/luaj "luaj/luaj"
