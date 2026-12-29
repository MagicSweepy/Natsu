package dev.natsu.syntax

data class NamespaceDecl(val name: QualifiedName, override val span: Span) : ASTNode

data class UsingDecl(val path: QualifiedName,
                     val wildcard: Boolean,
                     val names: List<String>,
                     override val span: Span) : ASTNode

data class FunctionDecl(val modifiers: Modifiers,
                        val name: String,
                        val typeParams: List<TypeParam>,
                        val params: List<Parameter>,
                        val returnType: TypeAST?,
                        val effect: EffectAnnotation?,
                        val body: Expr?,
                        val receiverType: TypeAST?,
                        override val span: Span) : Decl

data class LetDecl(val modifiers: Modifiers,
                   val name: String,
                   val type: TypeAST?,
                   val initializer: Expr?,
                   val byHandler: StateHandler?,
                   val isTopLevel: Boolean,
                   override val span: Span,
                   val pattern: Pattern? = null) : Decl

data class EffectDecl(val name: String,
                      val typeParams: List<TypeParam>,
                      val operations: List<OperationDecl>,
                      override val span: Span) : Decl

data class OperationDecl(val name: String,
                         val params: List<Parameter>,
                         val returnType: TypeAST,
                         override val span: Span) : ASTNode

data class TraitDecl(val modifiers: Modifiers,
                     val name: String,
                     val typeParams: List<TypeParam>,
                     val parents: List<ParentRef>,
                     val members: List<Decl>,
                     override val span: Span,
                     val selfAlias: String? = null) : Decl

data class ClassDecl(val modifiers: Modifiers,
                     val name: String,
                     val typeParams: List<TypeParam>,
                     val constructorVisibility: Visibility,
                     val hasConstructorParameterList: Boolean,
                     val params: List<Parameter>,
                     val parents: List<ParentRef>,
                     val members: List<Decl>,
                     override val span: Span,
                     val selfAlias: String? = null) : Decl

data class ObjectDecl(val modifiers: Modifiers,
                      val name: String,
                      val parents: List<ParentRef>,
                      val members: List<Decl>,
                      override val span: Span,
                      val selfAlias: String? = null) : Decl

data class ExposeDecl(val modifiers: Modifiers,
                      val name: String,
                      val typeParams: List<TypeParam>,
                      val hasParameterList: Boolean,
                      val params: List<Parameter>,
                      val type: TypeAST,
                      val members: List<Decl>,
                      override val span: Span) : Decl

data class EnumDecl(val modifiers: Modifiers,
                    val name: String,
                    val typeParams: List<TypeParam>,
                    val parents: List<ParentRef>,
                    val cases: List<CaseDecl>,
                    val members: List<Decl>,
                    override val span: Span,
                    val selfAlias: String? = null) : Decl

data class CaseDecl(val name: String,
                    val fields: List<Field>,
                    override val span: Span) : ASTNode