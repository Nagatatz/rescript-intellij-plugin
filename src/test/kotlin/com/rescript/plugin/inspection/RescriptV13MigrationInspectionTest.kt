package com.rescript.plugin.inspection

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RescriptV13MigrationInspectionTest {
    @Test
    fun `only known equivalents get a direct fix`() {
        val text =
            """
            let log = Js.log2
            let nested = Belt.Array.get
            let f = Belt.Array.map
            let x = Belt.Option.getExn
            let j = Js.Json.parseExn
            let rx = %re("/hello/i")
            let unsafe = %re("/a\\d/g")
            let stop = () => %debugger
            let stop2 = () => %debugger()
            """.trimIndent()
        assertEquals(
            listOf("Console.log2", null, null, null, null, "/hello/i", null, "debugger()", "debugger()"),
            RescriptV13MigrationInspection.issues(text, false).map { it.replacement },
        )
    }

    @Test
    fun `ignore comments strings qualified names shadowed modules and regex literals`() {
        val text =
            """
            module Js = Local
            Js.log(1)
            Other.Belt.Array.map(xs, fn)
            /* %re("/hello/") */
            let s = "Belt.Array.map"
            let t = `Belt.Array.map`
            let pattern = /Belt.Array.map/
            let remainder = 13 %re(4)
            """.trimIndent()
        assertTrue(RescriptV13MigrationInspection.issues(text, false).isEmpty())
    }
}
