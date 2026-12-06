package dev.natsu.syntax

data class ModuleAST(val namespace: NamespaceDecl?,
                     val usings: List<UsingDecl>,
                     val declarations: List<Decl>,
                     override val span: Span) : ASTNode