/**
 * System-facing Lua helpers that interact with the host process and stream I/O.
 * <p>
 * {@link org.squiddev.cobalt.lib.system.SystemBaseLib} adds globals such as {@code print}, {@code loadfile}, and
 * {@code dofile} using a {@link org.squiddev.cobalt.lib.system.ResourceLoader}. These are not included by
 * {@link org.squiddev.cobalt.lib.CoreLibraries} and are generally unsuitable for sandboxed environments.
 */
package org.squiddev.cobalt.lib.system;
