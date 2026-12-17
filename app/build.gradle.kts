import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
    jacoco
}

/**
 * Derives the version name from `git describe` output.
 *
 * Output formats handled:
 * - "v1.2.3"              → exact tag    → "1.2.3"
 * - "v1.2.3-7-gabc1234"   → after tag    → "1.2.3-dev.7+abc1234"
 * - "v1.2.3-beta-7-g..."  → pre-release  → "1.2.3-beta-dev.7+abc1234"
 * - "abc1234"              → no tags      → "0.0.0-dev+abc1234"
 *
 * Returns null when git is unavailable or the command fails.
 */
fun getGitDescribeVersion(): String? {
    return try {
        val process =
            ProcessBuilder("git", "describe", "--tags", "--match", "v*", "--always")
                .directory(rootDir)
                .redirectErrorStream(true)
                .start()
        val output =
            process
                .inputStream
                .bufferedReader()
                .readText()
                .trim()
        val exitCode = process.waitFor()
        if (exitCode != 0 || output.isEmpty()) return null

        // Describe pattern checked first: the -N-gHASH suffix is unambiguous.
        // Using (.+) for the version part lets the regex engine backtrack correctly
        // even when pre-release segments contain hyphens (e.g. v1.0.0-rc1-3-g1234567).
        val describePattern = Regex("""^v(.+)-(\d+)-g([0-9a-f]+)$""")
        val tagPattern = Regex("""^v(\d+\.\d+\.\d+(?:-.+)?)$""")

        when {
            describePattern.matches(output) -> {
                val match = describePattern.find(output)!!
                val baseVersion = match.groupValues[1]
                val commitCount = match.groupValues[2]
                val hash = match.groupValues[3]
                "$baseVersion-dev.$commitCount+$hash"
            }

            tagPattern.matches(output) -> {
                tagPattern.find(output)!!.groupValues[1]
            }

            else -> {
                "0.0.0-dev+$output"
            }
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * Runs `git <args>` in the repo root, capturing stdout only. stderr is discarded so a
 * git warning/hint can never be merged into and corrupt the parsed output. Returns
 * (exitCode, trimmed stdout), or null if the process could not be started.
 */
fun runGit(vararg args: String): Pair<Int, String>? =
    try {
        val process =
            ProcessBuilder(listOf("git", *args))
                .directory(rootDir)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        val output =
            process
                .inputStream
                .bufferedReader()
                .readText()
                .trim()
        Pair(process.waitFor(), output)
    } catch (_: Exception) {
        null
    }

/**
 * True when the working tree is a shallow clone, detected via the `shallow` marker file
 * in the COMMON git dir (shared across linked worktrees, so `--git-common-dir` is
 * required — `--git-dir` points at a worktree's private dir and would miss it).
 * `--git-common-dir` exists since git 2.5; on older/absent git this returns false.
 */
fun isShallowClone(): Boolean {
    val gitCommonDir = runGit("rev-parse", "--git-common-dir") ?: return false
    if (gitCommonDir.first != 0) return false
    return rootDir.resolve(gitCommonDir.second).resolve("shallow").exists()
}

/**
 * Derives the numeric version code from git history.
 *
 * `versionCode = (2_000_000 + commitCount) * 10 + (dirty ? 1 : 0)` where:
 * - `commitCount` is `git rev-list --count HEAD` — strictly monotonic on `main`, so
 *   every commit/merge auto-increments the code with no manual bumping.
 * - The `2_000_000` base clears the ceiling of the previous scheme (max 1_090_099 for
 *   v1.9.0), so codes under the new scheme never regress below already-shipped builds.
 * - The trailing digit marks a dirty working tree (uncommitted changes to tracked
 *   files): a local dirty build sorts one above the clean build at the same commit
 *   without ever colliding with the next commit's code.
 *
 * Returns null only when git is unavailable (no repository / git absent), so the caller
 * fails the build rather than falling back to a hardcoded code. A shallow clone still
 * derives a (truncated) code here so config-only work — `help`, dependency resolution,
 * IDE sync — is not broken; shipping a shallow (wrong) code is prevented separately by
 * the release-artifact guard (see gradle.taskGraph.whenReady below).
 */
fun getGitVersionCode(): Int? {
    val (countExit, countOutput) = runGit("rev-list", "--count", "HEAD") ?: return null
    if (countExit != 0) return null
    val commitCount = countOutput.toIntOrNull() ?: return null

    // `git diff --quiet HEAD` exits 1 when tracked files differ from HEAD (staged or
    // unstaged); untracked files are intentionally ignored. Any other non-zero exit is
    // a git error, not a dirty tree, so bail rather than mislabel it.
    val (dirtyExit, _) = runGit("diff", "--quiet", "HEAD") ?: return null
    val dirty =
        when (dirtyExit) {
            0 -> false
            1 -> true
            else -> return null
        }

    return (2_000_000 + commitCount) * 10 + if (dirty) 1 else 0
}

val isExplicitVersion =
    project.gradle.startParameter
        .projectProperties
        .containsKey("VERSION_NAME")
val fallbackVersion = project.findProperty("VERSION_NAME") as String? ?: "1.0.0"
val versionNameProp =
    if (isExplicitVersion) fallbackVersion else (getGitDescribeVersion() ?: fallbackVersion)
val isExplicitVersionCode =
    project.gradle.startParameter
        .projectProperties
        .containsKey("VERSION_CODE")
val versionCodeProp =
    if (isExplicitVersionCode) {
        // An explicit -PVERSION_CODE override MUST be a valid integer; fail loudly
        // rather than silently degrading to a fallback and shipping a wrong code.
        val raw = project.findProperty("VERSION_CODE") as String
        raw.toIntOrNull() ?: error("VERSION_CODE must be an integer, got: \"$raw\"")
    } else {
        // The version code is ALWAYS derived from git — there is no hardcoded fallback.
        // Fail only when git is entirely unavailable (no repository); a shallow clone
        // still derives a code so config-only tasks (help, dependency resolution, IDE
        // sync) are not broken. A shallow RELEASE build is rejected by the guard below.
        getGitVersionCode()
            ?: error(
                "Cannot derive versionCode: no git repository found. Build from a git " +
                    "checkout, or pass an explicit -PVERSION_CODE=<integer>.",
            )
    }

// A release/bundle artifact must carry a full-history git-derived code. A shallow
// checkout yields a truncated (wrong, too-low) count, so refuse to build one from a
// shallow tree — but only for actual release-artifact tasks, so config-only work
// (help, dependency resolution, IDE sync) on a shallow checkout is unaffected.
gradle.taskGraph.whenReady {
    val buildingReleaseArtifact =
        !isExplicitVersionCode &&
            gradle.taskGraph.allTasks.any { task ->
                task.name.contains("Release") &&
                    (
                        task.name.startsWith("assemble") ||
                            task.name.startsWith("bundle") ||
                            task.name.startsWith("package")
                    )
            }
    if (buildingReleaseArtifact && (getGitVersionCode() == null || isShallowClone())) {
        error(
            "Refusing to build a release artifact without a full-history git versionCode " +
                "(missing repository or shallow clone). Build from a full git checkout, or " +
                "pass an explicit -PVERSION_CODE=<integer>.",
        )
    }
}

ktlint {
    version.set("1.8.0")
}

// ktlint-cli 1.8.0 (the latest release) bundles logback 1.3.16, which trips CVE alerts. logback is
// used only for ktlint's own build-time console logging and never ships in the APK. Force the patched
// logback onto ktlint's resolvable configurations. Compatible: logback 1.5.x keeps the slf4j 2.0.x
// binding ktlint already uses and only requires Java 11+, which the JDK 17 build satisfies.
configurations.matching { it.name.startsWith("ktlint") }.configureEach {
    resolutionStrategy {
        force(
            "ch.qos.logback:logback-core:1.5.34",
            "ch.qos.logback:logback-classic:1.5.34",
        )
    }
}

android {
    namespace = "com.danielealbano.androidremotecontrolmcp"
    compileSdk = 37

    defaultConfig {
        applicationId = "uk.co.drhconsulting.droidthumb"
        minSdk = 33
        targetSdk = 34
        versionCode = versionCodeProp
        versionName = versionNameProp
        // The MCP server address the app connects to out of the box (design doc D-33/§8.8) - the
        // user is never asked to type a host/port/TLS anywhere in the app (plan 70 US2); self-
        // hosting is a build-time-only override (`DEFAULT_SERVER_HOST_DEBUG`/`_RELEASE` below), not
        // a running-app setting. Port and TLS are the same for both build types (Caddy's public
        // HTTPS listener); only the host differs, set per build type below.
        buildConfigField("int", "DEFAULT_SERVER_PORT", "443")
        buildConfigField("boolean", "DEFAULT_SERVER_TLS", "true")
    }

    // Release signing configuration (optional, uses keystore.properties if present)
    val keystorePropertiesFile = rootProject.file("keystore.properties")
    if (keystorePropertiesFile.exists()) {
        val keystoreProperties = Properties()
        keystoreProperties.load(FileInputStream(keystorePropertiesFile))

        signingConfigs {
            create("release") {
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    // A shared, checked-in debug keystore (debug keys aren't secret - Android's own standard
    // convention) so every debug build, local or CI, is signed with the SAME key and therefore
    // carries the SAME SHA-1. Without this, AGP's default debug signing config auto-generates a
    // throwaway `~/.android/debug.keystore` the first time it's needed, so CI (a fresh runner
    // every time) mints a brand-new, different key on every run - never matching the debug
    // fingerprint registered with the Android OAuth client in Google Cloud, so Google Sign-In
    // fails on every CI-built debug APK with "No credentials available" (confirmed: the CI
    // app-debug artifact's signer SHA-1 was 59:E4:E5:3F:..., not the registered
    // 19:7B:14:13:5D:42:BF:A8:7A:AF:85:AE:21:0D:5E:45:20:83:A9:C6). `debug.keystore`'s password,
    // alias and key password are AGP's own standard debug-keystore defaults.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            // `.debug` suffix so the debug build (`…droidthumb.debug`) installs alongside a release
            // install of the same app instead of overwriting it.
            applicationIdSuffix = ".debug"
            isDebuggable = true
            isMinifyEnabled = false
            // `-PDEFAULT_SERVER_HOST_DEBUG=...` is the self-host escape hatch (plan 70 US2): the
            // field has no in-app UI any more, so a self-host build is a build-time choice, not
            // something typed into the running app. CI wires it to an optional workflow_dispatch
            // input (`.github/workflows/ci.yml`), so a self-host APK needs no local checkout either.
            buildConfigField(
                "String",
                "DEFAULT_SERVER_HOST",
                "\"${project.findProperty("DEFAULT_SERVER_HOST_DEBUG") ?: "staging.droidthumb.com"}\"",
            )
            // droidthumb-server's own Web OAuth client id (GOOGLE_CLIENT_ID there) - Credential
            // Manager's GetGoogleIdOption needs this as its serverClientId so a minted Google
            // id_token's `aud` claim matches what the server verifies against (design doc D-33);
            // a different client here makes every sign-in fail server-side verification. Public,
            // not secret - the same value every browser-based OAuth flow already sends as its own
            // client_id parameter. Staging's Web client (staging.droidthumb.com).
            buildConfigField(
                "String",
                "GOOGLE_SERVER_CLIENT_ID",
                "\"${
                    project.findProperty("GOOGLE_SERVER_CLIENT_ID_DEBUG")
                        ?: "981523234665-9c90qjbcalops8pvsnmfdl76v8csq4fa.apps.googleusercontent.com"
                }\"",
            )
        }
        release {
            isDebuggable = false
            isMinifyEnabled = false
            buildConfigField(
                "String",
                "DEFAULT_SERVER_HOST",
                "\"${project.findProperty("DEFAULT_SERVER_HOST_RELEASE") ?: "mcp.droidthumb.com"}\"",
            )
            // Production's Web client (mcp.droidthumb.com).
            buildConfigField(
                "String",
                "GOOGLE_SERVER_CLIENT_ID",
                "\"${
                    project.findProperty("GOOGLE_SERVER_CLIENT_ID_RELEASE")
                        ?: "981523234665-9o7dc8v3hp50tnaa9kmumj0bk00ocmt6.apps.googleusercontent.com"
                }\"",
            )
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        // QUERY_ALL_PACKAGES is required to resolve and launch arbitrary apps (open_app/close_app handlers)
        disable += "QueryAllPackagesPermission"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/LICENSE.md"
            excludes += "/META-INF/LICENSE-notice.md"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Tooling-transitive CVE forces (netty 4.1.x, bouncycastle, httpclient, commons-lang3) live in the
// root build.gradle.kts `allprojects` block so they apply to every module uniformly.

dependencies {
    // AndroidX Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    // Material Components (XML themes)
    implementation(libs.material)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.navigation)
    debugImplementation(libs.compose.ui.tooling)

    // Lifecycle
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)

    // DataStore
    implementation(libs.datastore.preferences)

    // Ktor Client (Event Channel dispatcher — no Logging plugin, it would expose auth token)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    // M2 device transport (services/transport/DeviceTransportClient)
    implementation(libs.ktor.client.websockets)
    // Logging binding for the Ktor client (SLF4J); without it Ktor logs through a NOP logger.
    runtimeOnly(libs.slf4j.android)

    // Kotlinx
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // Hilt
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    // Credential Manager (Google sign-in, design doc D-33)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)
    implementation(libs.googleid)

    // Coil (account avatar's Google profile photo, plan 70 US3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Unit Testing
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.junit.jupiter.params)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.ktor.client.mock)
    // Host-side fake endpoint for EventDispatcherImplTest/DeviceTransportClientTest. Test classpath
    // only — the app has no server.
    testImplementation(libs.ktor.server.netty)
    testImplementation(libs.ktor.server.websockets)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.withType<Test> {
    useJUnitPlatform()
    maxHeapSize = "3g"
    // Distribute tests across all available CPU cores for faster execution.
    maxParallelForks = (Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
    // MockK uses byte-buddy/reflection internally; JDK 17 strong encapsulation
    // blocks access to these packages from unnamed modules, causing test failures.
    jvmArgs(
        "--add-opens",
        "java.base/java.lang=ALL-UNNAMED",
        "--add-opens",
        "java.base/java.lang.reflect=ALL-UNNAMED",
        "--add-opens",
        "java.base/java.util=ALL-UNNAMED",
        "--add-opens",
        "java.base/java.time=ALL-UNNAMED",
    )
}

jacoco {
    toolVersion = "0.8.15"
}

val jacocoExcludes =
    listOf(
        // Android generated
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        // Hilt / Dagger generated
        "**/*_HiltModules*",
        "**/*_Factory*",
        "**/*_MembersInjector*",
        "**/Hilt_*",
        "**/dagger/**",
        "**/*Module_*",
        "**/*_Impl*",
        // Compose generated
        "**/*ComposableSingletons*",
        // Android framework classes (require device/emulator, not unit-testable)
        "**/McpApplication*",
        "**/services/channel/EventChannelBootReceiver*",
        "**/services/screencapture/ScreenCaptureService*",
        "**/services/accessibility/McpAccessibilityService*",
        // UI layer (requires instrumented/Compose tests)
        "**/ui/**",
        // Dependency injection configuration
        "**/di/**",
    )

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")

    reports {
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/jacocoTestReport/html"))
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacocoTestReport/jacocoTestReport.xml"))
        csv.required.set(false)
    }

    val debugTree =
        fileTree("${layout.buildDirectory.get()}/tmp/kotlin-classes/debug") {
            exclude(jacocoExcludes)
        }

    classDirectories.setFrom(debugTree)
    sourceDirectories.setFrom(files("src/main/kotlin"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include("jacoco/testDebugUnitTest.exec")
        },
    )
}

tasks.register<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
    dependsOn("jacocoTestReport")

    val debugTree =
        fileTree("${layout.buildDirectory.get()}/tmp/kotlin-classes/debug") {
            exclude(jacocoExcludes)
        }

    classDirectories.setFrom(debugTree)
    sourceDirectories.setFrom(files("src/main/kotlin"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include("jacoco/testDebugUnitTest.exec")
        },
    )

    violationRules {
        rule {
            limit {
                minimum = "0.50".toBigDecimal()
            }
        }
    }
}
