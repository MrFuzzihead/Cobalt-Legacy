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

import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.interrupt.InterruptHandler;
import org.squiddev.cobalt.lib.CoreLibraries;
import org.squiddev.cobalt.lib.system.ResourceLoader;
import org.squiddev.cobalt.lib.system.SystemLibraries;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * A small helper for compiling and running a fixed Lua benchmark program.
 * <p>
 * Each instance owns its own {@link LuaState}, so benchmark state is never shared between threads. The caller is
 * responsible for calling {@link #close()} during teardown.
 */
final class LuaProgram implements AutoCloseable {
	private static final PrintStream NULL_OUT = new PrintStream(OutputStream.nullOutputStream());

	final LuaState state;
	private final LuaClosure function;
	private final Varargs args;
	private final boolean closeSystemFiles;

	private LuaProgram(LuaState state, LuaClosure function, Varargs args, boolean closeSystemFiles) {
		this.state = state;
		this.function = function;
		this.args = args;
		this.closeSystemFiles = closeSystemFiles;
	}

	static LuaProgram create(String source, LuaValue... args) throws LuaError, CompileException {
		return create(source, null, false, args);
	}

	static LuaProgram create(String source, InterruptHandler handler, LuaValue... args) throws LuaError, CompileException {
		return create(source, handler, false, args);
	}

	static LuaProgram createSystem(String source, LuaValue... args) throws LuaError, CompileException {
		return create(source, null, true, args);
	}

	private static LuaProgram create(String source, InterruptHandler handler, boolean systemLibraries, LuaValue... args) throws LuaError, CompileException {
		LuaState.Builder builder = LuaState.builder();
		if (handler != null) builder.interruptHandler(handler);
		LuaState state = builder.build();
		if (systemLibraries) {
			SystemLibraries.standardGlobals(
				Path.of("").toAbsolutePath(), state, ResourceLoader.FILES,
				InputStream.nullInputStream(), NULL_OUT
			);
		} else {
			CoreLibraries.standardGlobals(state);
		}

		LuaClosure function = load(state, source, "=benchmark");
		return new LuaProgram(state, function, args.length == 0 ? org.squiddev.cobalt.Constants.NONE : ValueFactory.varargsOf(args), systemLibraries);
	}

	static LuaClosure loadScript(LuaState state, String resource) throws LuaError, CompileException {
		try (InputStream stream = LuaProgram.class.getResourceAsStream(resource)) {
			if (stream == null) throw new IllegalStateException("Missing benchmark resource " + resource);
			return LoadState.load(state, stream, "@" + resource, state.globals());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static LuaClosure load(LuaState state, String source, String name) throws CompileException, LuaError {
		return LoadState.load(
			state,
			new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
			name,
			state.globals()
		);
	}

	Varargs run() throws LuaError {
		return LuaThread.runMain(state, function, args);
	}

	@Override
	public void close() {
		if (closeSystemFiles) SystemLibraries.closeFiles(state);
	}
}
