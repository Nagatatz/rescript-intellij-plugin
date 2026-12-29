package com.rescript.plugin.inspection

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.concurrent.CompletableFuture
import kotlin.random.Random

/** Exercises Signature Sync against paired, physical files and live IDE documents. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptSignatureSyncInspectionTest {
    private lateinit var myFixture: CodeInsightTestFixture
    private val inspection = RescriptSignatureSyncInspection()

    private fun problems(file: PsiFile): List<ProblemDescriptor> {
        val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, true)
        file.accept(inspection.buildVisitor(holder, true))
        return holder.results
    }

    @Test
    fun `private declarations do not need an interface entry`() {
        val source =
            myFixture.addFileToProject(
                "Foo.res",
                "type hidden = int\nlet helper = 42\nmodule Internal = {}\nlet greet = name => name",
            )
        val signature = myFixture.addFileToProject("Foo.resi", "let greet: string => string")
        assertTrue(problems(source).isEmpty())
        assertTrue(problems(signature).isEmpty())
        assertTrue(problems(myFixture.addFileToProject("Solo.res", "let helper = 1")).isEmpty())
    }

    @Test
    fun `same name with the wrong type is left to compiler diagnostics`() {
        val source = myFixture.addFileToProject("Foo.res", "let greet = 42")
        myFixture.addFileToProject("Foo.resi", "let greet: string => string")
        assertTrue(problems(source).isEmpty())
    }

    @Test
    fun `a stale quick fix cannot replace an interface edited since inspection`() {
        val source = myFixture.addFileToProject("Foo.res", "let helper = 1")
        val target = myFixture.addFileToProject("Foo.resi", "let original: int")
        val problem = problems(source).single()
        val manager = PsiDocumentManager.getInstance(myFixture.project)
        val document = manager.getDocument(target)!!
        WriteCommandAction.runWriteCommandAction(myFixture.project) { document.setText("let helper: int") }
        manager.commitDocument(document)
        FileDocumentManager.getInstance().saveDocument(document)
        // The default test dialog throws if the stale fix attempts to ask for an overwrite.
        problem.fixes!!.single().applyFix(myFixture.project, problem)
        assertTrue(problems(source).isEmpty())
    }

    @Test
    fun `the editor exposes regeneration for a missing public name`() {
        val root = myFixture.tempDirFixture.findOrCreateDir("")
        PsiTestUtil.addContentRoot(myFixture.module, root)
        try {
            myFixture.enableInspections(inspection)
            myFixture.addFileToProject("Foo.resi", "let missing: int")
            myFixture.configureByText("Foo.res", "<caret>let helper = 1")
            myFixture.doHighlighting()
            val prompted = CompletableFuture<Boolean>()
            TestDialogManager.setTestDialog(
                TestDialog {
                    prompted.complete(true)
                    Messages.NO
                },
                myFixture.testRootDisposable,
            )
            myFixture.launchAction(myFixture.findSingleIntention("Regenerate interface file"))
            assertTrue(PlatformTestUtil.waitForFuture(prompted, 10_000))
        } finally {
            PsiTestUtil.removeContentEntry(myFixture.module, root)
        }
    }

    @Test
    fun `only missing public names are reported with a non-write quick fix`() {
        val source = myFixture.addFileToProject("Foo.res", "let helper = 1\nlet keep = helper")
        myFixture.addFileToProject("Foo.resi", "let keep: int\nlet missing: int")
        val problem = problems(source).single()
        assertEquals("Missing implementation for interface declarations: missing", problem.descriptionTemplate)
        val fix = problem.fixes!!.single()
        assertFalse(fix.startInWriteAction())
        val prompted = CompletableFuture<Boolean>()
        TestDialogManager.setTestDialog(
            TestDialog { message ->
                assertFalse(ApplicationManager.getApplication().isWriteAccessAllowed)
                assertTrue(message.contains("Foo.resi"))
                prompted.complete(true)
                Messages.NO
            },
            myFixture.testRootDisposable,
        )
        fix.applyFix(myFixture.project, problem)
        assertTrue(PlatformTestUtil.waitForFuture(prompted, 10_000))
    }

    @Test
    fun `checks declarations in their own namespaces and ignores nested names and comments`() {
        val source =
            myFixture.addFileToProject(
                "Foo.res",
                "let t = 1\nlet rec loop = x => loop(x)\n" +
                    "module M = {let nested = 1}\nexternal log: int => unit = \"log\"",
            )
        myFixture.addFileToProject(
            "Foo.resi",
            "/*\nlet commented: int\n*/\ntype t\nlet loop: int => int\n" +
                "module M: {\nlet nested: int\n}\nlet log: int => unit",
        )
        val warning = problems(source).single()
        assertEquals("Missing implementation for interface declarations: t", warning.descriptionTemplate)
    }

    @Test
    fun `a private module type cannot implement the public module of the same name`() {
        val source = myFixture.addFileToProject("Foo.res", "module type M = {let x: int}")
        myFixture.addFileToProject("Foo.resi", "module M: {let x: int}")
        assertTrue(problems(source).single().descriptionTemplate.endsWith(": M"))

        val complete = myFixture.addFileToProject("Bar.res", "module type M = {let x: int}\nmodule M = {let x = 1}")
        myFixture.addFileToProject("Bar.resi", "module M: {let x: int}")
        assertTrue(problems(complete).isEmpty())

        val reverse = myFixture.addFileToProject("Other.res", "module M = {type t = int}")
        myFixture.addFileToProject("Other.resi", "module type M = {type t}")
        assertTrue(problems(reverse).single().descriptionTemplate.endsWith(": M"))
    }

    @Test
    fun `escaping a public name on either side never suggests regeneration`() {
        val escaped = "\\\"greet\""
        for ((index, names) in listOf(escaped to "greet", "greet" to escaped).withIndex()) {
            val source = myFixture.addFileToProject("Foo$index.res", "let ${names.first} = 1")
            myFixture.addFileToProject("Foo$index.resi", "let ${names.second}: int")
            assertTrue(problems(source).isEmpty(), names.toString())
        }
        val other = myFixture.addFileToProject("Bar.res", "let $escaped = 1")
        myFixture.addFileToProject("Bar.resi", "let missing: int")
        assertTrue(problems(other).single().descriptionTemplate.endsWith(": missing"))
    }

    @Test
    fun `a signature constraint does not require a top-level implementation`() {
        val contract = "module type S = {type t}\n"
        listOf(" ", " /* constraint */\n").forEachIndexed { index, separator ->
            val source = myFixture.addFileToProject("Foo$index.res", contract + "module M = {type t = int}")
            myFixture.addFileToProject("Foo$index.resi", contract + "module M: S with${separator}type t = int")
            assertTrue(problems(source).isEmpty())
        }
    }

    @Test
    fun `an implementation constraint cannot satisfy a required top-level type`() {
        val contract = "module type S = {type t}\n"
        val impl = contract + "module M: S with type t = int = {type t = int}"
        val signature = contract + "module M: S with type t = int\ntype t"
        val source = myFixture.addFileToProject("Foo.res", impl)
        myFixture.addFileToProject("Foo.resi", signature)
        val missing = problems(source).single()
        assertEquals("Missing implementation for interface declarations: t", missing.descriptionTemplate)

        val complete = myFixture.addFileToProject("Bar.res", "$impl\ntype t = int")
        myFixture.addFileToProject("Bar.resi", signature)
        assertTrue(problems(complete).isEmpty())
    }

    @Test
    fun `ambiguous implementations do not trigger regeneration`() {
        listOf(
            "include Base",
            "let (x, y) = (1, 2)",
            "let rec f = () => x() and x = () => f()",
            "@deriving(accessors) type t = {x: int}",
        ).forEachIndexed { index, text ->
            val source = myFixture.addFileToProject("Foo$index.res", text)
            myFixture.addFileToProject("Foo$index.resi", "let x: int")
            assertTrue(problems(source).isEmpty(), text)
        }
    }

    @Test
    fun `a recursive group split after a closing brace never suggests regeneration`() {
        listOf("\n", " ").forEachIndexed { index, separator ->
            val source =
                myFixture.addFileToProject(
                    "Recursive$index.res",
                    "let rec f = n => {\n  x(n)\n}${separator}and x = n => f(n)",
                )
            myFixture.addFileToProject("Recursive$index.resi", "let x: int => int")
            assertTrue(problems(source).isEmpty(), source.text)
        }
    }

    @Test
    fun `an and continuation in the signature also stops the check`() {
        val source = myFixture.addFileToProject("Foo.res", "let helper = 1")
        myFixture.addFileToProject("Foo.resi", "type rec t = {node: u}\nand u = int")
        assertTrue(problems(source).isEmpty())
    }

    @Test
    fun `and in a comment or string does not mask a missing declaration`() {
        val source = myFixture.addFileToProject("Foo.res", "let helper = \"and\" // and x = 1")
        myFixture.addFileToProject("Foo.resi", "let x: int")
        assertTrue(problems(source).single().descriptionTemplate.endsWith(": x"))
    }

    @Test
    fun `unsaved edits in either file are inspected without saving`() {
        val source = myFixture.addFileToProject("Foo.res", "let privateHelper = 1")
        val signature = myFixture.addFileToProject("Foo.resi", "let x: int")
        val manager = PsiDocumentManager.getInstance(myFixture.project)
        val api = manager.getDocument(signature)!!
        val impl = manager.getDocument(source)!!
        assertEquals(1, problems(source).size)
        WriteCommandAction.runWriteCommandAction(myFixture.project) { api.setText("let privateHelper: int") }
        manager.commitDocument(api)
        assertTrue(problems(source).isEmpty())
        WriteCommandAction.runWriteCommandAction(myFixture.project) { impl.setText("let other = 1") }
        manager.commitDocument(impl)
        assertTrue(problems(source).single().descriptionTemplate.endsWith(": privateHelper"))
        assertTrue(FileDocumentManager.getInstance().isDocumentUnsaved(api))
        assertTrue(FileDocumentManager.getInstance().isDocumentUnsaved(impl))
    }

    @Test
    fun `adding arbitrary private helpers never changes the missing public names`() {
        val seed = 109
        val random = Random(seed)
        repeat(24) { index ->
            val names = (0..6).map { "value$it" }
            val exposed = names.filter { random.nextBoolean() }
            val defined = names.filter { random.nextBoolean() }
            val expected = exposed - defined.toSet()
            val helpers = List(random.nextInt(1, 6)) { "helper$it" }
            val source =
                myFixture.addFileToProject(
                    "Case$index.res",
                    (defined + helpers).shuffled(random).joinToString("\n") { "let $it = 1" },
                )
            myFixture.addFileToProject("Case$index.resi", exposed.joinToString("\n") { "let $it: int" })
            val actual = problems(source).flatMap { it.descriptionTemplate.substringAfter(": ").split(", ") }
            val example = "seed=$seed case=$index declared=$exposed implemented=$defined helpers=$helpers"
            assertEquals(expected, actual, example)
        }
    }
}
