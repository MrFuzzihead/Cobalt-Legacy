# Lua 5.3 assertion fixtures

These fixtures are selected scripts from the official Lua 5.3 test suite, as
imported on the local branch `upstream/feature/lua-tests` at commit
`92d81fa` ("Import Lua 5.3 tests"). That commit originally placed the suite
under `src/test/resources/lua5.3/`.

## Provenance and license

The original scripts carry `$Id` headers from the Lua 5.3 test suite and refer
to the copyright notice in `all.lua`. The Lua test suite is Copyright (C)
1994-2016 Lua.org, PUC-Rio and is distributed under the MIT license; the
upstream `all.lua` (not copied into this fixture directory) contains the test
suite's license notice, and this repository's root `LICENSE` file contains the
project license. The scripts are unmodified except where noted below.

## Included fixtures

| Fixture | Status | Notes |
| --- | --- | --- |
| `db.lua` | Existing | Already present before this port; adapted to Cobalt's debug implementation. |
| `nextvar.lua` | Existing | Already present before this port; adapted to Cobalt's table behavior. |
| `tpack.lua` | Existing | Already present before this port; adjusted to Cobalt's 32-bit integer packing support. |
| `vararg.lua` | Ported | Copied unmodified from `upstream/feature/lua-tests` commit `92d81fa`. |

`AssertTests.lua53` discovers these fixtures, enables the Lua 5.3 bytecode
format and Cobalt's Lua 5.3 backports (`Bit32Lib` and `Utf8Lib`), and runs
each script in a `@TempDir` working directory. No additional test harness
globals are required by the selected fixtures.

## Considered but excluded

The remaining scripts from `src/test/resources/lua5.3/` at commit `92d81fa`
were evaluated against the current runtime and excluded:

| Fixture | Reason |
| --- | --- |
| `all.lua` | Top-level suite driver; depends on the full suite and C test harness. |
| `api.lua` | Requires the C API test harness. |
| `attrib.lua` | Requires `mkdir`, the C loader/package layout, and Lua 5.3 integer features (`math.maxinteger`, floor division). |
| `big.lua` | Requires the standalone interpreter/C harness and large-memory behavior. |
| `bitwise.lua` | Requires Lua 5.3 bitwise operators, not supported by Cobalt. |
| `calls.lua` | Asserts 5.3 `print`/`tostring` error-message behavior not implemented by Cobalt. |
| `closure.lua` | Asserts closure identity in numeric `for` loops that differs in Cobalt's compiler. |
| `code.lua` | Contains Lua 5.3 floor-division and bitwise syntax. |
| `constructs.lua` | Contains Lua 5.3 floor-division and bitwise syntax. |
| `coroutine.lua` | Contains Lua 5.3 floor-division and bitwise syntax and C test harness hooks. |
| `errors.lua` | Expects Lua 5.3 bitwise-operator error messages and exact syntax diagnostics. |
| `events.lua` | Contains Lua 5.3 floor-division and bitwise syntax. |
| `files.lua` | Requires the standalone interpreter and C test harness filesystem setup. |
| `gc.lua` | Requires GC control/C test harness assumptions beyond Cobalt's API. |
| `goto.lua` | Exercises parser label rules that Cobalt currently rejects differently. |
| `literals.lua` | Requires lexer features such as Lua 5.2+ `\z` escapes not supported by Cobalt. |
| `locals.lua` | Exercises Lua 5.3 integer overflow/limits behavior in generated chunks. |
| `main.lua` | Tests standalone interpreter command-line flags. |
| `math.lua` | Contains Lua 5.3 bitwise and integer-division syntax and `math.maxinteger` assumptions. |
| `pm.lua` | Asserts Lua 5.3.3 empty-match pattern substitution semantics not implemented by Cobalt. |
| `sort.lua` | Contains Lua 5.3 bitwise syntax. |
| `strings.lua` | Contains Lua 5.3 bitwise and floor-division syntax. |
| `utf8.lua` | Asserts Lua 5.3 `utf8.offset` error text and behavior that differs in Cobalt. |
| `verybig.lua` | Requires the standalone interpreter/C harness and large-memory behavior. |

## Differential conformance

`scripts/differential-conformance.sh` runs the `spec/_run.lua` suite and the
`compare` fixtures against system Lua 5.2/5.3/5.4 interpreters when available.
It is diagnostic and non-blocking; differences from any Lua version are not a
merge gate.
