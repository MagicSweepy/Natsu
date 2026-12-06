package dev.natsu.syntax

data class NamedTypeAST(val name: QualifiedName, val arguments: List<TypeAST>, override val span: Span) : TypeAST

data class FunctionTypeAST(val params: List<TypeAST>,
                           val result: TypeAST,
                           val effect: EffectAnnotation?,
                           override val span: Span) : TypeAST

data class TupleTypeAST(val elements: List<TypeAST>, override val span: Span, ) : TypeAST

data class UnitTypeAST(override val span: Span) : TypeAST

data class WildcardTypeAST(override val span: Span) : TypeAST

data class TypeLambdaAST(val params: List<TypeParam>, val body: TypeAST, override val span: Span) : TypeAST

data class ByNeedTypeAST(val type: TypeAST, override val span: Span) : TypeAST