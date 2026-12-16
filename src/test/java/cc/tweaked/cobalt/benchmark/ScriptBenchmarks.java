/*
 * The MIT License (MIT)
 *
 * Original Source: Copyright (c) 2009-2011 Luaj.org. All rights reserved.
 * Modifications: Copyright (c) 2015-2020 SquidDev
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.Constants;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.lib.system.ResourceLoader;
import org.squiddev.cobalt.lib.system.SystemLibraries;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * Runs the representative Lua scripts from {@code src/test/resources/perf} in a standard environment.
 * <p>
 * Streams are closed after loading, output is discarded, and no temporary working directory or default timezone
 * mutation is involved.
 */
@State(Scope.Thread)
public class ScriptBenchmarks {
	private static final PrintStream NULL_OUT = new PrintStream(OutputStream.nullOutputStream());

	private LuaState state;
	private LuaClosure binarytrees;
	private LuaClosure fannkuch;
	private LuaClosure nbody;
	private LuaClosure nsieve;
	private LuaClosure primes;

	@Setup
	public void setup() throws LuaError, CompileException {
		state = LuaState.builder().build();
		SystemLibraries.standardGlobals(
			Path.of("").toAbsolutePath(), state, ResourceLoader.FILES,
			InputStream.nullInputStream(), NULL_OUT
		);
		binarytrees = load("binarytrees");
		fannkuch = load("fannkuch");
		nbody = load("nbody");
		nsieve = load("nsieve");
		primes = load("primes");
	}

	@TearDown
	public void tearDown() {
		if (state != null) SystemLibraries.closeFiles(state);
	}

	private LuaClosure load(String name) throws LuaError, CompileException {
		String resource = "/perf/" + name + ".lua";
		try (InputStream stream = ScriptBenchmarks.class.getResourceAsStream(resource)) {
			if (stream == null) throw new IllegalStateException("Missing benchmark script " + resource);
			return org.squiddev.cobalt.compiler.LoadState.load(state, stream, "@" + name + ".lua", state.globals());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private Varargs run(LuaClosure script, Varargs args) throws LuaError {
		return LuaThread.runMain(state, script, args);
	}

	@Benchmark
	public Varargs binarytrees(Blackhole bh) throws LuaError {
		Varargs result = run(binarytrees, ValueFactory.valueOf(10));
		bh.consume(result);
		return result;
	}

	@Benchmark
	public Varargs fannkuch(Blackhole bh) throws LuaError {
		Varargs result = run(fannkuch, ValueFactory.valueOf(8));
		bh.consume(result);
		return result;
	}

	@Benchmark
	public Varargs nbody(Blackhole bh) throws LuaError {
		Varargs result = run(nbody, ValueFactory.valueOf(50_000));
		bh.consume(result);
		return result;
	}

	@Benchmark
	public Varargs nsieve(Blackhole bh) throws LuaError {
		Varargs result = run(nsieve, ValueFactory.valueOf(8));
		bh.consume(result);
		return result;
	}

	@Benchmark
	public Varargs primes(Blackhole bh) throws LuaError {
		Varargs result = run(primes, Constants.NONE);
		bh.consume(result);
		return result;
	}
}
