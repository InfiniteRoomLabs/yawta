import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ManagedVirtualDevice
import kotlinx.kover.gradle.plugin.dsl.CoverageUnit
import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Applied below, only for the `cover` gate step (see "Coverage floors").
    alias(libs.plugins.kover) apply false
}

// Version inputs (spec section 10). The release workflow passes them as
// -Pyawta.versionName=... and so on; a local build uses the defaults.
val yawtaVersionName: String = providers.gradleProperty("yawta.versionName").getOrElse("0.0.0-dev")
val yawtaVersionCode: String = providers.gradleProperty("yawta.versionCode").getOrElse("1")
val yawtaCommit: String = providers.gradleProperty("yawta.commit").getOrElse("dev")

require(yawtaVersionName.matches(Regex("[0-9A-Za-z.+-]+"))) {
    "yawta.versionName may hold only letters, digits, '.', '+', and '-', got '$yawtaVersionName'"
}
val versionCodeNumber: Int =
    requireNotNull(yawtaVersionCode.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }) {
        "yawta.versionCode must be a whole number from 1 to 2100000000, got '$yawtaVersionCode'"
    }
require(yawtaCommit.matches(Regex("dev|[0-9a-f]{7,40}"))) {
    "yawta.commit must be 'dev' or a lowercase hex commit id of 7 to 40 characters, got '$yawtaCommit'"
}

// Signing inputs (spec section 10): environment variables only, never
// printed. An empty or blank value counts as not set. All four or none; with
// none the release APK is built unsigned so the gate still exercises the
// minified build. -Pyawta.signed=true, which the release build passes
// (scripts/release-build.sh), demands all four: an input that is missing or
// empty then fails the build instead of producing an unsigned APK.
val signingVariableNames =
    listOf("YAWTA_KEYSTORE_FILE", "YAWTA_KEYSTORE_PASSWORD", "YAWTA_KEY_ALIAS", "YAWTA_KEY_PASSWORD")
val signingValues: Map<String, String?> =
    signingVariableNames.associateWith { name ->
        providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
    }
val missingSigningVariables = signingValues.filterValues { it == null }.keys
val signedBuildDemanded: Boolean =
    when (val value = providers.gradleProperty("yawta.signed").getOrElse("false")) {
        "true" -> true
        "false" -> false
        else -> throw GradleException("yawta.signed must be 'true' or 'false', got '$value'")
    }
require(!signedBuildDemanded || missingSigningVariables.isEmpty()) {
    "yawta.signed=true needs every one of ${signingVariableNames.joinToString()}; empty or not set: ${missingSigningVariables.joinToString()}"
}
require(missingSigningVariables.isEmpty() || missingSigningVariables.size == signingVariableNames.size) {
    "Release signing needs all of ${signingVariableNames.joinToString()}; empty or not set: ${missingSigningVariables.joinToString()}"
}
val releaseSigned = missingSigningVariables.isEmpty()
val releaseKeystore: File? = signingValues.getValue("YAWTA_KEYSTORE_FILE")?.let { file(it) }
require(releaseKeystore == null || releaseKeystore.isFile) {
    "YAWTA_KEYSTORE_FILE names no file: $releaseKeystore"
}

