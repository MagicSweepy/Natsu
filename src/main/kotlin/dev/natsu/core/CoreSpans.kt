package dev.natsu.core

import dev.natsu.syntax.Span

object CoreSpans {
    fun collect(program: CoreProgram): List<Span> = Collector().collect(program)

    private class Collector {
        private val spans = arrayListOf<Span>()

        fun collect(program: CoreProgram): List<Span> {
            program.functions.forEach { function ->
                spans.add(function.span)
                expression(function.body)
            }
            program.classes.forEach { declaration ->
                spans.add(declaration.span)
                declaration.parent?.let { parent ->
                    spans.add(parent.span)
                    parent.arguments.forEach { expression(it) }
                }
                declaration.fields.forEach { field(it) }
                declaration.methods.forEach { method(it) }
            }
            program.traits.forEach { declaration ->
                spans.add(declaration.span)
                declaration.methods.forEach { method(it) }
            }
            program.enums.forEach { declaration ->
                spans.add(declaration.span)
                declaration.cases.forEach { spans.add(it.span) }
                declaration.methods.forEach { method(it) }
            }
            program.effects.forEach { declaration ->
                spans.add(declaration.span)
                declaration.operations.forEach { spans.add(it.span) }
            }
            program.objects.forEach { declaration ->
                spans.add(declaration.span)
                declaration.parent?.let { parent ->
                    spans.add(parent.span)
                    parent.arguments.forEach { expression(it) }
                }
                declaration.fields.forEach { field(it) }
                declaration.methods.forEach { method(it) }
            }
            program.exposes.forEach { declaration ->
                spans.add(declaration.span)
                declaration.members.forEach { method(it) }
            }
            program.values.forEach { value ->
                spans.add(value.span)
                value.pattern?.let { pattern(it) }
                expression(value.value)
            }
            return spans
        }

        private fun pattern(pattern: CPattern) {
            when (pattern) {
                is CVarPattern     -> spans.add(pattern.span)
                is CLiteralPattern -> {
                    spans.add(pattern.span)
                    atom(pattern.atom)
                }
                is CCtorPattern    -> {
                    spans.add(pattern.span)
                    pattern.arguments.forEach { pattern(it) }
                }
                is CTuplePattern   -> {
                    spans.add(pattern.span)
                    pattern.elements.forEach { pattern(it) }
                }
                is COrPattern      -> {
                    spans.add(pattern.span)
                    pattern.alternatives.forEach { pattern(it) }
                }
                CWildcardPattern   -> Unit
            }
        }

        private fun atom(value: CAtom) {
            spans.add(value.span)
            when (value) {
                is CStringAtom -> value.parts.forEach { part ->
                    if (part is CInterpolationPart) atom(part.atom)
                }
                is CLambdaAtom -> expression(value.body)
                else           -> Unit
            }
        }

        private fun argument(value: CArgument) {
            when (value) {
                is CStrictArgument   -> atom(value.atom)
                is CDeferredArgument -> expression(value.expression)
            }
        }

        private fun method(value: CMethod) {
            spans.add(value.span)
            expression(value.body)
        }

        private fun field(value: CField) {
            spans.add(value.span)
            expression(value.initializer)
        }

        private fun expression(value: CExpr) {
            spans.add(value.span)
            when (value) {
                is CAtomExpr      -> atom(value.atom)
                is CLet           -> {
                    expression(value.value)
                    expression(value.body)
                }
                is CLazyLet       -> {
                    expression(value.value)
                    expression(value.body)
                }
                is CLetPattern    -> {
                    pattern(value.pattern)
                    expression(value.value)
                    expression(value.body)
                }
                is CLetFun        -> {
                    expression(value.body)
                    expression(value.rest)
                }
                is CSeq           -> {
                    expression(value.head)
                    expression(value.tail)
                }
                is CIf            -> {
                    atom(value.condition)
                    expression(value.thenBranch)
                    expression(value.elseBranch)
                }
                is CApply         -> {
                    atom(value.callee)
                    value.arguments.forEach { argument(it) }
                }
                is CTuple         -> value.elements.forEach { atom(it) }
                is CSelect        -> atom(value.receiver)
                is CIndex         -> atom(value.receiver)
                is CUnary         -> atom(value.operand)
                is CBinary        -> {
                    atom(value.left)
                    atom(value.right)
                }
                is CMatch         -> {
                    atom(value.scrutinee)
                    value.branches.forEach { branch ->
                        spans.add(branch.span)
                        branch.pattern?.let { pattern(it) }
                        branch.guard?.let { expression(it) }
                        expression(branch.body)
                    }
                }
                is CHandle        -> {
                    expression(value.action)
                    value.clauses.forEach { clause ->
                        spans.add(clause.span)
                        expression(clause.body)
                    }
                }
                is CThrow         -> atom(value.value)
                is CCatch         -> {
                    expression(value.action)
                    expression(value.handler)
                }
                is CStateGet      -> Unit
                is CStateSet      -> atom(value.value)
                is CStateLet      -> {
                    expression(value.initial)
                    expression(value.body)
                }
                is CForce         -> atom(value.target)
                is CObjectLiteral -> {
                    value.parent?.let { parent ->
                        spans.add(parent.span)
                        parent.arguments.forEach { expression(it) }
                    }
                    value.fields.forEach { field(it) }
                    value.methods.forEach { method(it) }
                }
                is CExposeLiteral -> value.members.forEach { method(it) }
            }
        }
    }
}