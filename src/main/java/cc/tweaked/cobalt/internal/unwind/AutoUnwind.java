package cc.tweaked.cobalt.internal.unwind;

import org.squiddev.cobalt.unwind.SuspendedTask;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method or type for bytecode instrumentation that converts it into a suspendable function (one that can yield
 * and be resumed).
 * <p>
 * The Gradle {@code instrumentJava} task scans compiled classes for this annotation (and for calls to
 * {@link SuspendedAction} helpers) and rewrites them to carry resume state. Annotated methods must throw
 * {@link org.squiddev.cobalt.UnwindThrowable}; annotated methods that cannot unwind are rejected by the build-tools
 * scanner.
 * <p>
 * Annotated methods should <em>NOT</em> be called directly. Call them through the helper methods on
 * {@link SuspendedAction} or through a {@link SuspendedTask}; those helpers are what the instrumentation recognizes.
 * Classes in this package are runtime contracts for the instrumentation and are not API for embedders.
 *
 * @see SuspendedAction
 * @see Pause
 * @see UnwindState
 */
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface AutoUnwind {
}
