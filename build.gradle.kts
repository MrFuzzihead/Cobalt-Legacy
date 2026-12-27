import org.gradle.api.tasks.bundling.AbstractArchiveTask
import java.time.Duration

plugins {
	java
	jacoco
	`maven-publish`
}

fun normalizeVersion(value: String): String = value.trim().replaceFirst(Regex("^v(?=\\d)"), "")

fun gitOutput(vararg args: String): String? {
	val output = providers.exec {
		commandLine("git", *args)
		workingDir = rootDir
		isIgnoreExitValue = true
	}
	if (output.result.get().exitValue != 0) return null
	return output.standardOutput.asText.get().trim().takeIf { it.isNotEmpty() }
}

fun gitDescribeVersion(): String? {
	val described = gitOutput("describe", "--tags", "--always", "--first-parent", "--long", "--abbrev=10", "HEAD")
		?: return null
	val dirty = !gitOutput("status", "--porcelain").isNullOrEmpty()
	val branch = gitOutput("branch", "--show-current")?.takeIf { it.isNotEmpty() }
		?: listOfNotNull(
			System.getenv("GITHUB_HEAD_REF"),
			System.getenv("GITHUB_REF_NAME"),
			System.getenv("GIT_BRANCH"),
		).firstOrNull { it.isNotBlank() }?.removePrefix("origin/")
		?: "git"
	val safeBranch = branch.replace(Regex("[^A-Za-z0-9-]+"), "-").ifBlank { "git" }

	val match = Regex("^(.*)-(\\d+)-g([0-9a-fA-F]+)$").matchEntire(described)
	if (match != null) {
		val tag = normalizeVersion(match.groupValues[1])
		val distance = match.groupValues[2].toIntOrNull() ?: return null
		val hash = match.groupValues[3]
		return when {
			distance == 0 && !dirty -> tag
			distance == 0 -> "$tag-$safeBranch+$hash-dirty"
			else -> "$tag-$safeBranch.$distance+$hash${if (dirty) "-dirty" else ""}"
		}
	}

	// No reachable tags: --always --long yields an abbreviated commit hash.
	val hash = normalizeVersion(described)
	return "0.0.0-$safeBranch+$hash${if (dirty) "-dirty" else ""}"
}

group = "cc.tweaked"
version = providers.environmentVariable("VERSION").filter { it.isNotBlank() }.map(::normalizeVersion)
	.orElse(providers.gradleProperty("cobaltVersion").filter { it.isNotBlank() }.map(::normalizeVersion))
	.orElse(providers.provider { gitDescribeVersion() ?: "0.0.0" })
	.get()

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(17)
	}

	withSourcesJar()
	withJavadocJar()
}

jacoco {
	toolVersion = "0.8.16"
}

dependencyLocking {
	lockAllConfigurations()
}

repositories {
	mavenCentral()
}

val buildTools by configurations.creating {
	isCanBeConsumed = false
	isCanBeResolved = true
}

val checkerFramework by configurations.creating {
	isCanBeConsumed = false
	isCanBeResolved = true
}

dependencies {
	compileOnly(libs.checkerFramework.qual)

	"checkerFramework"(libs.checkerFramework)

	testImplementation(platform(libs.junit.bom))
	testCompileOnly(libs.checkerFramework.qual)
	testImplementation(libs.bundles.test)
	testRuntimeOnly(libs.bundles.testRuntime)

	testAnnotationProcessor(libs.bundles.testAnnotationProcessor)

	"buildTools"(project(":build-tools"))
}

/**
 * Create a task which runs checker framework against our source code.
 *
 * This runs separately from the main compile task, allowing us to run checker framework multiple times with different
 * options.
 */
fun runCheckerFramework(name: String, args: List<String>) {
	val sourceSet = sourceSets.main.get()

	val suffix = name.substring(0, 1).uppercase() + name.substring(1)
	val runCheckerFramework = tasks.register("checker$suffix", JavaCompile::class) {
		description = "Runs CheckerFramework against the $name sources."
		group = LifecycleBasePlugin.VERIFICATION_GROUP

		javaCompiler = javaToolchains.compilerFor(java.toolchain)
		source = sourceSet.java
		classpath = sourceSets.main.get().compileClasspath

		destinationDirectory = layout.buildDirectory.dir("classes/java/checker/$name")

		options.annotationProcessorPath = checkerFramework
		options.compilerArgs.add("-proc:only")
		options.compilerArgs.addAll(args)
		options.isFork = true
		options.forkOptions.jvmArgs!!.addAll(
			listOf(
				"--add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.model=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED",
				"--add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED",
				"--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
			),
		)
	}

	tasks.check { dependsOn(runCheckerFramework) }
}

runCheckerFramework(
	"doubles",
	listOf(
		"-processor", "org.checkerframework.checker.signedness.SignednessChecker",
		"""-AonlyDefs=^cc\.tweaked\.cobalt\.internal\.doubles\.""",
	),
)

runCheckerFramework(
	"nonNull",
	listOf(
		"-processor", "org.checkerframework.checker.nullness.NullnessChecker",
		"""-AonlyDefs=^cc\.tweaked\.cobalt\.""",
	),
)

