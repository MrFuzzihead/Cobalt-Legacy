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

import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.options.ChainedOptionsBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Shared option handling for the fast and full benchmark runners.
 * <p>
 * Supported system properties:
 * <ul>
 *     <li>{@code benchmark.filter}: comma-separated benchmark names/prefixes, or raw regexes when containing regex
 *     metacharacters. Defaults to the whole {@code cc.tweaked.cobalt.benchmark} package.</li>
 *     <li>{@code benchmark.result}: result JSON path. Defaults to a file under
 *     {@code build/reports/benchmarks/}.</li>
 *     <li>{@code benchmark.prof}: optional comma-separated JMH profiler names (for example {@code gc}).</li>
 * </ul>
 */
final class BenchmarkOptions {
	private static final String DEFAULT_INCLUDE = "cc.tweaked.cobalt.benchmark.*";

	private BenchmarkOptions() {
	}

	static ChainedOptionsBuilder configure(ChainedOptionsBuilder opts, String defaultResultFile) {
		applyFilter(opts);
		applyResult(opts, defaultResultFile);
		applyProfilers(opts);
		return opts;
	}

	private static void applyFilter(ChainedOptionsBuilder opts) {
		String filter = System.getProperty("benchmark.filter", "").trim();
		if (filter.isEmpty()) {
			opts.include(DEFAULT_INCLUDE);
			return;
		}

		boolean any = false;
		for (String raw : filter.split(",")) {
			String token = raw.trim();
			if (token.isEmpty()) continue;
			any = true;
			// Treat plain class/method fragments as substring filters. Patterns with explicit regex syntax are kept
			// intact so users can still select with anchors or character classes.
			if (isRegex(token)) {
				opts.include(token);
			} else {
				opts.include(".*" + token + ".*");
			}
		}
		if (!any) opts.include(DEFAULT_INCLUDE);
	}

	private static boolean isRegex(String token) {
		if (token.startsWith("^")) return true;
		for (int i = 0; i < token.length(); i++) {
			char c = token.charAt(i);
			if (c == '*' || c == '+' || c == '?' || c == '[' || c == ']' || c == '(' || c == ')' || c == '{' || c == '}'
				|| c == '|' || c == '\\' || c == '$') {
				return true;
			}
		}
		return false;
	}

	private static void applyResult(ChainedOptionsBuilder opts, String defaultResultFile) {
		String configured = System.getProperty("benchmark.result", "").trim();
		Path result = configured.isEmpty()
			? Path.of("build", "reports", "benchmarks", defaultResultFile)
			: Path.of(configured);

		Path parent = result.toAbsolutePath().getParent();
		if (parent != null) {
			try {
				Files.createDirectories(parent);
			} catch (IOException e) {
				throw new UncheckedIOException("Failed to create benchmark result directory " + parent, e);
			}
		}

		opts.result(result.toString());
		opts.resultFormat(ResultFormatType.JSON);
	}

	private static void applyProfilers(ChainedOptionsBuilder opts) {
		String prof = System.getProperty("benchmark.prof", "").trim();
		if (prof.isEmpty()) return;
		for (String raw : prof.split(",")) {
			String token = raw.trim();
			if (!token.isEmpty()) opts.addProfiler(token);
		}
	}
}
