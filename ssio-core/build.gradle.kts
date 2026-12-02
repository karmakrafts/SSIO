/*
 * Copyright 2026 Karma Krafts
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import dev.karmakrafts.conventions.GitLabPackage
import dev.karmakrafts.conventions.asAAR
import dev.karmakrafts.conventions.configureJava
import dev.karmakrafts.conventions.dokka.configureDokka
import dev.karmakrafts.conventions.dokka.withJava
import dev.karmakrafts.conventions.dokka.withKotlin
import dev.karmakrafts.conventions.dokka.withKotlinxCoroutines
import dev.karmakrafts.conventions.dokka.withKotlinxIo
import dev.karmakrafts.conventions.gitlab
import dev.karmakrafts.conventions.kotlin.defaultCompilerOptions
import dev.karmakrafts.conventions.kotlin.withAndroidLibrary
import dev.karmakrafts.conventions.kotlin.withAndroidNative
import dev.karmakrafts.conventions.kotlin.withBrowser
import dev.karmakrafts.conventions.kotlin.withCInterop
import dev.karmakrafts.conventions.kotlin.withDefaultDeviceTests
import dev.karmakrafts.conventions.kotlin.withDefaultHostTests
import dev.karmakrafts.conventions.kotlin.withIos
import dev.karmakrafts.conventions.kotlin.withJvm
import dev.karmakrafts.conventions.kotlin.withLinux
import dev.karmakrafts.conventions.kotlin.withLinuxArm64StandaloneTests
import dev.karmakrafts.conventions.kotlin.withMacos
import dev.karmakrafts.conventions.kotlin.withMingw
import dev.karmakrafts.conventions.kotlin.withNodeJs
import dev.karmakrafts.conventions.kotlin.withTvos
import dev.karmakrafts.conventions.kotlin.withWasmWasi
import dev.karmakrafts.conventions.kotlin.withWasmtime
import dev.karmakrafts.conventions.kotlin.withWatchos
import dev.karmakrafts.conventions.kotlin.withWeb
import dev.karmakrafts.conventions.setProjectInfo
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.internal.testing.TCServiceMessagesTestExecutionSpec
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTestFramework
import org.jetbrains.kotlin.gradle.utils.processes.ProcessLaunchOptions

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    alias(libs.plugins.dokka)
    signing
    `maven-publish`
}

val liburingPackage: GitLabPackage =
    gitlab().project("kk/prebuilts/liburing").packageRegistry["generic/build", libs.versions.liburing]

configureJava(libs.versions.javaCompile, libs.versions.javaTarget)

configureDokka {
    withJava()
    withKotlin()
    withKotlinxCoroutines()
    withKotlinxIo()
    dependsOn(projects.ssioApi)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    explicitApi()
    defaultCompilerOptions()
    withSourcesJar()
    withAndroidLibrary("$group.core", minSdk = libs.versions.androidMinSdk) {
        withDefaultHostTests()
        withDefaultDeviceTests()
    }
    withAndroidNative()
    withMingw()
    withLinux {
        withCInterop("liburing", liburingPackage)
    }
    withMacos()
    withIos()
    withWatchos()
    withTvos()
    withLinuxArm64StandaloneTests()
    withJvm()
    withWeb {
        compilerOptions {
            target = "es2020"
        }
        useEsModules()
        withBrowser()
        withNodeJs()
    }
    withWasmWasi {
        @OptIn(ExperimentalWasmDsl::class) //
        withWasmtime {
            testTask {
                // Kotlin's Wasmtime test runner does not forward wasmtimeRunArgs (or nodeJsArgs).
                doFirst {
                    val task = this as KotlinJsTest
                    val framework = task.testFramework!!
                    task.testFramework = object : KotlinJsTestFramework by framework {
                        override fun createTestExecutionSpec(
                            task: KotlinJsTest,
                            launchOpts: ProcessLaunchOptions,
                            nodeJsArgs: MutableList<String>,
                            debug: Boolean
                        ) = (framework.createTestExecutionSpec(task, launchOpts, nodeJsArgs, debug)
                            as TCServiceMessagesTestExecutionSpec).run {
                            TCServiceMessagesTestExecutionSpec(
                                launchOpts, listOf("--dir=.::/") + processArgs, checkExitCode, clientSettings,
                                dryRunArgs?.let { listOf("--dir=.::/") + it }
                            )
                        }
                    }
                }
            }
        }
    }
    @OptIn(ExperimentalKotlinGradlePluginApi::class) //
    applyDefaultHierarchyTemplate {
        common {
            group("jvmAndAndroid") {
                withJvm()
                withAndroidLibrary()
            }
            group("ios") { withIos() }
            group("tvos") { withTvos() }
            group("watchos") { withWatchos() }
            group("native") {
                group("posix") {
                    withAndroidNative()
                    withLinux()
                    withMacos()
                    group("ios")
                    group("tvos")
                    group("watchos")
                }
                withMingw()
            }
            group("nonWeb") {
                group("jvmAndAndroid")
                group("native")
                withWasmWasi()
            }
        }
    }
    sourceSets {
        commonMain {
            dependencies {
                api(projects.ssioApi)
                implementation(libs.kplatform.core)
            }
        }
        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        webMain {
            dependencies {
                api(libs.kotlin.wrappers.browser)
            }
        }
        androidMain {
            dependencies {
                implementation(libs.jna.asAAR())
            }
        }
        named("androidHostTest") {
            dependencies {
                implementation(libs.robolectric)
            }
        }
        named("androidDeviceTest") {
            dependencies {
                implementation(libs.androidx.test.core)
            }
        }
        linuxMain {
            dependencies {
                implementation(libs.filament.core)
            }
        }
    }
}

tasks {
    withType<JavaCompile> {
        options.compilerArgs.add("--enable-preview")
    }
    withType<JavaExec> {
        jvmArgs("--enable-preview")
    }
}

publishing {
    setProjectInfo(
        name = "SSIO Core",
        description = "Async IO extension for kotlinx.io",
        url = "https://git.karmakrafts.dev/kk/SSIO"
    )
}