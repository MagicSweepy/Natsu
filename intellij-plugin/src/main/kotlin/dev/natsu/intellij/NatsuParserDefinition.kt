package dev.natsu.intellij

import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.lexer.Lexer
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet
import dev.natsu.source.SourceFile
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.BlockStatement
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CaseDecl
import dev.natsu.syntax.CatchExpr
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.InfixExpr
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.Span
import dev.natsu.syntax.Syntax
import dev.natsu.syntax.ThrowExpr
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.UnaryExpr

class NatsuParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = NatsuHighlightLexer()

    override fun createParser(project: Project?): PsiParser = NatsuParser()

    override fun getFileNodeType(): IFileElementType = NatsuElementTypes.FILE

    override fun getWhitespaceTokens(): TokenSet = TokenSet.EMPTY

    override fun getCommentTokens(): TokenSet = TokenSet.EMPTY

    override fun getStringLiteralElements(): TokenSet = TokenSet.EMPTY

    override fun createElement(node: ASTNode): PsiElement = ASTWrapperPsiElement(node)

    override fun createFile(viewProvider: FileViewProvider): PsiFile = NatsuPsiFile(viewProvider)
}

private data class DeclarationNode(val type: IElementType,
                                  val span: Span,
                                  val children: List<DeclarationNode> = emptyList())

private class NatsuParser : PsiParser {
    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        val source = SourceFile("parse.nat", builder.originalText.toString())
        val module = Syntax.parse(source).module
        val nodes = arrayListOf<DeclarationNode>()
        module.namespace?.let {
            nodes.add(DeclarationNode(NatsuElementTypes.NAMESPACE, it.span))
        }
        module.declarations.forEach { nodes.add(declarationNode(it)) }

