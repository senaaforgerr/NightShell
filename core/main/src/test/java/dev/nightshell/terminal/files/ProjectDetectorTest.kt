package dev.nightshell.terminal.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ProjectDetectorTest {

    @Test
    fun detectsFrameworkFromManifestContents() {
        val directory = File.createTempFile("nightshell-project", "").apply {
            delete()
            mkdirs()
        }
        try {
            File(directory, "package.json").writeText(
                """{"dependencies":{"react":"18.0.0"}}"""
            )

            val info = ProjectDetector.detect(directory)

            assertEquals("React", info?.framework)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun skipsProjectDetectionForVeryLargeDirectories() {
        val directory = File.createTempFile("nightshell-project", "").apply {
            delete()
            mkdirs()
        }
        try {
            File(directory, "package.json").writeText("""{"dependencies":{"react":"18.0.0"}}""")
            repeat(4_001) { index ->
                File(directory, "file-$index.txt").createNewFile()
            }

            assertNull(ProjectDetector.detect(directory))
        } finally {
            directory.deleteRecursively()
        }
    }
}
