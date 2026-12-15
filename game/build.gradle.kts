plugins {
  // Kotlin is already on the root build classpath through the Compose plugin.
  // Applying by id avoids a second plugin-resolution request in offline builds.
  id("org.jetbrains.kotlin.jvm")
}

java {
  sourceCompatibility = JavaVersion.VERSION_11
  targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
  compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
  }
}

dependencies {
  implementation(libs.kotlinx.coroutines.core)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}

// Fails the build if Adventure game rules ever import real navigation, map, simulator,
// or hardware APIs. Comments are ignored so safety notes remain possible in source.
abstract class CheckAdventureBoundaryTask : DefaultTask() {
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val sourceFiles: ConfigurableFileCollection

  @get:Internal
  abstract val projectDirPath: Property<String>

  @TaskAction
  fun check() {
    val forbiddenImport = Regex(
      """^\s*import\s+.*(android\.location|LocationManager|MapLibre|maplibre|com\.example\.location|com\.example\.data\.offline|com\.example\.ui\.map|com\.example\.engine|MAVLink|Bluetooth|SerialPort)"""
    )
    val forbiddenReference = Regex("""\b(LocationManager|MapView|MAVLink|BluetoothSocket|SerialPort)\b""")
    val root = File(projectDirPath.get())
    val offenders = mutableListOf<String>()
    sourceFiles.files.sortedBy { it.path }.forEach { file ->
      file.readLines().forEachIndexed { index, raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")) return@forEachIndexed
        if (forbiddenImport.containsMatchIn(line) || forbiddenReference.containsMatchIn(line)) {
          offenders += "${file.relativeTo(root)}:${index + 1}: $raw"
        }
      }
    }
    if (offenders.isNotEmpty()) {
      throw GradleException(
        "Adventure :game module must not depend on navigation/map/simulator/hardware APIs:\n" +
          offenders.joinToString("\n")
      )
    }
  }
}

val checkAdventureBoundary = tasks.register<CheckAdventureBoundaryTask>("checkAdventureBoundary") {
  group = "verification"
  description = "Ensures :game stays free of GPS/MapLibre/simulator/hardware dependencies."
  sourceFiles.from(fileTree("src/main/kotlin") { include("**/*.kt") })
  projectDirPath.set(layout.projectDirectory.asFile.absolutePath)
}

tasks.named("check") {
  dependsOn(checkAdventureBoundary)
}