// Point compileJava to emit to classes/uninstrumentedJava/main, and then add a task to instrument these classes,
// saving them back to the the original class directory. This is held together with so much string :(.
val mainSource = sourceSets.main.get()
val javaClassesDir = mainSource.java.classesDirectory.get()
val untransformedClasses = project.layout.buildDirectory.dir("classes/uninstrumentedJava/main")

val verifyBuildToolDescriptors by tasks.registering(JavaExec::class) {
	group = LifecycleBasePlugin.VERIFICATION_GROUP
	description = "Verifies build-tools hardcoded class and method descriptors against compiled Cobalt classes."
	dependsOn(tasks.compileJava)

	javaLauncher = javaToolchains.launcherFor(java.toolchain)
	mainClass = "cc.tweaked.cobalt.build.DescriptorSelfCheckKt"
	classpath = buildTools
	args = listOf(untransformedClasses.get().asFile.absolutePath)
}

val cleanInstrumentJava = tasks.register<Delete>("cleanInstrumentJava") {
	description = "Removes stale instrumented classes."
	delete(javaClassesDir)
}

val instrumentJava = tasks.register(mainSource.getTaskName("Instrument", "Java"), JavaExec::class) {
	dependsOn(tasks.compileJava, cleanInstrumentJava)
	inputs.dir(untransformedClasses).withPropertyName("inputDir")
	outputs.dir(javaClassesDir).withPropertyName("outputDir")

	javaLauncher = javaToolchains.launcherFor(java.toolchain)
	mainClass = "cc.tweaked.cobalt.build.MainKt"
	classpath = buildTools

	args = listOf(
		untransformedClasses.get().asFile.absolutePath,
		javaClassesDir.asFile.absolutePath,
	)
}

mainSource.compiledBy(instrumentJava)
tasks.compileJava {
	destinationDirectory = untransformedClasses
	finalizedBy(instrumentJava)
}

val verifyInstrumentedClasses by tasks.registering {
	group = LifecycleBasePlugin.VERIFICATION_GROUP
	description = "Verifies instrumented classes were produced for the configured Java toolchain and no source class is missing."
	dependsOn(instrumentJava)

	val instrumentedDir = javaClassesDir.asFile
	val plainDir = untransformedClasses.get().asFile
	val expectedMajor = 44 + java.toolchain.languageVersion.get().asInt()
	doLast {
		fun classFiles(dir: File): List<File> =
			dir.walkTopDown().filter { it.isFile && it.extension == "class" }.toList()

		val plain = classFiles(plainDir)
		val instrumented = classFiles(instrumentedDir)
		check(plain.isNotEmpty()) { "No uninstrumented classes found in ${plainDir.absolutePath}" }
		check(instrumented.size >= plain.size) {
			"Instrumented class count (${instrumented.size}) is smaller than source count (${plain.size})"
		}

		val plainNames = plain.map { it.relativeTo(plainDir).path }.toSet()
		val instrumentedNames = instrumented.map { it.relativeTo(instrumentedDir).path }.toSet()
		val missing = plainNames - instrumentedNames
		check(missing.isEmpty()) { "Instrumentation dropped classes: ${missing.take(10)}" }
		check("module-info.class" in instrumentedNames) { "Instrumented output is missing module-info.class" }
		val generatedCount = instrumented.size - plain.size
		check(generatedCount > 0) { "Instrumentation generated no additional classes." }

		val badVersions = instrumented.mapNotNull { file ->
			val relativePath = file.relativeTo(instrumentedDir).path
			val header = file.inputStream().use { it.readNBytes(8) }
			if (header.size < 8 || header[0] != 0xCA.toByte() || header[1] != 0xFE.toByte()) {
				return@mapNotNull "$relativePath (not a class file)"
			}
			val major = ((header[6].toInt() and 0xFF) shl 8) or (header[7].toInt() and 0xFF)
			when {
				relativePath in plainNames && major != expectedMajor ->
					"$relativePath (major $major, expected $expectedMajor)"
				relativePath !in plainNames && (major > expectedMajor || major < 45) ->
					"$relativePath (generated major $major, expected 45..$expectedMajor)"
				else -> null
			}
		}
		check(badVersions.isEmpty()) { "Unexpected class file versions: ${badVersions.take(10)}" }

		logger.lifecycle(
			"Verified {} instrumented classes ({} source, {} generated; Java {}).",
			instrumented.size, plain.size, generatedCount, expectedMajor,
		)
	}
}

