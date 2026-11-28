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

package dev.karmakrafts.ssio.api

/**
 * Marks APIs that are powerful but potentially brittle or unsafe if misused.
 *
 * Opt in explicitly to acknowledge the additional responsibility when calling such APIs.
 */
@RequiresOptIn(message = "The SSIO API you are trying to use can be brittle or dangerous")
@Retention(AnnotationRetention.BINARY)
public annotation class DelicateSsioApi