android {
    namespace = "com.infiniteroomlabs.yawta"
    // The SDK packages `mise run sdk` installs (scripts/android-sdk.sh); the
    // build never downloads its own (android.builder.sdkDownload=false).
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.infiniteroomlabs.yawta"
        minSdk { version = release(26) }
        targetSdk { version = release(37) }
        versionCode = versionCodeNumber
        versionName = yawtaVersionName
        buildConfigField("String", "COMMIT", "\"$yawtaCommit\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigned) {
            create("release") {
                storeFile = releaseKeystore
                // The release key is a PKCS12 keystore (spec section 12.5).
                storeType = "pkcs12"
                storePassword = signingValues.getValue("YAWTA_KEYSTORE_PASSWORD")
                keyAlias = signingValues.getValue("YAWTA_KEY_ALIAS")
                keyPassword = signingValues.getValue("YAWTA_KEY_PASSWORD")
            }
        }
    }

    // No dependency metadata in the APK's signing block: it is encrypted for
    // Google Play, which this app is not distributed through (spec C-4).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildTypes {
        release {
            // R8 code and resource shrinking. Keep rules, once one is needed,
            // go in src/main/keepRules/*.keep.
            optimization { enable = true }
            if (releaseSigned) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // An exception to "warnings are errors", recorded in spec section
            // 10: a prebuilt library from androidx.graphics (via Compose).
            // Stripping it needs the NDK, which this project does not install,
            // so the plugin warns and packages it as shipped; this line packages
            // it as shipped without the warning. It names one library only.
            keepDebugSymbols += "**/libandroidx.graphics.path.so"
            // DataStore's native library is the shared counter of its
            // multi-process coordinator, loaded only by MultiProcessDataStore,
            // which this app never creates (one process, DataStoreFactory with
            // a single-process file store). Left out, the APK carries no
            // native code it never runs, and the plugin has nothing to strip
            // (it would warn that it cannot, as for the library above).
            excludes += "**/libdatastore_shared_counter.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
        // End-to-end tests run with window, transition, and animator
        // animations off (spec section 11).
        animationsDisabled = true
        // The Android Test Orchestrator starts each instrumented test with an
        // `am instrument` of its own, so every test runs in a new process of
        // the app and the one before it was killed (E2E-03, spec section 11).
        // Package data is not cleared between tests (no `clearPackageData`
        // runner argument): E2E-03 reads in its second test what its first
        // wrote. It installs two APKs (androidTestUtil below) on the device.
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        managedDevices {
            localDevices {
                // The device the `e2e` gate step starts when adb lists none
                // (spec section 10): `:app:api37DebugAndroidTest`. It resolves
                // to system-images;android-37.0;default;x86_64, the image
                // `mise run sdk` installs (scripts/android-sdk.sh); the plugin
                // never downloads one (android.builder.sdkDownload=false).
                create("api37") {
                    device = "Pixel 2"
                    sdkVersion = 37
                    // "aosp" is the `default` image: no Google services.
                    systemImageSource = "aosp"
                    require64Bit = true
                    // The default image uses 4 KB pages; saying so also stops
                    // the plugin warning that it cannot tell for API 37.
                    pageAlignment = ManagedVirtualDevice.PageAlignment.FORCE_4KB_PAGES
                    // The ABI the tests run as. The plugin defaults to x86_64
                    // and warns that AGP 10 defaults to arm64-v8a, which this
                    // image cannot translate. `api37Setup` prints that warning
                    // even so: AGP 9.5.3 never passes this value to its setup
                    // task (spec section 10).
                    testedAbi = "x86_64"
                }
            }
        }
    }

    // Warnings are errors and there is no baseline file (spec section 10, K-09).
    lint {
        warningsAsErrors = true
        abortOnError = true
        checkReleaseBuilds = true
        // The one exception: "a newer version exists" checks still print in
        // the report but do not fail the gate. Their result changes whenever
        // an upstream project publishes, not when this code changes, and
        // versions are bumped by hand inside a phase (spec K-22).
        informational += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
        jvmTarget = JvmTarget.JVM_17
    }
}

// Lint's version checks read gradle/libs.versions.toml, which the Android
// Gradle plugin does not declare as an input of the Lint analysis; without
// this, the build cache can restore an analysis made with other versions.
tasks.named { it.startsWith("lintAnalyze") || it.startsWith("lintVitalAnalyze") }.configureEach {
    inputs
        .file(rootDir.resolve("gradle/libs.versions.toml"))
        .withPropertyName("versionCatalog")
        .withPathSensitivity(PathSensitivity.NONE)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.datastore.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.compose.ui.test.junit4)

    // Instrumented tests (src/androidTest): only in the test APK, which the
    // `e2e` step installs next to the debug APK and which never ships.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    // The orchestrator and, through it, test-services: installed on the test
    // device by the instrumented test tasks, never part of an app APK.
    androidTestUtil(libs.androidx.test.orchestrator)
}

// Robolectric runs the JVM tests against an instrumented Android framework
// jar. Gradle resolves it like any other pinned dependency (checksummed and
// cached), and Robolectric reads it offline instead of downloading it into
// the user's Maven repository at test time.
val robolectricRuntime: Configuration =
    configurations.create("robolectricRuntime") {
        isCanBeConsumed = false
        isTransitive = false
    }

dependencies {
    robolectricRuntime(libs.robolectric.android.all)
}

val robolectricJarDir: Provider<Directory> = layout.buildDirectory.dir("robolectric-jars")
val syncRobolectricJars =
    tasks.register<Sync>("syncRobolectricJars") {
        from(robolectricRuntime)
        into(robolectricJarDir)
    }

