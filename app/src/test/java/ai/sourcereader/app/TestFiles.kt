package ai.sourcereader.app

import java.io.File

/** Finds repo files whether Gradle runs tests from the repo root or the app module. */
fun repoFile(path: String): File =
    listOf(File(path), File("app/$path"), File("../$path")).firstOrNull { it.isFile }
        ?: error("Cannot find $path from ${File(".").absolutePath}")
