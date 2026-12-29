package com.rescript.plugin.util

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(IntelliJPlatformExtension::class)
class RescriptCompilerVersionTest {
    private lateinit var myFixture: CodeInsightTestFixture

    @Test
    fun `local compiler overrides a hoisted prerelease and cache follows manifest edits`() {
        val manifest = RescriptPaths.RESCRIPT_PACKAGE_JSON
        myFixture.addFileToProject(manifest, """{"version":"13.0.0-alpha.7"}""")
        val local = myFixture.addFileToProject("apps/old/$manifest", """{"version":"12.3.2"}""").virtualFile
        val old = myFixture.addFileToProject("apps/old/src/A.res", "let x = 1").virtualFile
        val next = myFixture.addFileToProject("apps/next/src/B.resi", "let x: int").virtualFile

        assertFalse(RescriptCompilerVersion.isV13OrLater(old))
        assertEquals("12.3.2", RescriptCompilerVersion.cachedInstalled(old))
        assertTrue(RescriptCompilerVersion.isV13OrLater(next))
        assertEquals("13.0.0-alpha.7", RescriptCompilerVersion.cachedInstalled(next))

        WriteCommandAction.runWriteCommandAction(myFixture.project) {
            local.setBinaryContent("""{"version":"13.0.0"}""".toByteArray())
        }
        assertNull(RescriptCompilerVersion.cachedInstalled(old))
        assertTrue(RescriptCompilerVersion.isV13OrLater(old))
    }

    @Test
    fun `invalid local version cannot fall through to parent or dependency range`() {
        val source = myFixture.addFileToProject("app/src/Main.res", "let x = 1").virtualFile
        myFixture.addFileToProject("app/package.json", """{"dependencies":{"rescript":"^13.0.0"}}""")
        assertNull(RescriptCompilerVersion.installed(source))
        myFixture.addFileToProject(RescriptPaths.RESCRIPT_PACKAGE_JSON, """{"version":"13.0.0"}""")
        myFixture.addFileToProject("app/${RescriptPaths.RESCRIPT_PACKAGE_JSON}", """{"version":null}""")
        assertFalse(RescriptCompilerVersion.isV13OrLater(source))
        assertNull(RescriptCompilerVersion.parseSemver("13.0.0junk"))
        assertNull(RescriptCompilerVersion.parseSemver("^13.0.0"))
        assertEquals(Triple(13, 0, 1), RescriptCompilerVersion.parseSemver("13.0.1-rc.1+build"))
    }
}