/** Points Robolectric at the jars Gradle resolved, in offline mode. */
class RobolectricOfflineArguments(
    @get:Internal val jarDir: Provider<Directory>,
) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> =
        listOf(
            "-Drobolectric.offline=true",
            "-Drobolectric.dependency.dir=${jarDir.get().asFile.absolutePath}",
        )
}

tasks.withType<Test>().configureEach {
    inputs
        .files(syncRobolectricJars)
        .withPropertyName("robolectricJars")
        .withPathSensitivity(PathSensitivity.NAME_ONLY)
    jvmArgumentProviders += RobolectricOfflineArguments(robolectricJarDir)
    // DomainImportRuleTest also reads the main sources: an edit that leaves
    // the class files as they were must still re-run it.
    inputs
        .dir("src/main")
        .withPropertyName("mainSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // Robolectric's native runtime loads a native library; the JDK requires
    // that grant and warns, then will refuse, without it.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    // Test processes in parallel: Gradle hands each test class to one of up to this many
    // JVMs, and Kover's agent in each of them appends to the task's one binary report
    // (spec section 10, callout of 2026-12-17: sources, timings, memory). A fixed number,
    // not the machine's core count, so a run means the same everywhere; the property is for
    // measuring and for a machine with little memory.
    maxParallelForks = providers.gradleProperty("yawta.testForks").map(String::toInt).getOrElse(2)
    // A failing test prints its assertion message, so a CI log is enough.
    testLogging {
        events(TestLogEvent.FAILED)
        exceptionFormat = TestExceptionFormat.FULL
    }
}

// Coverage floors (spec section 11). The exclusions are the whole list; each
// has its reason, and the list stays tiny.
//
// Kover is applied only when -Pyawta.coverage=true, which only the `cover`
// gate step passes. Kover 0.9.11 calls two Gradle APIs that Gradle 9.8 and
// 9.9 deprecate: Configuration.setVisible when the plugin is applied, and
// Task.getAnt when its report and verify tasks run (Kover issues 836 and
// 842). Every other invocation therefore keeps org.gradle.warning.mode=fail
// with no exception; the `cover` step relaxes it on its own command line and
// scripts/check.sh fails it on any deprecation except exactly those two.
if (providers.gradleProperty("yawta.coverage").orNull == "true") {
    // The id of libs.plugins.kover, whose version the plugins block resolves.
    apply(plugin = "org.jetbrains.kotlinx.kover")
    configure<KoverProjectExtension> {
        currentProject {
            // `domain` is measured on its own, from the debug unit tests.
            createVariant("domain") {
                add("debug")
            }
        }
        reports {
            filters {
                excludes {
                    // Generated by the Android Gradle plugin from build inputs.
                    classes("com.infiniteroomlabs.yawta.BuildConfig")
                    // Compose UI is covered by UI tests, not by the line floor (spec section 11).
                    annotatedBy("androidx.compose.runtime.Composable")
                    // Generated by the Compose compiler to hold composable lambdas.
                    classes("*.ComposableSingletons*")
                }
            }
            variant("debug") {
                verify {
                    rule("whole app, excluding UI composables and generated code") {
                        minBound(85, CoverageUnit.LINE)
                    }
                }
            }
            variant("domain") {
                // Replaces the filters above: only the domain packages count here.
                filters {
                    includes {
                        packages("com.infiniteroomlabs.yawta.domain")
                    }
                }
                verify {
                    rule("domain") {
                        minBound(95, CoverageUnit.LINE)
                        minBound(90, CoverageUnit.BRANCH)
                    }
                }
            }
        }
    }
}

/** Reading a merged manifest, for the two manifest tasks below. */
object ManifestXml {
    /** The namespace of the `android:` attributes. */
    const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

    /** The tags of application components. */
    val COMPONENT_TAGS = arrayOf("activity", "activity-alias", "service", "receiver", "provider")

    /** Parses a manifest; a doctype declaration is refused. */
    fun parse(file: File): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        return factory.newDocumentBuilder().parse(file)
    }

    /** Every element with one of [tags]. */
    fun elements(
        document: org.w3c.dom.Document,
        vararg tags: String,
    ): List<org.w3c.dom.Element> =
        tags.flatMap { tag ->
            val nodes = document.getElementsByTagName(tag)
            (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
        }

    /** The value of an `android:` attribute, or "" when it is absent. */
    fun android(
        element: org.w3c.dom.Element,
        attribute: String,
    ): String = element.getAttributeNS(ANDROID_NS, attribute)
}

/**
 * Removes library components that spec section 7 does not allow from a
 * variant's merged manifest, and fails when one of them is no longer there,
 * so the list stays exact. A tools:node="remove" entry in the app manifest
 * would remove them too, but the unit-test manifest merge, which never sees
 * library manifests, then warns that it has nothing to remove.
 */
abstract class RemoveManifestComponents : DefaultTask() {
    /** The merged manifest of one variant, before the removal. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    /** The class names of the components to remove. */
    @get:Input
    abstract val components: SetProperty<String>

    /** The merged manifest after the removal. */
    @get:OutputFile
    abstract val updatedManifest: RegularFileProperty

    /** Removes the components and writes the manifest. */
    @TaskAction
    fun remove() {
        val document = ManifestXml.parse(mergedManifest.get().asFile)
        val found =
            ManifestXml
                .elements(document, *ManifestXml.COMPONENT_TAGS)
                .filter { ManifestXml.android(it, "name") in components.get() }
        val missing = components.get() - found.map { ManifestXml.android(it, "name") }.toSet()
        if (missing.isNotEmpty()) {
            throw GradleException(
                "No longer in the merged manifest, so drop them from the removal list: ${missing.joinToString()}",
            )
        }
        found.forEach { it.parentNode.removeChild(it) }
        TransformerFactory.newInstance().newTransformer().transform(
            DOMSource(document),
            StreamResult(updatedManifest.get().asFile),
        )
    }
}

/**
 * Fails when the merged manifest goes beyond spec section 7: a permission
 * request outside its table (or `INTERNET` at all), a permission of the table
 * that is not requested, a permission declaration
 * other than androidx.core's own signature permission, or an exported
 * component other than the launcher activity. The `build` gate step runs it
 * for every variant.
 */
abstract class CheckManifestPermissions : DefaultTask() {
    /** The merged manifest of one variant. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    /** The variant's application id, which names androidx.core's own permission. */
    @get:Input
    abstract val applicationId: Property<String>

    /** What the manifest requests, declares, and exports, written when the check passes. */
    @get:OutputFile
    abstract val report: RegularFileProperty

    /** Parses the manifest and compares it with spec section 7. */
    @TaskAction
    fun check() {
        val document = ManifestXml.parse(mergedManifest.get().asFile)
        val ownPermission = "${applicationId.get()}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        // Every tag the platform reads as a request: uses-permission, -sdk-23, -sdk-m, and any later one.
        val requested = ManifestXml.elements(document, "*").filter { it.tagName.startsWith("uses-permission") }
        val declared = ManifestXml.elements(document, "permission")
        val exported =
            ManifestXml
                .elements(document, *ManifestXml.COMPONENT_TAGS)
                .filter { ManifestXml.android(it, "exported") == "true" }

        val missing = PERMISSIONS - requested.map { ManifestXml.android(it, "name") }.toSet()
        val problems =
            requested.mapNotNull { requestProblem(it, ownPermission) } +
                missing.map { "does not request $it, which spec section 7 lists for the timer or the reminders" } +
                declared.mapNotNull { declarationProblem(it, ownPermission) } +
                backupProblems(ManifestXml.elements(document, "application")) +
                exported
                    .map { "${it.tagName} ${ManifestXml.android(it, "name")}" }
                    .filter { it.substringAfter(' ') !in EXPORTED_COMPONENTS }
                    .map { "exports $it: spec section 7 exports only the launcher activity" }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Merged manifest ${mergedManifest.get().asFile.name} does not match spec section 7:\n" +
                    problems.joinToString("\n") { "  - $it" },
            )
        }
        val lines =
            requested.map { "requests ${ManifestXml.android(it, "name")}" } +
                declared.map { "declares ${ManifestXml.android(it, "name")}" } +
                exported.map { "exports ${ManifestXml.android(it, "name")}" }
        report.get().asFile.writeText(lines.joinToString("") { "$it\n" })
    }

    private fun requestProblem(
        element: org.w3c.dom.Element,
        ownPermission: String,
    ): String? {
        val name = ManifestXml.android(element, "name")
        val maxSdk = ManifestXml.android(element, "maxSdkVersion")
        return when {
            name == "android.permission.INTERNET" -> {
                "requests $name: the app is offline and declares no INTERNET permission (spec C-2)"
            }

            name != ownPermission && name !in PERMISSIONS -> {
                "requests $name: not in the permission table of spec section 7"
            }

            name == "android.permission.SCHEDULE_EXACT_ALARM" && maxSdk != "32" -> {
                "requests $name: must carry android:maxSdkVersion=\"32\" (spec section 7), has '$maxSdk'"
            }

            name != "android.permission.SCHEDULE_EXACT_ALARM" && maxSdk.isNotEmpty() -> {
                "requests $name only up to API $maxSdk: spec section 7 needs it on every version"
            }

            else -> {
                null
            }
        }
    }

    /**
     * Spec section 7, "Backup": backup is on, the application names both rule files (API 31 and later, and
     * below), and sets none of the attributes that change how a backup is made or restored.
     */
    private fun backupProblems(applications: List<org.w3c.dom.Element>): List<String> {
        val application = applications.singleOrNull() ?: return listOf("has no single <application> element")
        val named =
            BACKUP_ATTRIBUTES.mapNotNull { (attribute, expected) ->
                val actual = ManifestXml.android(application, attribute)
                if (actual == expected) null else "android:$attribute is '$actual', spec section 7 requires '$expected'"
            }
        val extra =
            BACKUP_ABSENT
                .filter { ManifestXml.android(application, it).isNotEmpty() }
                .map { "android:$it is set; spec section 7 allows none of $BACKUP_ABSENT" }
        return named + extra
    }

    private fun declarationProblem(
        element: org.w3c.dom.Element,
        ownPermission: String,
    ): String? {
        val name = ManifestXml.android(element, "name")
        val level = ManifestXml.android(element, "protectionLevel")
        return when {
            name != ownPermission -> "declares $name: spec section 7 allows only $ownPermission"
            level != "signature" -> "declares $name with protectionLevel '$level': it must be 'signature'"
            else -> null
        }
    }

    private companion object {
        /**
         * The permission table of spec section 7 (androidx.core's own permission is
         * allowed on top): the timer's four since Phase 8 and RECEIVE_BOOT_COMPLETED
         * for the reminders since Phase 9. The manifest requests exactly this list:
         * one more or one less fails the check.
         */
        val PERMISSIONS =
            setOf(
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.USE_EXACT_ALARM",
                "android.permission.SCHEDULE_EXACT_ALARM",
                "android.permission.VIBRATE",
                "android.permission.RECEIVE_BOOT_COMPLETED",
            )

        /** The backup rule files (spec section 7, Phase 10): what is kept is in res/xml, tested by BackupRulesTest. */
        val BACKUP_ATTRIBUTES =
            mapOf(
                "dataExtractionRules" to "@xml/data_extraction_rules",
                "fullBackupContent" to "@xml/backup_rules",
                "allowBackup" to "true",
            )

        /**
         * Attributes that change what a backup is or how it is restored, which a library's manifest could merge into
         * `<application>` when the app sets none (Phase 10 security finding 5): the app names none of them.
         */
        val BACKUP_ABSENT = listOf("backupAgent", "fullBackupOnly", "restoreAnyVersion", "backupInForeground")

        /** Spec section 7: nothing is exported but the launcher activity. */
        val EXPORTED_COMPONENTS = setOf("com.infiniteroomlabs.yawta.ui.MainActivity")
    }
}

val checkManifestPermissions =
    tasks.register("checkManifestPermissions") {
        description = "Checks the merged manifest of every variant against spec section 7."
        group = "verification"
    }

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val removal =
            tasks.register<RemoveManifestComponents>("remove${name}ManifestComponents") {
                // androidx.profileinstaller (through Compose): an exported
                // receiver, guarded by DUMP, for adb-driven profile and
                // benchmark commands. The first-launch profile install still
                // runs through the not-exported androidx.startup provider;
                // only the adb-driven profile and benchmark commands stop
                // working.
                components.add("androidx.profileinstaller.ProfileInstallReceiver")
            }
        variant.artifacts
            .use(removal)
            .wiredWithFiles(RemoveManifestComponents::mergedManifest, RemoveManifestComponents::updatedManifest)
            .toTransform(SingleArtifact.MERGED_MANIFEST)
        val check =
            tasks.register<CheckManifestPermissions>("check${name}ManifestPermissions") {
                mergedManifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
                applicationId = variant.applicationId
                report = layout.buildDirectory.file("reports/manifest-permissions/${variant.name}.txt")
            }
        checkManifestPermissions.configure { dependsOn(check) }
    }
}
