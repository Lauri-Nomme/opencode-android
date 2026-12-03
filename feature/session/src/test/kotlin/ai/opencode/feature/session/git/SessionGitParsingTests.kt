package ai.opencode.feature.session.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionGitParsingTests {
    @Test
    fun logNumstatBecomesCommitsWithTotals() {
        val text = buildString {
            append("4f2a9c1d8e3b7a6f5d4c3b2a1908f7e6d5c4b3a2\u001f4f2a9c1\u001fAda Lovelace\u001f2026-11-30T10:00:00+02:00\u001fFix the parser\n")
            append("12\t3\tsrc/main.kt\n")
            append("-\t-\tassets/logo.png\n")
            append("\n")
            append("1111111111111111111111111111111111111111\u001f1111111\u001fBob\u001f2026-11-29T09:00:00Z\u001fAdd tests\n")
            append("5\t0\ttests/Foo.kt\n")
        }
        val commits = SessionGitFeature.parseLog(text)
        assertEquals(2, commits.size)
        assertEquals("Fix the parser", commits[0].subject)
        assertEquals("4f2a9c1", commits[0].shortID)
        assertEquals("Ada Lovelace", commits[0].author)
        assertEquals(12, commits[0].additions)
        assertEquals(3, commits[0].deletions)
        assertEquals(2, commits[0].files)
        assertEquals("Add tests", commits[1].subject)
        assertEquals(5, commits[1].additions)
    }

    @Test
    fun numstatReadsRenamesAndBinaries() {
        val files = SessionGitFeature.parseNumstat("3\t1\tsrc/a.kt\n-\t-\timg.png\n")
        assertEquals(listOf("src/a.kt", "img.png"), files.map { it.file })
        assertEquals(3, files[0].additions)
        assertEquals(0, files[1].additions)
    }

    @Test
    fun patchLinesCarryBothNumbers() {
        val patch = """
            diff --git a/a.txt b/a.txt
            index 111..222 100644
            --- a/a.txt
            +++ b/a.txt
            @@ -10,3 +10,4 @@
             context
            -old
            +new
            +added
             tail
        """.trimIndent()
        val lines = SessionGitFeature.parsePatch(patch)
        val hunk = lines.first { it.kind == SessionGitFeature.DiffLine.Kind.Hunk }
        assertEquals("@@ -10,3 +10,4 @@", hunk.text)
        val removed = lines.first { it.kind == SessionGitFeature.DiffLine.Kind.Remove }
        assertEquals("old", removed.text)
        assertEquals(11, removed.oldLine)
        val added = lines.filter { it.kind == SessionGitFeature.DiffLine.Kind.Add }
        assertEquals(listOf("new", "added"), added.map { it.text })
        assertEquals(listOf(11, 12), added.map { it.newLine })
        val context = lines.first { it.kind == SessionGitFeature.DiffLine.Kind.Context }
        assertEquals(10, context.oldLine)
        assertEquals(10, context.newLine)
    }

    @Test
    fun scratchSessionIsStablePerDirectory() {
        val a = SessionGitFeature.scratchSessionID("/work/a")
        val b = SessionGitFeature.scratchSessionID("/work/a")
        val c = SessionGitFeature.scratchSessionID("/work/b")
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertTrue(a.startsWith("ses_"))
    }
}
