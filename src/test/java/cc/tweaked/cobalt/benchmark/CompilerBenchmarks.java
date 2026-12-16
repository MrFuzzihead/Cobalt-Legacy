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
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.compiler.LuaC;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * Compiler benchmarks using fixed generated chunks with identifier-, string-, number-, and comment-heavy source.
 */
@State(Scope.Thread)
public class CompilerBenchmarks {
	private LuaState state;
	private byte[] identifierHeavy;
	private byte[] stringHeavy;
	private byte[] numberHeavy;
	private byte[] commentHeavy;

	@Setup
	public void setup() {
		state = new LuaState();

		StringBuilder identifiers = new StringBuilder();
		for (int i = 0; i < 400; i++) {
			identifiers.append("identifier_").append(i).append(" = identifier_").append(i + 1)
				.append(" + identifier_").append(i + 2).append('\n');
		}
		identifierHeavy = identifiers.toString().getBytes(StandardCharsets.UTF_8);

		StringBuilder strings = new StringBuilder("return {\n");
		for (int i = 0; i < 200; i++) {
			strings.append("\"string_literal_value_").append(i).append("\",\n");
		}
		strings.append("}\n");
		stringHeavy = strings.toString().getBytes(StandardCharsets.UTF_8);

		StringBuilder numbers = new StringBuilder("return {\n");
		for (int i = 0; i < 200; i++) {
			switch (i % 5) {
				case 0 -> numbers.append(i).append(",\n");
				case 1 -> numbers.append(i).append(".125,\n");
				case 2 -> numbers.append("1.").append(i).append("e-10,\n");
				case 3 -> numbers.append("0x").append(Integer.toHexString(0x1000 + i)).append(",\n");
				default -> numbers.append("-").append(i * 1000 + 7).append(",\n");
			}
		}
		numbers.append("}\n");
		numberHeavy = numbers.toString().getBytes(StandardCharsets.UTF_8);

		StringBuilder comments = new StringBuilder();
		for (int i = 0; i < 200; i++) {
			comments.append("--[[ block comment line ").append(i).append(" with some text for the lexer ]]\n");
			comments.append("local v = ").append(i).append(" -- trailing comment ").append(i).append('\n');
			comments.append("v = v + 1\n");
		}
		comments.append("return v\n");
		commentHeavy = comments.toString().getBytes(StandardCharsets.UTF_8);
	}

	private void compile(byte[] source, Blackhole bh) throws Exception {
		bh.consume(LuaC.compile(state, new ByteArrayInputStream(source), "=benchmark-generator"));
	}

	@Benchmark
	public void identifierHeavy(Blackhole bh) throws Exception {
		compile(identifierHeavy, bh);
	}

	@Benchmark
	public void stringHeavy(Blackhole bh) throws Exception {
		compile(stringHeavy, bh);
	}

	@Benchmark
	public void numberHeavy(Blackhole bh) throws Exception {
		compile(numberHeavy, bh);
	}

	@Benchmark
	public void commentHeavy(Blackhole bh) throws Exception {
		compile(commentHeavy, bh);
	}
}
