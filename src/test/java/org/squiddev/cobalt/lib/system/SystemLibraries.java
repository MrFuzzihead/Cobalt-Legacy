package org.squiddev.cobalt.lib.system;

import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.lib.CoreLibraries;
import org.squiddev.cobalt.lib.DebugLib;

import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class SystemLibraries {
	private static final Map<LuaState, IoLib> IO_LIBRARIES = Collections.synchronizedMap(new WeakHashMap<>());

	private SystemLibraries() {
	}

	public static void closeFiles(LuaState state) {
		IoLib io = IO_LIBRARIES.remove(state);
		if (io != null) io.closeFiles();
	}

	/**
	 * Create a standard set of globals.
	 *
	 * @param state The current lua state
	 */
	public static void standardGlobals(LuaState state) throws LuaError {
		standardGlobals(state, ResourceLoader.FILES, System.in, System.out);
	}

	/**
	 * Create a standard set of globals.
	 *
	 * @param state The current lua state
	 */
	public static void standardGlobals(LuaState state, ResourceLoader resources, InputStream stdin, PrintStream stdout) throws LuaError {
		standardGlobals(Path.of("").toAbsolutePath(), state, resources, stdin, stdout);
	}

	/**
	 * Create a standard set of globals with relative filesystem accesses resolved against a working directory.
	 *
	 * @param state The current lua state
	 */
	public static void standardGlobals(Path workDir, LuaState state, ResourceLoader resources, InputStream stdin, PrintStream stdout) throws LuaError {
		CoreLibraries.standardGlobals(state);
		new SystemBaseLib(resources, stdin, stdout).add(state);
		new PackageLib(resources).add(state);
		IoLib io = new IoLib(workDir, stdin, stdout);
		io.add(state);
		IO_LIBRARIES.put(state, io);
		new OsLib(workDir).add(state);
	}

	/**
	 * Create a standard set of globals.
	 *
	 * @param state The current lua state
	 */
	public static void debugGlobals(LuaState state) throws LuaError {
		debugGlobals(state, ResourceLoader.FILES, System.in, System.out);
	}

	/**
	 * Create standard globals including the {@link DebugLib} library.
	 *
	 * @param state The current lua state
	 * @see DebugLib
	 */
	public static void debugGlobals(LuaState state, ResourceLoader loader, InputStream stdin, PrintStream stdout) throws LuaError {
		debugGlobals(state, loader, stdin, stdout, Path.of("").toAbsolutePath());
	}

	/**
	 * Create standard globals including the {@link DebugLib} library with relative filesystem accesses resolved against
	 * a working directory.
	 */
	public static void debugGlobals(LuaState state, ResourceLoader loader, InputStream stdin, PrintStream stdout, Path workDir) throws LuaError {
		standardGlobals(workDir, state, loader, stdin, stdout);
		DebugLib.add(state);
	}
}
