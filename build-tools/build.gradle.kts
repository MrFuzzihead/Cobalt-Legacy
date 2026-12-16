import org.gradle.api.tasks.bundling.AbstractArchiveTask

plugins {
	application
	alias(libs.plugins.kotlin)
}

application {
	mainClass.set("cc.tweaked.cobalt.build.MainKt")
}

dependencyLocking {
	lockAllConfigurations()
}

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(17)
	}
}

repositories {
	mavenCentral()
}

dependencies {
	implementation(libs.slf4j.api)
	implementation(libs.bundles.asm)
	implementation(libs.kotlin.stdlib)

	runtimeOnly(libs.slf4j.simple)
}

tasks.withType(AbstractArchiveTask::class).configureEach {
	isPreserveFileTimestamps = false
	isReproducibleFileOrder = true
}

tasks.jar {
	manifest.attributes("Main-Class" to "cc.tweaked.cobalt.build.MainKt")
}