        val fileMarker = builder.mark()
        nodes.forEach { parseNode(builder, it) }
        while (!builder.eof()) builder.advanceLexer()
        fileMarker.done(root)
        return builder.treeBuilt
    }

    private fun parseNode(builder: PsiBuilder, node: DeclarationNode) {
        while (!builder.eof() && builder.currentOffset < node.span.start) builder.advanceLexer()
        val marker = builder.mark()
        var childIndex = 0
        while (!builder.eof() && builder.currentOffset < node.span.end) {
            val child = node.children.getOrNull(childIndex)
            if (child != null &&
                builder.currentOffset >= child.span.start &&
                child.span.end <= node.span.end
            ) {
                parseNode(builder, child)
                childIndex++
            } else {
                builder.advanceLexer()
            }
        }
        marker.done(node.type)
    }

    private fun declarationNode(declaration: Decl): DeclarationNode = when (declaration) {
        is FunctionDecl -> DeclarationNode(
            NatsuElementTypes.FUNCTION,
            declaration.span,
            listOfNotNull(declaration.body?.let(::expressionNode)),
        )
        is LetDecl -> DeclarationNode(
            NatsuElementTypes.VALUE,
            declaration.span,
            listOfNotNull(
                declaration.initializer?.let(::expressionNode),
                declaration.byHandler?.initial?.let(::expressionNode),
            ),
        )
        is EffectDecl -> DeclarationNode(
            NatsuElementTypes.EFFECT,
            declaration.span,
            declaration.operations.map { DeclarationNode(NatsuElementTypes.OPERATION, it.span) },
        )
        is TraitDecl -> DeclarationNode(
            NatsuElementTypes.TRAIT,
            declaration.span,
            declaration.members.map(::declarationNode),
        )
        is ClassDecl -> DeclarationNode(
            NatsuElementTypes.CLASS,
            declaration.span,
            declaration.members.map(::declarationNode),
        )
        is ObjectDecl -> DeclarationNode(
            NatsuElementTypes.OBJECT,
            declaration.span,
            declaration.members.map(::declarationNode),
        )
        is ExposeDecl -> DeclarationNode(
            NatsuElementTypes.EXPOSE,
            declaration.span,
            declaration.members.map(::declarationNode),
        )
        is EnumDecl -> DeclarationNode(
            NatsuElementTypes.ENUM,
            declaration.span,
            declaration.cases.map { caseNode(it) } + declaration.members.map(::declarationNode),
        )
    }

    private fun caseNode(case: CaseDecl): DeclarationNode =
        DeclarationNode(NatsuElementTypes.ENUM_CASE, case.span)

    private fun statementNode(statement: BlockStatement): DeclarationNode = when (statement) {
        is ExprStatement -> expressionNode(statement.expression)
        is DeclStatement -> declarationNode(statement.declaration)
    }

    private fun expressionNode(expression: Expr): DeclarationNode = when (expression) {
        is BlockExpr -> DeclarationNode(
            NatsuElementTypes.BLOCK,
            expression.span,
            expression.statements.map(::statementNode),
        )
        is IfExpr -> {
            val children = arrayListOf(expressionNode(expression.condition), expressionNode(expression.thenBranch))
            expression.elseBranch?.let { children.add(expressionNode(it)) }
            DeclarationNode(NatsuElementTypes.IF, expression.span, children)
        }
        is LambdaExpr -> DeclarationNode(
            NatsuElementTypes.LAMBDA,
            expression.span,
            listOf(expressionNode(expression.body)),
        )
        is HandleExpr -> DeclarationNode(
            NatsuElementTypes.HANDLE,
            expression.span,
            listOf(expressionNode(expression.action)) + expression.clauses.map { clause ->
                DeclarationNode(
                    NatsuElementTypes.HANDLER_CLAUSE,
                    clause.span,
                    listOf(expressionNode(clause.body)),
                )
            },
        )
        is MatchExpr -> DeclarationNode(
            NatsuElementTypes.MATCH,
            expression.span,
            listOf(expressionNode(expression.scrutinee)) + expression.branches.map { branch ->
                DeclarationNode(
                    NatsuElementTypes.MATCH_BRANCH,
                    branch.span,
                    listOfNotNull(branch.guard, branch.body).map(::expressionNode),
                )
            },
        )
        is CallExpr -> DeclarationNode(
            NatsuElementTypes.CALL,
            expression.span,
            listOf(expressionNode(expression.callee)) + expression.arguments.map { expressionNode(it.value) },
        )
        is BinaryExpr -> DeclarationNode(
            NatsuElementTypes.BINARY,
            expression.span,
            listOf(expressionNode(expression.left), expressionNode(expression.right)),
        )
        is InfixExpr -> DeclarationNode(
            NatsuElementTypes.BINARY,
            expression.span,
            listOf(expressionNode(expression.left), expressionNode(expression.right)),
        )
        is UnaryExpr -> DeclarationNode(
            NatsuElementTypes.UNARY,
            expression.span,
            listOf(expressionNode(expression.operand)),
        )
        is AssignExpr -> DeclarationNode(
            NatsuElementTypes.ASSIGN,
            expression.span,
            listOf(expressionNode(expression.target), expressionNode(expression.value)),
        )
        is FieldAccessExpr -> DeclarationNode(
            NatsuElementTypes.EXPRESSION,
            expression.span,
            listOf(expressionNode(expression.receiver)),
        )
        is TupleExpr -> DeclarationNode(
            NatsuElementTypes.TUPLE,
            expression.span,
            expression.elements.map(::expressionNode),
        )
        is TupleIndexExpr -> DeclarationNode(
            NatsuElementTypes.EXPRESSION,
            expression.span,
            listOf(expressionNode(expression.receiver)),
        )
        is ThrowExpr -> DeclarationNode(
            NatsuElementTypes.THROW,
            expression.span,
            listOf(expressionNode(expression.value)),
        )
        is CatchExpr -> DeclarationNode(
            NatsuElementTypes.CATCH,
            expression.span,
            listOf(expressionNode(expression.action), expressionNode(expression.handler)),
        )
        else -> DeclarationNode(NatsuElementTypes.EXPRESSION, expression.span)
    }
}
