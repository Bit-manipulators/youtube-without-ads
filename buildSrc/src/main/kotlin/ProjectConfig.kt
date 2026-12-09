/*
 * SPDX-FileCopyrightText: 2026 NewPipe e.V. <https://newpipe-ev.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

// Single source of truth for project versioning.
// All modules (app, shared) must reference these constants instead of duplicating values.

const val NEWPIPE_VERSION_SDK_COMPILE_MAJOR = 37
const val NEWPIPE_VERSION_SDK_COMPILE_MINOR = 0
const val NEWPIPE_VERSION_SDK_MIN = 23
const val NEWPIPE_VERSION_SDK_TARGET = 35

const val NEWPIPE_VERSION_CODE = 1044
const val NEWPIPE_VERSION_NAME = "4.16.0"

const val NEWPIPE_APPLICATION_ID_OLD = "org.schabi.newpipe"
const val NEWPIPE_APPLICATION_ID_NEW = "net.newpipe.app"
const val ADFREEYT_APPLICATION_ID = "com.bitmanipulators.adfreeyt"

// Signing configuration is intentionally NOT stored here.
// Keystore passwords must be provided via CI secrets or ~/.gradle/gradle.properties
// (e.g. ADFREEYT_STORE_PASSWORD, ADFREEYT_KEY_PASSWORD) and never committed to git.
