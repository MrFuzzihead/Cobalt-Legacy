import org.gradle.kotlin.dsl.support.uppercaseFirstChar
import java.time.Duration

plugins {
	java
	jacoco
	`maven-publish`
}

group = "cc.tweaked"
version = providers.environmentVariable("VERSION").filter { it.isNotBlank() }
	.orElse(providers.gradleProperty("cobaltVersion").filter { it.isNotBlank() })
	.orElse("0.9.9")
	.get()

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(17)
	}

	withSourcesJar()
}

jacoco {
	toolVersion = "0.8.16"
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

	val runCheckerFramework = tasks.register("checker${name.uppercaseFirstChar()}", JavaCompile::class) {
		description = "Runs CheckerFramework against the $name sources."
		group = LifecycleBasePlugin.VERIFICATION_GROUP

		javaCompiler = javaToolchains.compilerFor(java.toolchain)
		source = sourceSet.java
		classpath = sourceSets.main.get().compileClasspath

		destinationDirectory = layout.buildDirectory.dir("classes/java/${sourceSet.name}Doubles")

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

val instrumentJava = tasks.register(mainSource.getTaskName("Instrument", "Java"), JavaExec::class) {
	dependsOn(tasks.compileJava, "cleanInstrumentJava")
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

publishing {
	publications {
		register<MavenPublication>("maven") {
			from(components["java"])

			pom {
				name = "Cobalt"
				description = "A reentrant fork of LuaJ for Lua 5.2"
				url = "https://github.com/cc-tweaked/Cobalt"

				scm {
					url = "https://github.com/cc-tweaked/Cobalt.git"
				}

				issueManagement {
					system = "github"
					url = "https://github.com/cc-tweaked/Cobalt/issues"
				}

				licenses {
					license {
						name = "MIT"
						url = "https://github.com/cc-tweaked/Cobalt/blob/master/LICENSE"
					}
				}
			}
		}
	}

	repositories {
		maven("https://maven.squiddev.cc") {
			name = "SquidDev"
			credentials(PasswordCredentials::class)
		}
	}
}

tasks.withType(JavaCompile::class) {
	options.compilerArgs.add("-Xlint")
}

tasks.test {
	useJUnitPlatform()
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
	dependsOn(tasks.jacocoTestCoverageVerification, verifyCoverageReported)
}

val benchmark by tasks.registering(JavaExec::class) {
	description = "Run our benchmarking suite"

	classpath(sourceSets.test.map { it.runtimeClasspath })
	mainClass = "cc.tweaked.cobalt.benchmark.BenchmarkFull"
}
