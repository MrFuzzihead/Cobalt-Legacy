package cc.tweaked.cobalt.build

import cc.tweaked.cobalt.build.coroutine.*
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.extension
import kotlin.system.exitProcess

/**
 * A summary of the members and hierarchy declared by a compiled class.
 */
internal data class ClassContract(
	val methods: Set<String>,
	val fields: Set<String>,
	val superName: String? = null,
	val interfaces: Set<String> = emptySet(),
)

private fun scanClasses(classDir: Path): Map<String, ClassContract> {
	require(Files.isDirectory(classDir)) { "Class directory does not exist: $classDir" }
	val classes = HashMap<String, ClassContract>()
	Files.find(classDir, Int.MAX_VALUE, { path, _ -> path.extension == "class" }).use { paths ->
		paths.sorted().forEach { file ->
			var className: String? = null
			var superClassName: String? = null
			val interfaceNames = HashSet<String>()
			val methods = HashSet<String>()
			val fields = HashSet<String>()
			Files.newInputStream(file).use { input ->
				ClassReader(input).accept(object : ClassVisitor(Opcodes.ASM9) {
					override fun visit(
						version: Int, access: Int, name: String, signature: String?, superName: String?, interfaces: Array<out String>?,
					) {
						className = name
						superClassName = superName
						if (interfaces != null) interfaceNames.addAll(interfaces)
					}

					override fun visitField(
						access: Int, name: String, descriptor: String, signature: String?, value: Any?,
					): FieldVisitor? {
						fields.add("$name$descriptor")
						return null
					}

					override fun visitMethod(
						access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?,
					): MethodVisitor? {
						methods.add("$name$descriptor")
						return null
					}
				}, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
			}
			val name = className ?: error("Class file $file has no class name")
			check(classes.put(name, ClassContract(methods, fields, superClassName, interfaceNames)) == null) { "Duplicate class $name in $classDir" }
		}
	}
	return classes
}

private fun isAssignableFrom(
	classes: Map<String, ClassContract>, ancestor: String, descendant: String, visited: MutableSet<String> = HashSet(),
): Boolean {
	if (ancestor == descendant) return true
	if (!visited.add(descendant)) return false

	val contract = classes[descendant] ?: return false
	if (contract.superName == ancestor || ancestor in contract.interfaces) return true
	if (contract.superName != null && isAssignableFrom(classes, ancestor, contract.superName, visited)) return true
	return contract.interfaces.any { isAssignableFrom(classes, ancestor, it, visited) }
}

private fun validateContracts(classes: Map<String, ClassContract>): List<String> {
	val errors = mutableListOf<String>()

	fun requireClass(name: String, source: String) {
		if (name !in classes) errors += "Missing class $name referenced by $source"
	}

	fun requireMethod(owner: String, name: String, descriptor: String, source: String) {
		val contract = classes[owner]
		if (contract == null) {
			errors += "Missing class $owner referenced by $source"
			return
		}
		if ("$name$descriptor" !in contract.methods) {
			errors += "Missing method $owner.$name$descriptor referenced by $source"
		}
	}

	fun requireField(owner: String, name: String, descriptor: String, source: String) {
		val contract = classes[owner]
		if (contract == null) {
			errors += "Missing class $owner referenced by $source"
			return
		}
		if ("$name$descriptor" !in contract.fields) {
			errors += "Missing field $owner.$name:$descriptor referenced by $source"
		}
	}

	val namedTypes = listOf(
		"VARARGS" to VARARGS,
		"LUA_STATE" to LUA_STATE,
		"LUA_VALUE" to LUA_VALUE,
		"LUA_ERROR" to LUA_ERROR,
		"UNWIND_THROWABLE" to UNWIND_THROWABLE,
		"AUTO_UNWIND" to AUTO_UNWIND,
		"PAUSE" to PAUSE,
		"UNWIND_STATE" to UNWIND_STATE,
		"SUSPENDED_TASK" to SUSPENDED_TASK,
		"SUSPENDED_ACTION" to SUSPENDED_ACTION,
		"SUSPENDED_FUNCTION" to SUSPENDED_FUNCTION,
		"DEBUG_FRAME" to DEBUG_FRAME,
	)
	for ((name, type) in namedTypes) requireClass(type.internalName, "Names.$name")

	for (desc in builtinMethods.keys.sortedWith(compareBy({ it.owner }, { it.name }, { it.descriptor }))) {
		requireMethod(desc.owner, desc.name, desc.descriptor, "DefinitionData.builtinMethods")
	}

	val objectType = Type.getObjectType("java/lang/Object")
	val suspendedActionType = Type.getObjectType(SUSPENDED_ACTION.internalName)
	requireMethod(VARARGS.internalName, "first", Type.getMethodDescriptor(LUA_VALUE), "DefinitionData Direct lambda")
	requireMethod(LUA_VALUE.internalName, "toBoolean", "()Z", "DefinitionData Direct lambda")
	requireMethod(
		SUSPENDED_ACTION.internalName, "run",
		Type.getMethodDescriptor(VARARGS, DEBUG_FRAME, suspendedActionType), "MethodRewriter.SuspendedAction.run",
	)
	requireMethod(
		SUSPENDED_ACTION.internalName, "noYield",
		Type.getMethodDescriptor(objectType, suspendedActionType), "MethodRewriter.SuspendedAction.noYield",
	)
	requireMethod(
		SUSPENDED_ACTION.internalName, "toFunction",
		Type.getMethodDescriptor(SUSPENDED_FUNCTION, suspendedActionType), "MethodRewriter.SuspendedAction.toFunction",
	)
	requireMethod(
		SUSPENDED_ACTION.internalName, "run", Type.getMethodDescriptor(objectType), "SuspendedAction.run()",
	)

	val pauseType = Type.getObjectType(PAUSE.internalName)
	val unwindStateType = Type.getObjectType(UNWIND_STATE.internalName)
	requireField(PAUSE.internalName, "state", objectType.descriptor, "MethodRewriter generated classes")
	requireField(PAUSE.internalName, "resumeAt", unwindStateType.descriptor, "MethodRewriter generated classes")
	requireMethod(
		PAUSE.internalName, "<init>",
		Type.getMethodDescriptor(Type.VOID_TYPE, UNWIND_THROWABLE, unwindStateType), "MethodRewriter generated classes",
	)
	requireMethod(
		PAUSE.internalName, "pushState",
		Type.getMethodDescriptor(Type.VOID_TYPE, unwindStateType), "MethodRewriter generated classes",
	)
	requireMethod(
		PAUSE.internalName, "getCause",
		Type.getMethodDescriptor(UNWIND_THROWABLE), "MethodRewriter generated classes",
	)

	requireField(UNWIND_STATE.internalName, "state", "I", "MethodRewriter generated classes")
	requireField(UNWIND_STATE.internalName, "resumeArgs", VARARGS.descriptor, "MethodRewriter generated classes")
	requireField(UNWIND_STATE.internalName, "child", objectType.descriptor, "MethodRewriter generated classes")
	requireMethod(
		UNWIND_STATE.internalName, "<init>", "()V", "MethodRewriter generated classes",
	)
	requireMethod(
		UNWIND_STATE.internalName, "getOrCreate",
		Type.getMethodDescriptor(unwindStateType, objectType), "MethodRewriter generated classes",
	)
	requireField(DEBUG_FRAME.internalName, "state", objectType.descriptor, "MethodRewriter.SuspendedAction.run")

	for (relation in subclassRelations) {
		val source = "ClassEmitter.subclassRelations(${relation.first}, ${relation.second}) -> ${relation.result}"
		for (name in listOf(relation.first, relation.second, relation.result)) {
			if (!name.startsWith("java/") && name !in classes) {
				errors += "Missing class $name referenced by $source"
			}
		}
		if (!isAssignableFrom(classes, relation.result, relation.first)) {
			errors += "${relation.result} is not a supertype of ${relation.first} for $source"
		}
		if (!isAssignableFrom(classes, relation.result, relation.second)) {
			errors += "${relation.result} is not a supertype of ${relation.second} for $source"
		}
	}

	return errors
}

private fun checkDetectsMissingBuiltinMethod(classes: Map<String, ClassContract>) {
	val target = builtinMethods.keys.sortedWith(compareBy({ it.owner }, { it.name }, { it.descriptor })).first()
	val member = target.name + target.descriptor
	val drifted = classes.mapValues { (_, contract) ->
		if (contract.methods.contains(member)) contract.copy(methods = contract.methods - member) else contract
	}
	val errors = validateContracts(drifted)
	check(errors.any { it.contains(target.owner) && it.contains(target.name) && it.contains(target.descriptor) }) {
		"Descriptor self-check did not detect a missing built-in method ($target)"
	}
}

private fun checkDetectsMissingClass(classes: Map<String, ClassContract>) {
	val missing = LUA_STATE.internalName
	val errors = validateContracts(classes - missing)
	check(errors.any { it.contains("Missing class $missing") }) {
		"Descriptor self-check did not detect a missing class ($missing)"
	}
}

fun main(args: Array<String>) {
	if (args.size != 1) {
		System.err.println("Expected: CLASS_DIRECTORY")
		exitProcess(1)
	}

	try {
		val classDir = Paths.get(args[0])
		val classes = scanClasses(classDir)
		val errors = validateContracts(classes)
		if (errors.isNotEmpty()) {
			errors.forEach { System.err.println(it) }
			System.err.println("Build-tools descriptor self-check found ${errors.size} mismatch(es).")
			exitProcess(1)
		}

		// Exercise the validator with deliberately damaged inputs so a broken detector cannot pass silently.
		checkDetectsMissingBuiltinMethod(classes)
		checkDetectsMissingClass(classes)

		println("Verified build-tools descriptors against ${classes.size} classes (${builtinMethods.size} builtin methods).")
	} catch (e: Exception) {
		System.err.println("Build-tools descriptor self-check failed: ${e.message}")
		e.printStackTrace()
		exitProcess(1)
	}
}
