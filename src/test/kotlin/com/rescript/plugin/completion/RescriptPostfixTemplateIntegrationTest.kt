package com.rescript.plugin.completion

import com.intellij.codeInsight.template.impl.LiveTemplateCompletionContributor
import com.intellij.openapi.project.Project
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Exercises actual Tab expansion and completion in a ReScript editor. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptPostfixTemplateIntegrationTest {
    @Suppress("unused")
    private lateinit var myFixture: CodeInsightTestFixture

    @Suppress("unused")
    private lateinit var project: Project

    private fun expandByTab(
        before: String,
        expected: String,
    ) {
        myFixture.configureByText("Demo.res", before)
        myFixture.type("\t")
        myFixture.checkResult(expected)
    }

    @Test
    fun `expands log postfix template`() {
        expandByTab("let x = foo.log<caret>", "let x = Console.log(foo)<caret>")
    }

    @Test
    fun `expands switch postfix template`() {
        expandByTab("let x = foo.switch<caret>", "let x = switch foo { | _ => <caret>}")
    }

    @Test
    fun `expands pipe postfix template`() {
        expandByTab("let x = foo.pipe<caret>", "let x = foo-><caret>")
    }

    @Test
    fun `expands some postfix template`() {
        expandByTab("let x = foo.some<caret>", "let x = Some(foo)<caret>")
    }

    @Test
    fun `expands ok postfix template`() {
        expandByTab("let x = foo.ok<caret>", "let x = Ok(foo)<caret>")
    }

    @Test
    fun `expands error postfix template`() {
        expandByTab("let x = foo.error<caret>", "let x = Error(foo)<caret>")
    }

    @Test
    fun `expands ignore postfix template`() {
        expandByTab("let x = foo.ignore<caret>", "let x = foo->ignore<caret>")
    }

    @Test
    fun `expands promise postfix template`() {
        expandByTab(
            "let x = foo.promise<caret>",
            "let x = foo->Promise.then(result => {\n  <caret>\n})",
        )
    }

    @Test
    fun `expands await postfix template`() {
        expandByTab("let x = foo.await<caret>", "let x = await foo<caret>")
    }

    @Test
    fun `does not crash when an earlier dot exists in the file`() {
        expandByTab(
            "let a = Obj.field\nlet x = foo.log<caret>",
            "let a = Obj.field\nlet x = Console.log(foo)<caret>",
        )
    }

    @Test
    fun `expands dotted member expression`() {
        expandByTab("let x = foo.bar.log<caret>", "let x = Console.log(foo.bar)<caret>")
    }

    @Test
    fun `expands function call with string containing dot`() {
        expandByTab("let x = foo(1, \"a.b\").log<caret>", "let x = Console.log(foo(1, \"a.b\"))<caret>")
    }

    @Test
    fun `does not rewrite a key inside an escaped identifier`() {
        myFixture.configureByText("Demo.res", """let \"foo.log<caret>" = 1""")
        myFixture.type("\t")
        val text = myFixture.editor.document.text
        assertTrue(text.startsWith("""let \"foo.log"""), text)
        assertTrue(text.endsWith("\" = 1"), text)
    }

    @Test
    fun `expands a complete escaped member`() {
        expandByTab(
            """let x = Infix.\"<<".log<caret>""",
            """let x = Console.log(Infix.\"<<")<caret>""",
        )
    }

    @Test
    fun `expands a completed string literal with an embedded dot`() {
        expandByTab("let x = \"a.b\".log<caret>", "let x = Console.log(\"a.b\")<caret>")
    }

    @Test
    fun `expands chains starting with a string in and outside a call`() {
        for (expr in listOf("\"a.b\"->String.trim", "f(\"a.b\"->String.trim)")) {
            expandByTab("let x = $expr.log<caret>", "let x = Console.log($expr)<caret>")
        }
    }

    @Test
    fun `expands parenthesized expression`() {
        expandByTab("let x = (a + b).log<caret>", "let x = Console.log((a + b))<caret>")
    }

    @Test
    fun `expands array index expression`() {
        expandByTab("let x = arr[0].log<caret>", "let x = Console.log(arr[0])<caret>")
    }

    @Test
    fun `expands pipe chain expression`() {
        expandByTab(
            "let x = items->Array.map(f).log<caret>",
            "let x = Console.log(items->Array.map(f))<caret>",
        )
    }

    @Test
    fun `expands nested calls and indices without changing adjacent declarations`() {
        expandByTab(
            "let a = Obj.field\nlet x = foo(arr[bar(0)]).log<caret>\nlet b = 2",
            "let a = Obj.field\nlet x = Console.log(foo(arr[bar(0)]))<caret>\nlet b = 2",
        )
    }

    @Test
    fun `keeps a preceding statement separate from a grouped expression or array`() {
        for (expr in listOf("(bar)", "[bar]")) {
            expandByTab(
                "let a = foo\n$expr.log<caret>",
                "let a = foo\nConsole.log($expr)<caret>",
            )
        }
    }

    @Test
    fun `keeps indented multiline chains intact`() {
        val expr = "foo\n  ->bar\n  ->baz"
        expandByTab("let x = $expr.log<caret>", "let x = Console.log($expr)<caret>")
    }

    @Test
    fun `accepts a zero argument call before a member key`() {
        expandByTab("let x = f(g().bar).log<caret>", "let x = Console.log(f(g().bar))<caret>")
    }

    @Test
    fun `leaves malformed chains and unbalanced expressions intact`() {
        val malformed =
            listOf(
                "let a = (foo\nlet b = bar)",
                "let x = foo([x)]",
                "let x = .foo",
                "let x = ->foo",
                "let x = \"unterminated",
                "let x = \"escaped\\\"",
                "let a = foo\n.bar",
                "let a = foo\n->bar",
                "let a = foo\n|>bar",
                "let a = foo\n\n  ->bar",
                "let x = foo(.bar)",
                "let x = foo(bar->)",
                "let x = foo(bar->())",
                "let x = foo(().bar)",
                "let x = bar->()",
                "let x = ().bar",
                "let x = foo(bar. )",
                "let x = foo([bar |> , baz])",
                "let x = foo(bar, ->baz)",
                "let x = foo([x, |>bar])",
            )
        for (source in malformed) {
            val before = "$source.log"
            myFixture.configureByText("Demo.res", "$before<caret>")
            myFixture.type("\t")
            // The ordinary Tab handler may add trailing whitespace.
            val after = myFixture.editor.document.text
            assertEquals(before, after.trimEnd(), source)
        }
    }

    @Test
    fun `expands Some constructor expression`() {
        expandByTab("let x = Some(x).log<caret>", "let x = Console.log(Some(x))<caret>")
    }

    @Test
    fun `expands escaped member calls and nested mixed delimiters`() {
        expandByTab(
            """let x = Infix.\"<<"(arr[0], {value: f(1)}).log<caret>""",
            """let x = Console.log(Infix.\"<<"(arr[0], {value: f(1)}))<caret>""",
        )
    }

    @Test
    fun `does not consume a preceding statement as a callable prefix`() {
        expandByTab(
            "let previous = value\n(a + b).log<caret>",
            "let previous = value\nConsole.log((a + b))<caret>",
        )
    }

    @Test
    fun `expands a list literal through a multiline pipe`() {
        expandByTab(
            "let x = list{1, 2}\n  ->List.map(f).log<caret>",
            "let x = Console.log(list{1, 2}\n  ->List.map(f))<caret>",
        )
    }

    @Test
    fun `keeps dictionary and polymorphic variant prefixes with dollar identifiers`() {
        for (expr in listOf("dict{\"answer\": \$value}", "#Result(\$value)")) {
            expandByTab("let x = $expr.log<caret>", "let x = Console.log($expr)<caret>")
        }
    }

    @Test
    fun `rejects unmatched delimiters and incomplete chains`() {
        for (expression in listOf("f(a[0)", "f([)])", "arr[0]]", "bad).field", ".field")) {
            val text = "let x = $expression"
            val file = myFixture.configureByText("Demo.res", text)
            assertNull(findExpressionRange(requireNotNull(file.findElementAt(text.lastIndex))), expression)
        }
    }

    @Test
    fun `does not expand inside a comment`() {
        myFixture.configureByText("Demo.res", "// foo.log<caret>")
        myFixture.type("\t")
        val text = myFixture.editor.document.text
        assertFalse(text.contains("Console.log"), "Should not expand inside a comment, got: $text")
    }

    @Test
    fun `does not expand inside a string`() {
        myFixture.configureByText("Demo.res", "let x = \"foo.log<caret>\"")
        myFixture.type("\t")
        val text = myFixture.editor.document.text
        assertFalse(text.contains("Console.log"), "Should not expand inside a string, got: $text")
    }

    @Test
    fun `does not expand after equals sign`() {
        myFixture.configureByText("Demo.res", "let x = .some<caret>")
        myFixture.type("\t")
        val text = myFixture.editor.document.text
        assertFalse(text.contains("Some("), "Should not expand postfix template after '=', got: $text")

        myFixture.configureByText("Demo.res", "let x = .log<caret>")
        myFixture.type("\t")
        val logText = myFixture.editor.document.text
        assertTrue(
            logText.startsWith("let x = ."),
            "Postfix '.log' should not consume '.' after '=', got: $logText",
        )
    }

    @Test
    fun `shows postfix templates in basic completion after dot`() {
        LiveTemplateCompletionContributor.setShowTemplatesInTests(true, myFixture.testRootDisposable)
        myFixture.configureByText("Demo.res", "let x = foo.<caret>")
        myFixture.completeBasic()
        val lookups = myFixture.lookupElementStrings
        assertNotNull(lookups)
        val expected = listOf("log", "switch", "pipe", "some", "ok", "error", "ignore", "promise", "await")
        for (key in expected) {
            assertTrue(
                lookups!!.any { it == key || it == ".$key" },
                "Expected postfix template '$key' in completion lookups, got: $lookups",
            )
        }
    }

    @Test
    fun `shows matching postfix template in basic completion for prefix`() {
        LiveTemplateCompletionContributor.setShowTemplatesInTests(true, myFixture.testRootDisposable)
        myFixture.configureByText("Demo.res", "let x = foo.sw<caret>")
        val elements = myFixture.completeBasic()
        val lookups = myFixture.lookupElementStrings ?: elements?.map { it.lookupString }
        val text = myFixture.editor.document.text
        assertTrue(
            text.contains("switch foo") || (lookups != null && lookups.any { it == "switch" || it == ".switch" }),
            "Expected 'switch' postfix completion, lookups=$lookups, text=$text",
        )
    }
}
