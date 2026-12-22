package com.nodus.app

import androidx.compose.ui.graphics.Color
import com.nodus.app.logic.canonicalLanguage
import com.nodus.app.logic.codeLines
import com.nodus.app.logic.extensionFor
import com.nodus.app.logic.hasMachineCode
import com.nodus.app.logic.languageOf
import com.nodus.app.logic.sameLanguage
import com.nodus.app.ui.Palette
import com.nodus.app.ui.expandTabs
import com.nodus.app.ui.highlight
import com.nodus.app.ui.highlightLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {
    /** 토큰마다 기대하는 색을 적는다. 토큰은 코드에서 처음 나오는 자리로 찾는다. */
    private fun check(language: String, code: String, vararg expected: Pair<String, Color>) {
        val spans = highlight(code, language).spanStyles
        for ((token, color) in expected) {
            val at = code.indexOf(token)
            assertTrue("$language: $token 없음", at >= 0)
            val span = spans.firstOrNull { it.start <= at && at + token.length <= it.end }
            assertEquals("$language: $token", color, span?.item?.color)
        }
    }

    @Test
    fun rust() = check(
        "rust,ignore",
        "#[derive(Debug)]\nimpl<'a> Foo<'a> { fn pick<T>(x: &'b str, c: char) -> i32 { println!(\"a\\\n b\"); let q = r#\"a \"in\" b\"#; " +
            "loop { if c == 'z' { return 0xffu8 } } } } // 끝",
        "#[derive(Debug)]" to Palette.Attribute, "impl" to Palette.Keyword, "'a" to Palette.Type, "fn" to Palette.Keyword,
        "pick" to Palette.Function, "'b" to Palette.Type, "str" to Palette.Type, "i32" to Palette.Type, "println!" to Palette.Function,
        "\"a\\\n b\"" to Palette.Literal, "r#\"a \"in\" b\"#" to Palette.Literal, "loop" to Palette.Control, "'z'" to Palette.Literal,
        "0xffu8" to Palette.Number, "// 끝" to Palette.Comment,
    )

    @Test
    fun assemblyOfAnyCpu() {
        check(
            "x86_64", "main:\n\tMOV rax, 0x10 ; c\n\tvfmadd231ps ymm0, ymm1, ymm2\n.L3:\n\tjmp .L4",
            "main" to Palette.Function, "MOV" to Palette.Keyword, "rax" to Palette.Variable, "; c" to Palette.Comment,
            "vfmadd231ps" to Palette.Keyword, ".L3" to Palette.Function, ".L4" to Palette.Function,
        )
        check(
            "aarch64", ".global f\nf:\n  ldr x0, [sp, #16]\n  mov w1, #0x20 // c\n  paciasp",
            ".global" to Palette.Control, "ldr" to Palette.Keyword, "#16" to Palette.Number, "#0x20" to Palette.Number,
            "// c" to Palette.Comment, "paciasp" to Palette.Keyword,
        )
        check("mips", "  addiu \$sp, \$sp, -32\n  sw \$ra, 28(\$sp) # save", "addiu" to Palette.Keyword, "sw" to Palette.Keyword, "# save" to Palette.Comment)
        check("riscv", "loop: addi a0, a0, 1\n  ecall", "loop" to Palette.Function, "addi" to Palette.Keyword, "ecall" to Palette.Keyword)
        check("objdump", "  400580:\ta9bf7bfd \tpaciasp\tx29\n  40113e:\te8 fd fe ff ff       \tvzeroall ",
            "400580" to Palette.Number, "a9bf7bfd" to Palette.Number, "paciasp" to Palette.Keyword, "e8" to Palette.Number, "vzeroall" to Palette.Keyword)
        check("gdb", "=> 0x0000000000401136 <+4>:\tsub    rsp,0x10", "0x0000000000401136" to Palette.Number, "sub" to Palette.Keyword, "0x10" to Palette.Number)
        check("gas", "  movl \$5, %eax # x", "movl" to Palette.Keyword, "\$5" to Palette.Number, "%eax" to Palette.Variable, "# x" to Palette.Comment)
    }

    @Test
    fun commentsOfEachLanguage() {
        val samples = mapOf(
            "sql" to "-- c", "lua" to "--[[ a\nb ]]", "haskell" to "{- a\nb -}", "ada" to "-- c", "vhdl" to "-- c",
            "lisp" to "; c", "clojure" to "; c", "scheme" to "; c", "llvm" to "; c", "wat" to ";; c", "ini" to "; c",
            "matlab" to "% c", "latex" to "% c", "erlang" to "% c", "prolog" to "% c", "ocaml" to "(* a\nb *)", "fsharp" to "// c",
            "pascal" to "{ a\nb }", "fortran" to "! c", "vb" to "' c", "batch" to "REM c", "powershell" to "<# a\nb #>",
            "bash" to "# c", "ruby" to "# c", "perl" to "# c", "r" to "# c", "yaml" to "# c", "toml" to "# c", "makefile" to "# c",
            "dockerfile" to "# c", "cmake" to "# c", "elixir" to "# c", "julia" to "#= a\nb =#", "php" to "# c", "go" to "// c",
            "zig" to "// c", "swift" to "/* a\nb */", "css" to "/* a\nb */", "html" to "<!-- a\nb -->", "verilog" to "// c",
            "solidity" to "// c", "nim" to "# c", "tcl" to "# c", "nix" to "# c", "java" to "// c", "csharp" to "// c",
            "dart" to "// c", "scala" to "// c", "unknownlang" to "# c",
        )
        for ((language, comment) in samples) check(language, "$comment\nx", comment to Palette.Comment)
    }

    @Test
    fun marksThatAreNotCommentsOrStrings() {
        check("bash", "n=\$# ; echo \${x#a} if", "\$#" to Palette.Attribute, "echo" to Palette.Keyword, "if" to Palette.Control)
        check("css", "a { background: url(http://x.y/z); color: #fff; }", "color" to Palette.Attribute, "#fff" to Palette.Number)
        check("haskell", "f' x' = case x' of", "case" to Palette.Control)
        check("ocaml", "let f (x : 'a) = match x with", "'a" to Palette.Type, "match" to Palette.Control)
        check("verilog", "assign x = 8'hFF; wire y;", "8'hFF" to Palette.Number, "wire" to Palette.Type)
        check("matlab", "y = x'; if z'", "if" to Palette.Control)
        check("cpp", "int n = 1'000'000; int val = 'a';", "1'000'000" to Palette.Number, "val" to Palette.Variable, "'a'" to Palette.Literal)
        check("sql", "select name from users where x = 'it''s'", "select" to Palette.Control, "'it''s'" to Palette.Literal)
        check("json", "{\"a\": \"b\"}", "\"a\"" to Palette.Attribute, "\"b\"" to Palette.Literal)
        check("diff", "@@ -1 +1 @@\n-old\n+new", "-old" to Palette.Error, "+new" to Palette.Literal)
        check("lisp", "(defun sq (x) (mul x x))", "defun" to Palette.Keyword, "mul" to Palette.Function)
        check("go", "func main() { defer f() }", "func" to Palette.Keyword, "main" to Palette.Function, "defer" to Palette.Control)
        check("yaml", "key: it's # c", "key" to Palette.Attribute, "# c" to Palette.Comment)
    }

    @Test
    fun namesAndExtensions() {
        assertEquals("cpp", canonicalLanguage("C++"))
        assertEquals("rust", canonicalLanguage("rs"))
        assertEquals("asm", canonicalLanguage("S"))
        assertEquals("python", canonicalLanguage("{.python}"))
        assertEquals("brainfuck", canonicalLanguage("brainfuck"))
        val files = mapOf("rust" to "rs", "haskell" to "hs", "assembly" to "asm", "x86_64" to "asm", "go" to "go", "sql" to "sql",
            "svg" to "svg", "console" to "sh", "text" to "txt", "" to "txt", "csharp" to "cs", "../x" to "txt", "c" to "c")
        for ((language, extension) in files) assertEquals(language, extension, extensionFor(language))
        assertEquals("dockerfile", languageOf("a/Dockerfile"))
        assertEquals("cmake", languageOf("CMakeLists.txt"))
        for ((path, language) in listOf("src/exploit.cc" to "cpp", "boot.S" to "nasm", "Makefile" to "makefile", "ci.yaml" to "yaml", "a.py" to "python")) {
            assertTrue(path, sameLanguage(path, "artifact." + extensionFor(language)))
        }
        assertFalse(sameLanguage("a.py", "b.c"))
    }

    @Test
    fun koreanNextToCode() {
        for ((language, code, token) in listOf(
            Triple("c", "main은 x", "main"), Triple("asm", "  mov eax, 0x10을 더함", "0x10"), Triple("", "주소는 0x401136입니다", "0x401136"),
        )) {
            val span = highlight(code, language).spanStyles.first { it.start == code.indexOf(token) }
            assertEquals(code, code.indexOf(token) + token.length, span.end)
        }
        check("python", "변수1 = 3", "변수1" to Palette.Variable, "3" to Palette.Number)
    }

    @Test
    fun stringsCloseAtTheRightQuote() {
        check("c", "f(\"a\\\"b\", \"\\\\\", x, \"\", y)", "\"a\\\"b\"" to Palette.Literal, "\"\\\\\"" to Palette.Literal, "x" to Palette.Variable, "y" to Palette.Variable)
        check("python", "a = 'it\\'s' + '' + b", "'it\\'s'" to Palette.Literal, "b" to Palette.Variable)
        check("rust", "let s = \"a\\\\\"; let t = \"b\\\"\n c\"; z", "\"a\\\\\"" to Palette.Literal, "\"b\\\"\n c\"" to Palette.Literal, "z" to Palette.Variable)
        check("powershell", "\$a = \"x`\"y\"; Get-Item", "\"x`\"y\"" to Palette.Literal, "Get-Item" to Palette.Function)
        check("bash", "echo \"a\\\"b\" 'c' d", "\"a\\\"b\"" to Palette.Literal, "'c'" to Palette.Literal, "d" to Palette.Variable)
    }

    @Test
    fun colorsAfterLongParts() {
        for (long in listOf("\"${"x".repeat(60_000)}\"", "\"${"\\x41".repeat(30_000)}\"", "/*${" y".repeat(40_000)}*/", "z".repeat(60_000))) {
            val code = "$long; return 1"
            val last = highlightLines(code, "c").single().spanStyles.last()
            assertEquals(Palette.Number, last.item.color)
        }
    }

    @Test
    fun hidesMachineCode() {
        val dump = "0000000000401136 <main>:\n  401136:\t55                   \tpush   rbp\n  401137:\t48 b8 88 77 66 55 44 \tmovabs rax,0x1\n" +
            "  40113e:\t33 22 11 \n  400580:\ta9bf7bfd \tstp\tx29, x30\n  8000:\tb580      \tpush\t{r7, lr}\n  401150:   c3   ret"
        assertTrue(hasMachineCode(dump))
        val lines = codeLines(dump, hideMachineCode = true)
        assertEquals(listOf(1, 2, 3, 5, 6, 7), lines.map { it.number })
        assertEquals(
            listOf("0000000000401136 <main>:", "  401136:  push   rbp", "  401137:  movabs rax,0x1", "  400580:  stp\tx29, x30", "  8000:  push\t{r7, lr}", "  401150:  ret"),
            lines.map { it.text },
        )
        assertEquals(dump, codeLines(dump, hideMachineCode = false).joinToString("\n") { it.text })
        for (other in listOf("=> 0x401136 <+4>:\tsub    rsp,0x10", "main:\n  mov eax, 1", "  401136: db 0x90", "a: 10", "  401136:\tadd    eax,1")) {
            assertFalse(other, hasMachineCode(other))
        }
    }

    @Test
    fun alignsTabs() {
        assertEquals("a       b\n        c", expandTabs("a\tb\n\tc", "asm"))
        assertEquals("    ab  c", expandTabs("\tab\tc", "go"))
        assertEquals("a:\n\tb", expandTabs("a:\n\tb", "make"))
    }

    /** 어떤 언어든 규칙이 컴파일되고, 잘린 코드나 긴 코드에서도 멈추지 않으며, 글자가 바뀌지 않아야 한다. */
    @Test
    fun everyLanguageHandlesHardInput() {
        val languages = ("asm rust c cpp python verilog css json php bash perl hcl dockerfile powershell yaml toml ini ruby julia cmake sql " +
            "lua haskell ada lisp llvm latex matlab ocaml fsharp pascal fortran vb batch html diff go javascript unknown").split(" ") + ""
        val inputs = listOf("\"", "'", "`", "/* ", "(*", "{-", "r#\"", "\"\"\"", "\\", "[[", "<#", "a".repeat(50_000), "\"" + "\\\"".repeat(25_000),
            "'" + "x".repeat(40_000), " ".repeat(20_000), "a ".repeat(20_000), "\t".repeat(20_000), "%$#@!&".repeat(5_000), "가나다 'x'\r\n".repeat(3_000))
        for (language in languages) for (input in inputs) {
            val start = System.nanoTime()
            assertEquals(input, highlight(input, language).text)
            assertEquals(input, highlightLines(input, language).joinToString("\n") { it.text })
            val millis = (System.nanoTime() - start) / 1_000_000
            assertTrue("$language: ${input.take(8)} ${millis}ms", millis < 2_000)
        }
    }
}