publishing {
	publications {
		register<MavenPublication>("maven") {
			from(components["java"])

			pom {
				name = "Cobalt-Legacy"
				description = "A reentrant fork of LuaJ for Lua 5.2"
				url = "https://github.com/MrFuzzihead/Cobalt-Legacy"

				scm {
					url = "https://github.com/MrFuzzihead/Cobalt-Legacy.git"
				}

				issueManagement {
					system = "github"
					url = "https://github.com/MrFuzzihead/Cobalt-Legacy/issues"
				}

				licenses {
					license {
						name = "MIT"
						url = "https://github.com/MrFuzzihead/Cobalt-Legacy/blob/main/LICENSE"
					}
					license {
						name = "BSD-3-Clause"
						url = "https://github.com/MrFuzzihead/Cobalt-Legacy/blob/main/LICENSE.doubles"
					}
				}
			}
		}
	}

	repositories {
		// Upstream's repository requires SquidDev credentials; only enable explicitly for compatibility.
		if (providers.gradleProperty("publishSquidDev").isPresent) {
			maven("https://maven.squiddev.cc") {
				name = "SquidDev"
				credentials(PasswordCredentials::class)
			}
		}
	}
}

tasks.withType(AbstractArchiveTask::class).configureEach {
	isPreserveFileTimestamps = false
	isReproducibleFileOrder = true
}

tasks.withType(Jar::class).configureEach {
	from(rootProject.file("LICENSE")) { into("META-INF") }
	from(rootProject.file("LICENSE.doubles")) { into("META-INF") }
}

tasks.jar {
	manifest {
		attributes(
			"Implementation-Title" to "Cobalt-Legacy",
			"Implementation-Version" to project.version,
			"Implementation-Vendor" to "MrFuzzihead",
		)
	}
}

tasks.withType(JavaCompile::class) {
	options.compilerArgs.add("-Xlint")
}

tasks.test {
	useJUnitPlatform()
	providers.gradleProperty("cobalt.update").orNull?.let { systemProperty("cobalt.update", it) }
	maxHeapSize = "1g"
	timeout.set(Duration.ofMinutes(15))
	maxParallelForks = 1
	testLogging {
		events("skipped", "failed")
		exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
		showStackTraces = true
		showCauses = true
	}
	finalizedBy(tasks.jacocoTestReport)
}

val jacocoXml = layout.buildDirectory.file("reports/jacoco/test/jacocoTestReport.xml")

tasks.jacocoTestReport {
	dependsOn(tasks.test)
	reports {
		xml.required.set(true)
		html.required.set(true)
	}
}

val verifyCoverageReported by tasks.registering {
	group = LifecycleBasePlugin.VERIFICATION_GROUP
	description = "Fails unless the JaCoCo report contains covered lines."
	dependsOn(tasks.jacocoTestReport)

	val report = jacocoXml
	doLast {
		val file = report.get().asFile
		check(file.isFile) { "JaCoCo XML report missing at ${file.absolutePath}" }
		val lineCounter = Regex("""<counter type="LINE" missed="\d+" covered="(\d+)"/>""")
			.findAll(file.readText())
			.lastOrNull()
			?: error("JaCoCo XML report contains no LINE counter")
		val covered = lineCounter.groupValues[1].toInt()
		check(covered > 0) {
			"JaCoCo reported 0 covered lines; the execution data and class files may not match " +
				"(expected report from build/classes/java/main)."
		}
	}
}

tasks.jacocoTestCoverageVerification {
	dependsOn(tasks.test)
	violationRules {
		rule {
			// Baseline measured after the Windows portability fixes: LINE 7122/7442 (95.7%),
			// BRANCH 4268/5262 (81.1%). Keep a small regression margin below that floor.
			limit {
				counter = "LINE"
				value = "COVEREDRATIO"
				minimum = "0.94".toBigDecimal()
			}
			limit {
				counter = "BRANCH"
				value = "COVEREDRATIO"
				minimum = "0.79".toBigDecimal()
			}
		}
	}
}

tasks.check {
	dependsOn(tasks.jacocoTestCoverageVerification, verifyCoverageReported, verifyInstrumentedClasses, verifyBuildToolDescriptors)
}

fun JavaExec.configureBenchmarkRunner(mainClassName: String) {
	val benchmarkProject = project

	dependsOn(benchmarkProject.tasks.testClasses)
	javaLauncher = benchmarkProject.javaToolchains.launcherFor(benchmarkProject.java.toolchain)
	classpath(benchmarkProject.sourceSets.test.map { it.runtimeClasspath })
	this.mainClass = mainClassName
	systemProperty("benchmark.filter", benchmarkProject.providers.gradleProperty("benchmarkFilter").getOrElse(""))
	systemProperty("benchmark.result", benchmarkProject.providers.gradleProperty("benchmarkResult").getOrElse(""))
	systemProperty("benchmark.prof", benchmarkProject.providers.gradleProperty("benchmarkProf").getOrElse(""))
}

val benchmarkFast by tasks.registering(JavaExec::class) {
	description = "Run the bounded fast JMH benchmark suite"
	group = "benchmark"
	configureBenchmarkRunner("cc.tweaked.cobalt.benchmark.BenchmarkFast")
}

val benchmarkFull by tasks.registering(JavaExec::class) {
	description = "Run the full JMH benchmark suite"
	group = "benchmark"
	configureBenchmarkRunner("cc.tweaked.cobalt.benchmark.BenchmarkFull")
}

val benchmark by tasks.registering(JavaExec::class) {
	description = "Run our full benchmarking suite"
	group = "benchmark"
	configureBenchmarkRunner("cc.tweaked.cobalt.benchmark.BenchmarkFull")
}
