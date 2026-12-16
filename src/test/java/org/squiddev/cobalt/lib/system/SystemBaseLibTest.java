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
package org.squiddev.cobalt.lib.system;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.Constants;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SystemBaseLibTest {
	private static final class TrackingInputStream extends ByteArrayInputStream {
		boolean closed;

		TrackingInputStream(String contents) {
			super(contents.getBytes(StandardCharsets.UTF_8));
		}

		@Override
		public void close() throws IOException {
			closed = true;
			super.close();
		}
	}

	private static final class Fixture {
		final LuaState state = new LuaState();
		final Map<String, String> files = new HashMap<>();
		final List<String> requested = new ArrayList<>();
		final Map<String, TrackingInputStream> streams = new HashMap<>();
		final ByteArrayOutputStream output = new ByteArrayOutputStream();
		final PrintStream stdout = new PrintStream(output, true, StandardCharsets.UTF_8);
		final TrackingInputStream stdin;
		final ResourceLoader loader = filename -> {
			requested.add(filename);
			String contents = files.get(filename);
			if (contents == null) return null;
			TrackingInputStream stream = new TrackingInputStream(contents);
			streams.put(filename, stream);
			return stream;
		};

		Fixture() throws LuaError {
			this("");
		}

		Fixture(String stdinContents) throws LuaError {
			stdin = new TrackingInputStream(stdinContents);
			CoreLibraries.standardGlobals(state);
			new SystemBaseLib(loader, stdin, stdout).add(state);
		}

		Varargs run(String source) throws CompileException, LuaError {
			return LuaThread.runMain(
				state,
				LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=system-test", state.globals())
			);
		}
	}

	@Test
	public void loadfileCompilesRunsAndClosesStream() throws Exception {
		Fixture fixture = new Fixture();
		fixture.files.put("ok.lua", "return 1 + 2");

		Varargs result = fixture.run("""
			local chunk, err = loadfile("ok.lua")
			assert(err == nil)
			return chunk()
			""");

		assertEquals(3, result.first().checkInteger());
		assertEquals(List.of("ok.lua"), fixture.requested);
		TrackingInputStream stream = fixture.streams.get("ok.lua");
		assertNotNull(stream);
		assertTrue(stream.closed, "stream must be closed after successful load");
	}

	@Test
	public void loadfileMissingReturnsNilAndError() throws Exception {
		Fixture fixture = new Fixture();

		Varargs result = fixture.run("""
			local chunk, err = loadfile("missing.lua")
			return chunk, err
			""");

		assertTrue(result.arg(1).isNil());
		assertTrue(result.arg(2).checkString().contains("cannot open missing.lua"));
		assertEquals(List.of("missing.lua"), fixture.requested);
	}

	@Test
	public void loadfileCompileErrorReturnsNilAndClosesStream() throws Exception {
		Fixture fixture = new Fixture();
		fixture.files.put("bad.lua", "return )");

		Varargs result = fixture.run("""
			local chunk, err = loadfile("bad.lua")
			return chunk, err
			""");

		assertTrue(result.arg(1).isNil());
		String message = result.arg(2).checkString();
		assertTrue(message.contains("bad.lua"), "compile error should mention chunk name: " + message);
		TrackingInputStream stream = fixture.streams.get("bad.lua");
		assertNotNull(stream);
		assertTrue(stream.closed, "stream must be closed after failed load");
	}

	@Test
	public void loadfileStdinUsesConfiguredInputStream() throws Exception {
		Fixture fixture = new Fixture("return 7");

		Varargs result = fixture.run("""
			local chunk, err = loadfile()
			assert(err == nil)
			return chunk()
			""");

		assertEquals(7, result.first().checkInteger());
		assertTrue(fixture.requested.isEmpty(), "stdin loadfile must not hit the resource loader");
		assertFalse(fixture.stdin.closed, "stdin must remain open");
	}

	@Test
	public void dofileSuccessAndErrorsPropagate() throws Exception {
		Fixture fixture = new Fixture();
		fixture.files.put("do.lua", "return 1, 'two'");
		fixture.files.put("boom.lua", "error('boom')");

		Varargs result = fixture.run("return dofile('do.lua')");
		assertEquals(2, result.count());
		assertEquals(1, result.arg(1).checkInteger());
		assertEquals("two", result.arg(2).checkString());
		assertTrue(fixture.streams.get("do.lua").closed);

		LuaError scriptError = assertThrows(LuaError.class, () -> fixture.run("return dofile('boom.lua')"));
		assertTrue(scriptError.getMessage().contains("boom"));
		assertTrue(fixture.streams.get("boom.lua").closed);

		LuaError missing = assertThrows(LuaError.class, () -> fixture.run("return dofile('missing.lua')"));
		assertTrue(missing.getMessage().contains("cannot open missing.lua"));
	}

	@Test
	public void dofileStdinUsesConfiguredInputStream() throws Exception {
		Fixture fixture = new Fixture("return 'from stdin'");

		Varargs result = fixture.run("return dofile()");

		assertEquals("from stdin", result.first().checkString());
		assertTrue(fixture.requested.isEmpty());
	}

	@Test
	public void collectgarbageOptionsAndPrintUseCapturedOutput() throws Exception {
		Fixture fixture = new Fixture();

		Varargs result = fixture.run("""
			local collected = collectgarbage()
			local count = collectgarbage("count")
			local step = collectgarbage("step")
			return collected, count, step
			""");
		assertEquals(0, result.arg(1).checkInteger());
		assertTrue(result.arg(2).checkDouble() > 0);
		assertTrue(result.arg(3).toBoolean());

		LuaError invalid = assertThrows(LuaError.class, () -> fixture.run("return collectgarbage('invalid')"));
		assertTrue(invalid.getMessage().contains("invalid option"));

		fixture.run("print('hello', 42); print('cut\\0tail')");
		fixture.stdout.flush();
		assertEquals("hello\t42\ncut\n", fixture.output.toString(StandardCharsets.UTF_8).replace("\r\n", "\n"));
	}

	@Test
	public void resourceLoaderMissingDoesNotFallBackToFilesystem() throws Exception {
		Fixture fixture = new Fixture();
		fixture.files.put("memory-only.lua", "return 'memory'");

		Varargs result = fixture.run("return loadfile('memory-only.lua')()");
		assertEquals("memory", result.first().checkString());

		Varargs missing = fixture.run("local chunk, err = loadfile('README.md'); return chunk, err");
		assertTrue(missing.arg(1).isNil());
		assertTrue(missing.arg(2).checkString().contains("cannot open README.md"));
		assertEquals(List.of("memory-only.lua", "README.md"), fixture.requested);
	}
}
