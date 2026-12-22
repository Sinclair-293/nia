package com.nodus.app.logic

/** 한 줄에 언어 하나. 대표 이름, 저장할 때 쓰는 확장자, 같은 언어를 가리키는 다른 이름과 확장자 순서다. */
private val TABLE = """
    asm asm nasm masm fasm yasm gas assembly assembler x86 x86asm x86_64 x64 amd64 i386 intel att arm armasm arm64 aarch64 thumb mips mipsasm riscv riscv64 ppc powerpc avr s gdb pwndbg gef objdump disassembly disasm
    llvm ll llvmir llvm-ir
    wat wat wast wasm
    c c h
    cpp cpp c++ cc cxx hpp hh hxx ino arduino
    objectivec m objc objective-c obj-c mm
    cuda cu
    opencl cl
    rust rs
    go go golang
    zig zig
    java java
    kotlin kt kts
    scala scala sc
    groovy groovy gradle
    csharp cs c# dotnet
    fsharp fs f# fsi fsx
    swift swift
    dart dart
    javascript js mjs cjs jsx node threejs
    typescript ts tsx mts cts
    php php php3 phtml
    solidity sol
    proto proto protobuf
    glsl glsl vert frag hlsl wgsl
    verilog v sv systemverilog vh
    json json jsonc json5 jsonl
    css css
    scss scss sass less
    python py py3 python3 pyi pyw sage gyp
    ruby rb gemfile rakefile
    perl pl pm
    r r rscript
    julia jl
    elixir ex exs
    nim nim
    crystal cr
    gdscript gd
    bash sh shell zsh ksh fish shellscript
    powershell ps1 pwsh psm1 ps
    batch bat cmd dos
    yaml yml
    toml toml
    ini ini cfg conf env properties editorconfig gitconfig
    hcl tf terraform
    nix nix
    makefile mk make gnumakefile
    cmake cmake cmakelists.txt
    dockerfile dockerfile docker containerfile
    awk awk
    tcl tcl
    graphql graphql gql
    yara yar
    sql sql mysql postgresql postgres pgsql plsql tsql sqlite
    lua lua luau
    haskell hs lhs purescript
    elm elm
    ada adb ads
    vhdl vhd
    lisp lisp commonlisp common-lisp elisp emacs-lisp el lsp
    scheme scm racket rkt
    clojure clj cljs edn
    erlang erl hrl
    matlab matlab octave
    latex tex
    prolog prolog
    ocaml ml mli
    pascal pas delphi dpr
    fortran f90 f f77 f95 f03 f08
    vb vb vbnet visualbasic vba vbs vbscript basic bas
    html html htm xhtml
    xml xml xsl xsd plist svg
    vue vue svelte
    diff diff patch
    markdown md mdown
    text txt plaintext plain output log
    console sh terminal
""".trim().lines().map { it.trim().split(' ') }

private val BY_NAME = TABLE.flatMap { row -> row.map { it to row } }.reversed().toMap()

/** 코드 블록에 적힌 이름이나 파일 확장자를 대표 이름으로 바꾼다. 모르는 이름은 그대로 돌려준다. */
fun canonicalLanguage(name: String): String {
    // ```rust,ignore 나 ```{.python} 처럼 옵션이 붙은 이름도 받는다.
    val key = name.trim().lowercase().trimStart('{', '.').takeWhile { it !in ",{}:; \t" }
    return BY_NAME[key]?.first() ?: key
}

/** 저장할 파일의 확장자. 모르는 언어의 이름이 확장자로 쓸 만하면 그대로 쓰고, 아니면 txt로 한다. */
fun extensionFor(language: String): String {
    val name = canonicalLanguage(language)
    if (language == "svg") return "svg"
    return BY_NAME[name]?.get(1) ?: name.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "txt"
}
