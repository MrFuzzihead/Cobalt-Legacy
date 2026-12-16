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
package org.squiddev.cobalt;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Utilities for discovering test fixtures from the test resource roots.
 */
public final class TestResources {
	private TestResources() {
	}

	/**
	 * Discovers fixture names in a classpath resource directory.
	 *
	 * @param root       The resource directory, such as {@code /assert/table/}.
	 * @param extension  The fixture extension, including the leading dot.
	 * @param exclusions Fixture names which are intentionally skipped.
	 * @return Sorted fixture names without the extension.
	 */
	public static List<String> discover(String root, String extension, Set<String> exclusions) {
		Path dir = resolveResourceDirectory(root);
		List<String> all = listStems(dir, extension);

		for (String exclusion : exclusions) {
			if (!all.contains(exclusion)) {
				throw new IllegalStateException("Excluded fixture " + exclusion + " was not found in " + root);
			}
		}

		List<String> discovered = new ArrayList<>(all);
		discovered.removeAll(exclusions);
		if (discovered.isEmpty()) {
			throw new IllegalStateException("No fixtures discovered in " + root);
		}
		Collections.sort(discovered);
		return List.copyOf(discovered);
	}

	/**
	 * Discovers fixtures which have a matching companion fixture (for example, {@code .lua} and {@code .out}).
	 *
	 * @param root               The resource directory, such as {@code /compare/}.
	 * @param extension          The fixture extension, including the leading dot.
	 * @param companionExtension The companion extension, including the leading dot.
	 * @param exclusions         Fixture names which are intentionally skipped.
	 * @return Sorted fixture names without the extension.
	 */
	public static List<String> discoverPaired(String root, String extension, String companionExtension, Set<String> exclusions) {
		Path dir = resolveResourceDirectory(root);
		List<String> all = listStems(dir, extension);
		Set<String> companions = new LinkedHashSet<>(listStems(dir, companionExtension));

		for (String exclusion : exclusions) {
			if (!all.contains(exclusion)) {
				throw new IllegalStateException("Excluded fixture " + exclusion + " was not found in " + root);
			}
		}

		for (String name : all) {
			if (!exclusions.contains(name) && !companions.contains(name)) {
				throw new IllegalStateException("Fixture " + name + " is missing companion " + companionExtension + " in " + root);
			}
		}
		for (String companion : companions) {
			if (!all.contains(companion)) {
				throw new IllegalStateException("Orphan companion " + companion + companionExtension + " in " + root);
			}
		}

		List<String> discovered = new ArrayList<>(all);
		discovered.removeAll(exclusions);
		if (discovered.isEmpty()) {
			throw new IllegalStateException("No fixtures discovered in " + root);
		}
		Collections.sort(discovered);
		return List.copyOf(discovered);
	}

	/**
	 * Returns whether in-place snapshot updates were explicitly requested with the Gradle property
	 * {@code -Pcobalt.update=true} (forwarded to the test JVM as the {@code cobalt.update} system property).
	 */
	public static boolean isUpdateRequested() {
		return Boolean.getBoolean("cobalt.update");
	}

	/**
	 * Resolves a file under the source test resource tree. This is only used for explicit snapshot updates.
	 */
	public static Path sourceResource(String root, String name) {
		String relativeRoot = root.startsWith("/") ? root.substring(1) : root;
		Path sourceRoot = Path.of("src", "test", "resources").toAbsolutePath().normalize();
		Path target = sourceRoot.resolve(relativeRoot).resolve(name).normalize();
		if (!target.startsWith(sourceRoot)) {
			throw new IllegalArgumentException("Resource path escapes source test resources: " + root + name);
		}
		return target;
	}

	private static List<String> listStems(Path dir, String extension) {
		try (Stream<Path> files = Files.list(dir)) {
			List<String> names = new ArrayList<>();
			files.filter(Files::isRegularFile)
				.map(path -> path.getFileName().toString())
				.filter(name -> name.endsWith(extension))
				.map(name -> name.substring(0, name.length() - extension.length()))
				.sorted()
				.forEach(names::add);
			return names;
		} catch (IOException e) {
			throw new IllegalStateException("Failed to list fixtures in " + dir, e);
		}
	}

	private static Path resolveResourceDirectory(String root) {
		URL url = TestResources.class.getResource(root);
		if (url != null && "file".equals(url.getProtocol())) {
			try {
				Path dir = Paths.get(url.toURI());
				if (Files.isDirectory(dir)) return dir;
			} catch (URISyntaxException | IllegalArgumentException e) {
				throw new IllegalStateException("Failed to resolve test resource root " + root, e);
			}
		}

		String relativeRoot = root.startsWith("/") ? root.substring(1) : root;
		Path fallback = Path.of("src", "test", "resources").resolve(relativeRoot);
		if (Files.isDirectory(fallback)) return fallback;
		throw new IllegalStateException("Test resource directory not found: " + root);
	}
}
