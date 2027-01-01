package dev.natsu.syntax

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile

class Parser(private val source: SourceFile,
             private val tokens: List<Token>,
             private val diagnostics: DiagnosticPool) {
    private var index: Int = 0

    private companion object {
        val MODIFIER_KEYWORDS = setOf("private", "protected", "public", "package", "internal",
                                      "abstract", "open", "override", "lazy", "tailrec", "operator", "infix",
                                      "inline", "noninline")
        const val INFIX_PRECEDENCE = 5
        val DECLARATION_KEYWORDS = setOf("let", "def", "object", "expose", "class", "trait", "effect", "enum")
    }

    fun parseModule(): ModuleAST {
        skipSeparators()
        val start = current().span.start
        var namespace: NamespaceDecl? = null
        val usings = arrayListOf<UsingDecl>()
        val declarations = arrayListOf<Decl>()

        while (!at(TokenKind.EOF)) {
            val before = index
            try {
                when {
                    atKeyword("namespace") -> {
                        val parsed = parseNamespace()
                        if (namespace != null) {
                            diagnostics.error("Only one namespace declaration is allowed per file", parsed.span)
                        } else {
                            namespace = parsed
                        }
                    }
                    atKeyword("using")     -> usings.add(parseUsing())
                    else                   -> declarations.add(parseDeclaration(topLevel = true))
                }
                requireBoundary()
            } catch (_: ParseException) {
                if (index == before) {
                    advance()
                }
                synchronizeTopLevel()
            }
            skipSeparators()
        }

        val end = if (index > 0) tokens[index - 1].span.end else start
        return ModuleAST(namespace, usings, declarations, Span(start, end))
    }

    private fun parseNamespace(): NamespaceDecl {
        val start = expectKeyword("namespace").span.start
        val name = parseQualifiedName()
        return NamespaceDecl(name, Span(start, name.span.end))
    }

    private fun parseUsing(): UsingDecl {
        val start = expectKeyword("using").span.start
        val first = expectIdentifier("import path")
        val pathStart = first.span.start
        var pathEnd = first.span.end
        val parts = arrayListOf(first.text)
        var wildcard = false
        val names = arrayListOf<String>()

        while (match(TokenKind.DOT)) {
            when {
                match(TokenKind.STAR)   -> {
                    wildcard = true
                    break
                }
                match(TokenKind.LBRACE) -> {
                    parseNameList(names)
                    break
                }
                else                    -> {
                    val segment = parseFunctionName("import path segment")
                    parts.add(segment.text)
                    pathEnd = segment.span.end
                }
            }
        }

        val end = lastConsumedEnd()
        return UsingDecl(QualifiedName(parts, Span(pathStart, pathEnd)), wildcard, names, Span(start, end))
    }

    private fun parseNameList(target: MutableList<String>) {
        skipNewlines()
        if (at(TokenKind.RBRACE)) {
            fail(current(), "Import name list cannot be empty")
        }
        while (true) {
            target.add(parseFunctionName("import name").text)
            if (match(TokenKind.COMMA)) {
                skipNewlines()
                if (at(TokenKind.RBRACE))
                    break
            } else {
                break
            }
        }
        expect(TokenKind.RBRACE, "Expected '}' to close the import name list")
    }

    private fun parseDeclaration(topLevel: Boolean): Decl {
        val modifiers = parseModifiers()
        return parseDeclarationAfterModifiers(modifiers, topLevel)
    }

    private fun parseDeclarationAfterModifiers(modifiers: Modifiers, topLevel: Boolean): Decl {
        if (modifiers.isOperator && !atKeyword("def")) {
            diagnostics.error("Operator modifier is only valid on function declarations", modifiers.span)
        }
        if (modifiers.isInfix && !atKeyword("def")) {
            diagnostics.error("Infix modifier is only valid on function declarations", modifiers.span)
        }
        if (modifiers.isInline && modifiers.isNoninline) {
            diagnostics.error("inline and noninline cannot be combined", modifiers.span)
        }
        if ((modifiers.isInline || modifiers.isNoninline) &&
            !atKeyword("def") && !atKeyword("class") && !atKeyword("object") && !atKeyword("expose")) {
            diagnostics.error("inline/noninline is only supported on functions and type declarations", modifiers.span)
        }
        return when {
            atKeyword("def")    -> parseFunction(modifiers, topLevel)
            atKeyword("let")    -> parseLet(modifiers, topLevel)
            atKeyword("effect") -> {
                if (!topLevel) {
                    unsupported(current(), "local effect declaration")
                }
                parseEffect(modifiers)
            }
            atKeyword("trait")  -> {
                if (!topLevel) {
                    unsupported(current(), "local trait declaration")
                }
                parseTrait(modifiers)
            }
            atKeyword("class")  -> {
                if (!topLevel) {
                    unsupported(current(), "local class declaration")
                }
                parseClass(modifiers)
            }
            atKeyword("object") -> parseObject(modifiers)
            atKeyword("expose") -> parseExpose(modifiers)
            atKeyword("enum")   -> {
                if (!topLevel) {
                    unsupported(current(), "local enum declaration")
                }
                parseEnum(modifiers)
            }
            atKeyword("var")    -> unsupported(current(), "var binding")
            else                -> fail(current(), "Expected a declaration, found ${current().describe()}")
        }
    }

    private fun parseModifiers(): Modifiers {
        val start = current().span.start
        var visibility = Visibility.PUBLIC
        var isAbstract = false
        var isOpen = false
        var isOverride = false
        var isLazy = false
        var isTailrec = false
        var isOperator = false
        var isInfix = false
        var isInline = false
        var isNoninline = false
        var sawAny = false

        while (at(TokenKind.KEYWORD)) {
            when (current().text) {
                "private"   -> {
                    visibility = Visibility.PRIVATE
                    sawAny = true
                    advance()
                }
                "protected" -> {
                    visibility = Visibility.PROTECTED
                    sawAny = true
                    advance()
                }
                "public"    -> {
                    visibility = Visibility.PUBLIC
                    sawAny = true
                    advance()
                }
                "package"   -> {
                    visibility = Visibility.PACKAGE
                    sawAny = true
                    advance()
                }
                "internal"  -> {
                    visibility = Visibility.INTERNAL
                    sawAny = true
                    advance()
                }
                "abstract"  -> {
                    isAbstract = true
                    sawAny = true
                    advance()
                }
                "open"      -> {
                    isOpen = true
                    sawAny = true
                    advance()
                }
                "override"  -> {
                    isOverride = true
                    sawAny = true
                    advance()
                }
                "lazy"      -> {
                    isLazy = true
                    sawAny = true
                    advance()
                }
                "tailrec"   -> {
                    isTailrec = true
                    sawAny = true
                    advance()
                }
                "operator"  -> {
                    isOperator = true
                    sawAny = true
                    advance()
                }
                "infix"     -> {
                    isInfix = true
                    sawAny = true
                    advance()
                }
                "inline"    -> {
                    isInline = true
                    sawAny = true
                    advance()
                }
                "noninline" -> {
                    isNoninline = true
                    sawAny = true
                    advance()
                }
                else        -> break
            }
        }

        val end = if (sawAny) lastConsumedEnd() else start
        return Modifiers(visibility, isAbstract, isOpen, isOverride, isLazy, isTailrec,
                         Span(start, end), isOperator, isInfix, isInline, isNoninline)
    }

    private fun parseFunction(modifiers: Modifiers, topLevel: Boolean): FunctionDecl {
        if (modifiers.isLazy) {
            diagnostics.error("Lazy is only valid on let bindings", modifiers.span)
        }
        val start = expectKeyword("def").span.start
        var typeParams: List<TypeParam> = emptyList()
        var receiverType: TypeAST? = null
        val name: String
        var nameSpan: Span
        when {
            at(TokenKind.LBRACKET) -> {
                typeParams = parseTypeParams()
                val head = parseExtensionHead()
                receiverType = head.receiver
                name = head.name
                nameSpan = head.nameSpan
                if (!topLevel) {
                    diagnostics.error("Local extension functions are not supported yet", Span(start, lastConsumedEnd()))
                }
            }
            hasTopLevelDotBeforeParameterList() -> {
                val head = parseExtensionHead()
                receiverType = head.receiver
                name = head.name
                nameSpan = head.nameSpan
                if (!topLevel) {
                    diagnostics.error("Local extension functions are not supported yet", Span(start, lastConsumedEnd()))
                }
            }
            else -> {
                val nameToken = parseFunctionName("function name")
                name = nameToken.text
                nameSpan = nameToken.span
                if (at(TokenKind.LBRACKET))
                    typeParams = parseTypeParams()
            }
        }
        val params = parseParameterList(isConstructor = false)

        var returnType: TypeAST? = null
        if (match(TokenKind.COLON)) {
            returnType = parseType()
        }
        val effect = if (at(TokenKind.AT)) parseEffect() else null

        var body: Expr? = null
        when {
            match(TokenKind.EQUAL) -> {
                skipNewlines()
                body = parseExpression()
            }
            at(TokenKind.LBRACE)   -> body = parseBlock()
        }

        if (modifiers.isOperator) {
            if (name !in OPERATOR_DECLARABLE_NAMES) {
                diagnostics.error(
                    "Unsupported operator '$name'; expected one of ${OPERATOR_DECLARABLE_NAMES.joinToString(", ")}",
                    nameSpan,
                )
            }
            val expectedParams = if (receiverType == null && topLevel) 2 else 1
            if (params.size != expectedParams) {
                diagnostics.error("Operator '$name' must declare $expectedParams parameter(s)", nameSpan)
            }
        } else if (name in OPERATOR_DECLARABLE_NAMES) {
            diagnostics.error("Function '$name' must be declared with 'operator'", nameSpan)
        }
        if (modifiers.isInfix) {
            if (!isSimpleIdentifier(name)) {
                diagnostics.error("Infix functions must use an identifier name", nameSpan)
            }
            val expectedParams = if (receiverType == null && topLevel) 2 else 1
            if (params.size != expectedParams) {
                diagnostics.error("Infix function '$name' must declare $expectedParams parameter(s)", nameSpan)
            }
        }

        return FunctionDecl(modifiers, name, typeParams, params, returnType, effect, body, receiverType, Span(start, lastConsumedEnd()))
    }

    private fun hasTopLevelDotBeforeParameterList(): Boolean {
        var lookahead = index
        var brackets = 0
        while (lookahead < tokens.size) {
            when (tokens[lookahead].kind) {
                TokenKind.LBRACKET -> brackets++
                TokenKind.RBRACKET -> if (brackets > 0) brackets--
                TokenKind.DOT      -> if (brackets == 0) return true
                TokenKind.LPAREN   -> if (brackets == 0) return false
                TokenKind.EOF      -> return false
                else               -> Unit
            }
            lookahead++
        }
        return false
    }

    private data class ExtensionHead(val receiver: NamedTypeAST, val name: String, val nameSpan: Span)

    private fun parseExtensionHead(): ExtensionHead {
        val start = current().span.start
        val segments = arrayListOf<Pair<Token, List<TypeAST>>>()
        if (!isSymbolicNameToken(current()) && !at(TokenKind.IDENTIFIER))
            fail(current(), "Expected extension receiver type")
        var segment = parseFunctionName("extension receiver type")
        var arguments = if (at(TokenKind.LBRACKET)) parseTypeArguments() else emptyList()
        segments.add(segment to arguments)
        while (match(TokenKind.DOT)) {
            segment = parseFunctionName("function name")
            arguments = if (at(TokenKind.LBRACKET)) parseTypeArguments() else emptyList()
            segments.add(segment to arguments)
        }
        if (segments.size < 2)
            fail(segments.last().first, "Expected '.' and function name after extension receiver type")
        val method = segments.last()
        if (method.second.isNotEmpty())
            diagnostics.error("Extension type parameters must be declared after 'def'", method.first.span)
        val receiverSegments = segments.dropLast(1)
        receiverSegments.dropLast(1).forEach { (token, args) ->
            if (args.isNotEmpty())
                diagnostics.error("Type arguments are only allowed on the receiver type itself", token.span)
        }
        val lastReceiver = receiverSegments.last()
        val receiverEnd = lastReceiver.second.lastOrNull()?.span?.end ?: lastReceiver.first.span.end
        val receiverSpan = Span(start, receiverEnd)
        val receiver = NamedTypeAST(
            QualifiedName(receiverSegments.map { it.first.text }, receiverSpan),
            lastReceiver.second,
            receiverSpan,
        )
        return ExtensionHead(receiver, method.first.text, method.first.span)
    }

    private fun parseParameterList(isConstructor: Boolean): List<Parameter> {
        expect(TokenKind.LPAREN, "parameter list '('")
        skipNewlines()
        val params = arrayListOf<Parameter>()
        if (!at(TokenKind.RPAREN)) {
            while (true) {
                params.add(parseParameter(isConstructor))
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RPAREN))
                        break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RPAREN, "parameter list ')'")
        return params
    }

    private fun parseParameter(isConstructor: Boolean): Parameter {
        val start = current().span.start
        var visibility = Visibility.PUBLIC
        var isField = false

        if (isConstructor) {
            when {
                atKeyword("private")   -> {
                    visibility = Visibility.PRIVATE
                    advance()
                }
                atKeyword("protected") -> {
                    visibility = Visibility.PROTECTED
                    advance()
                }
                atKeyword("package")   -> {
                    visibility = Visibility.PACKAGE
                    advance()
                }
                atKeyword("internal")  -> {
                    visibility = Visibility.INTERNAL
                    advance()
                }
                atKeyword("public")    -> advance()
            }
            if (atKeyword("let")) {
                isField = true
                advance()
            }
        }

        val isVararg = atKeyword("vararg")
        if (isVararg) advance()

        val name = parseTypeName("parameter name").text
        expect(TokenKind.COLON, "':' before parameter type")
        val type = parseParameterType()
        return Parameter(name, type, isField, visibility, Span(start, type.span.end), isVararg)
    }

    private fun parseParameterType(): TypeAST {
        val start = current().span.start
        if (!match(TokenKind.FAT_ARROW)) {
            return parseType()
        }
        val type = parseType()
        return ByNeedTypeAST(type, Span(start, type.span.end))
    }

    private fun parseTypeParams(): List<TypeParam> {
        expect(TokenKind.LBRACKET, "type parameter list '['")
        skipNewlines()
        val params = arrayListOf<TypeParam>()
        if (!at(TokenKind.RBRACKET)) {
            while (true) {
                params.add(parseTypeParam())
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RBRACKET))
                        break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RBRACKET, "type parameter list ']'")
        return params
    }

    private fun parseTypeParam(): TypeParam {
        val start = current().span.start
        val variance = when {
            match(TokenKind.PLUS)  -> Variance.COVARIANT
            match(TokenKind.MINUS) -> Variance.CONTRAVARIANT
            else                   -> Variance.INVARIANT
        }
        val name = parseTypeName("type parameter name").text
        val kindParams = ArrayList<KindParam>()
        if (match(TokenKind.LBRACKET)) {
            skipNewlines()
            if (at(TokenKind.RBRACKET)) {
                fail(current(), "Type constructor parameter list cannot be empty")
            }
            while (true) {
                val kindStart = current().span.start
                val kindVariance = when {
                    match(TokenKind.PLUS)  -> Variance.COVARIANT
                    match(TokenKind.MINUS) -> Variance.CONTRAVARIANT
                    else                   -> Variance.INVARIANT
                }
                val underscore = expectIdentifier("'_' in type constructor parameter")
                if (underscore.text != "_") {
                    diagnostics.error("Type constructor parameters must be written as '_'", underscore.span)
                }
                kindParams.add(KindParam(kindVariance, Span(kindStart, underscore.span.end)))
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RBRACKET))
                        break
                } else {
                    break
                }
            }
            expect(TokenKind.RBRACKET, "type constructor parameter list ']'")
        }
        return TypeParam(name, variance, kindParams, Span(start, lastConsumedEnd()))
    }

    private fun parseLet(modifiers: Modifiers, topLevel: Boolean): LetDecl {
        if (modifiers.isTailrec) {
            diagnostics.error("Tailrec is only valid on function declarations", modifiers.span)
        }
        val start = expectKeyword("let").span.start
        if (at(TokenKind.LPAREN) || atConstructorPattern()) {
            if (modifiers.isLazy) {
                diagnostics.error("Lazy is not supported on destructuring let", modifiers.span)
            }
            val pattern = parsePattern()
            expect(TokenKind.EQUAL, "destructuring let '='")
            skipNewlines()
            val initializer = parseExpression()
            return LetDecl(modifiers, "", null, initializer, null, topLevel, Span(start, lastConsumedEnd()), pattern)
        }

        val name = parseTypeName("binding name").text
        val type = if (match(TokenKind.COLON)) parseType() else null

        var initializer: Expr? = null
        var byHandler: StateHandler? = null
        when {
            match(TokenKind.EQUAL) -> {
                skipNewlines()
                initializer = parseExpression()
            }
            atKeyword("by")        -> {
                advance()
                byHandler = parseStateHandler()
            }
            else                   -> fail(current(), "A let binding requires '=' initializer or 'by state(...)'")
        }

        if (topLevel && byHandler != null) {
            diagnostics.error("by state(...) is only allowed for local bindings (D22)", byHandler.span)
        }

        return LetDecl(modifiers, name, type, initializer, byHandler, topLevel, Span(start, lastConsumedEnd()))
    }

    private fun parseStateHandler(): StateHandler {
        val start = current().span.start
        val name = expectIdentifier("handler name").text
        if (name != "state") {
            diagnostics.error("by currently supports only state(...) (D22)", Span(start, lastConsumedEnd()))
        }
        expect(TokenKind.LPAREN, "state(...) '('")
        skipNewlines()
        val initial: Expr = if (at(TokenKind.IDENTIFIER) && peek(1).kind == TokenKind.EQUAL) {
            val argumentName = advance().text
            advance()
            skipNewlines()
            val value = parseExpression()
            if (argumentName != "initial") {
                diagnostics.error("state supports only the named argument initial", Span(start, value.span.end))
            }
            value
        } else {
            parseExpression()
        }
        if (match(TokenKind.COMMA)) {
            diagnostics.error("state(...) accepts only one initial value argument", Span(start, lastConsumedEnd()))
            while (!at(TokenKind.RPAREN) && !at(TokenKind.EOF)) {
                advance()
            }
        }
        expect(TokenKind.RPAREN, "state(...) ')'")
        return StateHandler(initial, Span(start, lastConsumedEnd()))
    }

    private fun parseEffect(modifiers: Modifiers): EffectDecl {
        val start = expectKeyword("effect").span.start
        val name = parseTypeName("effect name").text
        val typeParams = if (at(TokenKind.LBRACKET)) parseTypeParams() else emptyList()
        skipNewlines()
        val operations = arrayListOf<OperationDecl>()

        expect(TokenKind.LBRACE, "effect body '{'")
        skipSeparators()
        while (!at(TokenKind.RBRACE) && !at(TokenKind.EOF)) {
            val before = index
            try {
                operations.add(parseOperation())
                requireBoundary()
            } catch (_: ParseException) {
                if (index == before)
                    advance()
                synchronizeBlock()
            }
            skipSeparators()
        }
        expect(TokenKind.RBRACE, "effect body '}'")

        if (modifiers.visibility != Visibility.PUBLIC || modifiers.isAbstract
            || modifiers.isOpen || modifiers.isOverride) {
            diagnostics.error("effect declarations do not support these modifiers", modifiers.span)
        }
        return EffectDecl(name, typeParams, operations, Span(start, lastConsumedEnd()))
    }

    private fun parseOperation(): OperationDecl {
        val start = expectKeyword("def").span.start
        val name = parseTypeName("operation name").text
        val params = parseParameterList(isConstructor = false)
        expect(TokenKind.COLON, "':' before operation return type")
        val returnType = parseType()
        if (at(TokenKind.EQUAL) || at(TokenKind.LBRACE)) {
            diagnostics.error("Effect operations declare a signature only and cannot have a body", Span(start, lastConsumedEnd()))
        }
        return OperationDecl(name, params, returnType, Span(start, lastConsumedEnd()))
    }

    private var lastSelfAlias: String? = null

    private fun parseTrait(modifiers: Modifiers): TraitDecl {
        val start = expectKeyword("trait").span.start
        val name = parseTypeName("trait name").text
        val typeParams = if (at(TokenKind.LBRACKET)) parseTypeParams() else emptyList()
        val parents = if (match(TokenKind.COLON_COLON)) parseParents() else emptyList()
        val members = parseMembers(allowObject = false)
        return TraitDecl(modifiers, name, typeParams, parents, members, Span(start, lastConsumedEnd()), lastSelfAlias)
    }

    private fun parseClass(modifiers: Modifiers): ClassDecl {
        val start = expectKeyword("class").span.start
        val name = parseTypeName("class name").text
        val typeParams = if (at(TokenKind.LBRACKET)) parseTypeParams() else emptyList()

        var constructorVisibility = Visibility.PUBLIC
        if (atKeyword("private") || atKeyword("protected") || atKeyword("public")
            || atKeyword("package") || atKeyword("internal")) {
            constructorVisibility = when (current().text) {
                "private"   -> Visibility.PRIVATE
                "protected" -> Visibility.PROTECTED
                "package"   -> Visibility.PACKAGE
                "internal"  -> Visibility.INTERNAL
                else        -> Visibility.PUBLIC
            }
            advance()
        }

        val hasConstructorParameterList = at(TokenKind.LPAREN)
        val params = if (hasConstructorParameterList) {
            parseParameterList(isConstructor = true)
        } else {
            emptyList()
        }

        val parents = if (match(TokenKind.COLON_COLON)) {
            parseParents()
        } else {
            emptyList()
        }

        val members = parseMembers(allowObject = false)
        return ClassDecl(modifiers, name, typeParams, constructorVisibility, hasConstructorParameterList, params,
                         parents, members, Span(start, lastConsumedEnd()), lastSelfAlias)
    }

    private fun parseEnum(modifiers: Modifiers): EnumDecl {
        if (modifiers.isLazy) {
            diagnostics.error("Lazy is only valid on let bindings", modifiers.span)
        }
        if (modifiers.isTailrec) {
            diagnostics.error("Tailrec is only valid on function declarations", modifiers.span)
        }
        val start = expectKeyword("enum").span.start
        val name = parseTypeName("enum name").text
        val typeParams = if (at(TokenKind.LBRACKET)) parseTypeParams() else emptyList()
        val parents = if (match(TokenKind.COLON_COLON)) {
            parseParents()
        } else {
            emptyList()
        }

        expect(TokenKind.LBRACE, "enum body '{'")
        skipSeparators()
        lastSelfAlias = null
        if (at(TokenKind.IDENTIFIER) && tokens[index + 1].kind == TokenKind.FAT_ARROW) {
            lastSelfAlias = current().text
            index += 2
            skipSeparators()
        }
        val cases = arrayListOf<CaseDecl>()
        val members = arrayListOf<Decl>()
        while (!at(TokenKind.RBRACE) && !at(TokenKind.EOF)) {
            val before = index
            try {
                when {
                    atKeyword("case") -> cases.add(parseCase())
                    else              -> members.add(parseEnumMember())
                }
                requireBoundary()
            } catch (_: ParseException) {
                if (index == before)
                    advance()
                synchronizeBlock()
            }
            skipSeparators()
        }
        expect(TokenKind.RBRACE, "enum body '}'")
        return EnumDecl(modifiers, name, typeParams, parents, cases, members, Span(start, lastConsumedEnd()), lastSelfAlias)
    }

    private fun parseEnumMember(): Decl {
        val modifiers = parseModifiers()
        return when {
            atKeyword("def") -> parseFunction(modifiers, topLevel = false)
            atKeyword("let") -> parseLet(modifiers, topLevel = false)
            else             -> fail(current(), "Enum bodies currently support only case/def/let")
        }
    }

    private fun parseCase(): CaseDecl {
        val start = expectKeyword("case").span.start
        val name = parseTypeName("constructor name").text
        val fields = if (at(TokenKind.LPAREN)) parseCaseFields() else emptyList()
        return CaseDecl(name, fields, Span(start, lastConsumedEnd()))
    }

    private fun parseCaseFields(): List<Field> {
        expect(TokenKind.LPAREN, "constructor field list '('")
        skipNewlines()
        val fields = arrayListOf<Field>()
        if (!at(TokenKind.RPAREN)) {
            while (true) {
                fields.add(parseCaseField())
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RPAREN))
                        break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RPAREN, "constructor field list ')'")
        return fields
    }

    private fun parseCaseField(): Field {
        val start = current().span.start
        val afterName = skipSafeName(index)
        val name = if (afterName != null && tokens.getOrNull(afterName)?.kind == TokenKind.COLON) {
            val fieldName = parseTypeName("field name").text
            advance()
            fieldName
        } else {
            null
        }
        val type = parseType()
        return Field(name, type, Span(start, type.span.end))
    }

    private fun parseObject(modifiers: Modifiers): ObjectDecl {
        val start = expectKeyword("object").span.start
        val name = parseTypeName("object name").text

        if (at(TokenKind.LBRACKET)) {
            diagnostics.error("object cannot have type parameters", current().span)
        }
        if (at(TokenKind.LPAREN)) {
            diagnostics.error("object cannot have constructor parameters", current().span)
        }

        val parents = if (match(TokenKind.COLON_COLON)) {
            parseParents()
        } else {
            emptyList()
        }

        val members = parseMembers(allowObject = false)
        return ObjectDecl(modifiers, name, parents, members, Span(start, lastConsumedEnd()), lastSelfAlias)
    }

    private fun parseExpose(modifiers: Modifiers): ExposeDecl {
        val start = expectKeyword("expose").span.start
        val name = expectIdentifier("expose name").text
        val typeParams = if (at(TokenKind.LBRACKET)) parseTypeParams() else emptyList()
        val hasParameterList = at(TokenKind.LPAREN)
        val params = if (hasParameterList) {
            parseParameterList(isConstructor = false)
        } else {
            emptyList()
        }
        expect(TokenKind.COLON, "':' before expose type")
        val type = parseType()
        val members = parseMembers(allowObject = false, required = true)
        return ExposeDecl(modifiers, name, typeParams, hasParameterList, params, type, members,
                          Span(start, lastConsumedEnd()))
    }

    private fun parseParents(): List<ParentRef> {
        skipNewlines()
        val parents = arrayListOf<ParentRef>()
        while (true) {
            parents.add(parseParentRef())
            if (match(TokenKind.COMMA)) {
                skipNewlines()
                if (at(TokenKind.LBRACE) || at(TokenKind.NEWLINE)) {
                    fail(current(), "Parent list cannot end with a comma")
                }
            } else {
                break
            }
        }
        return parents
    }

    private fun parseParentRef(): ParentRef {
        val start = current().span.start
        val name = parseQualifiedName()
        val typeArguments = if (at(TokenKind.LBRACKET)) parseTypeArguments() else emptyList()
        val arguments = if (at(TokenKind.LPAREN)) parseArguments() else emptyList()
        return ParentRef(name, typeArguments, arguments, Span(start, lastConsumedEnd()))
    }

    private fun parseMembers(allowObject: Boolean, required: Boolean = false): List<Decl> {
        if (!at(TokenKind.LBRACE)) {
            if (required) {
                skipNewlines()
                if (!at(TokenKind.LBRACE)) {
                    fail(current(), "Expected a member block starting with '{'")
                }
            } else {
                val saved = index
                skipNewlines()
                if (!at(TokenKind.LBRACE)) {
                    index = saved
                    return emptyList()
                }
            }
        }

        expect(TokenKind.LBRACE, "member block '{'")
        skipSeparators()
        lastSelfAlias = null
        if (at(TokenKind.IDENTIFIER) && tokens[index + 1].kind == TokenKind.FAT_ARROW) {
            lastSelfAlias = current().text
            index += 2
            skipSeparators()
        }
        val members = arrayListOf<Decl>()
        while (!at(TokenKind.RBRACE) && !at(TokenKind.EOF)) {
            val before = index
            try {
                val modifiers = parseModifiers()
                when {
                    atKeyword("def")                   -> members.add(parseFunction(modifiers, topLevel = false))
                    atKeyword("let")                   -> members.add(parseLet(modifiers, topLevel = false))
                    atKeyword("object") && allowObject -> members.add(parseObject(modifiers))
                    else                               -> fail(current(), "Member blocks currently support only def/let")
                }
                requireBoundary()
            } catch (_: ParseException) {
                if (index == before)
                    advance()
                synchronizeBlock()
            }
            skipSeparators()
        }
        expect(TokenKind.RBRACE, "member block '}'")
        return members
    }

    private fun parseBlock(): BlockExpr {
        val start = expect(TokenKind.LBRACE, "block '{'").span.start
        val statements = parseBlockStatements()
        expect(TokenKind.RBRACE, "block '}'")
        return BlockExpr(statements, Span(start, lastConsumedEnd()))
    }

    private fun parseBlockStatements(): List<BlockStatement> {
        skipSeparators()
        val statements = arrayListOf<BlockStatement>()
        while (!at(TokenKind.RBRACE) && !at(TokenKind.EOF)) {
            val before = index
            try {
                if (startsDeclaration()) {
                    val declaration = parseDeclaration(topLevel = false)
                    statements.add(DeclStatement(declaration, declaration.span))
                } else {
                    val expression = parseExpression()
                    statements.add(ExprStatement(expression, expression.span))
                }
                requireBoundary()
            } catch (_: ParseException) {
                if (index == before)
                    advance()
                synchronizeBlock()
            }
            skipSeparators()
        }
        return statements
    }

    private fun parseTrailingLambda(): LambdaExpr {
        val start = expect(TokenKind.LBRACE, "lambda '{'").span.start
        skipNewlines()
        val explicit = looksLikeBraceLambdaParams()
        val params = if (explicit) parseBraceLambdaParams() else emptyList()
        if (explicit) {
            skipNewlines()
            expect(TokenKind.ARROW, "lambda '->'")
            skipNewlines()
        }
        val statements = parseBlockStatements()
        expect(TokenKind.RBRACE, "lambda '}'")
        val end = lastConsumedEnd()
        return LambdaExpr(params, BlockExpr(statements, Span(start, end)), Span(start, end), !explicit)
    }

    private fun looksLikeBraceLambdaParams(): Boolean {
        var lookahead = index
        while (lookahead < tokens.size) {
            when (tokens[lookahead].kind) {
                TokenKind.NEWLINE -> lookahead++
                else -> {
                    val afterName = skipSafeName(lookahead) ?: return false
                    lookahead = afterName
                    while (lookahead < tokens.size && tokens[lookahead].kind == TokenKind.NEWLINE) lookahead++
                    when (tokens.getOrNull(lookahead)?.kind) {
                        TokenKind.COMMA -> {
                            lookahead++
                            while (lookahead < tokens.size && tokens[lookahead].kind == TokenKind.NEWLINE) lookahead++
                            if (tokens.getOrNull(lookahead)?.kind == TokenKind.ARROW) return true
                        }
                        TokenKind.ARROW -> return true
                        else            -> return false
                    }
                }
            }
        }
        return false
    }

    private fun atArgumentLabel(): Boolean {
        val afterName = skipSafeName(index) ?: return false
        return tokens.getOrNull(afterName)?.kind == TokenKind.EQUAL
    }

    private fun skipSafeName(lookahead: Int): Int? {
        val token = tokens.getOrNull(lookahead) ?: return null
        if (token.kind == TokenKind.IDENTIFIER) return lookahead + 1
        if (!isSafeSymbolToken(token)) return null
        var end = token.span.end
        var next = lookahead + 1
        while (true) {
            val candidate = tokens.getOrNull(next) ?: break
            if (!isSafeSymbolToken(candidate) || candidate.span.start != end) break
            end = candidate.span.end
            next++
        }
        return next
    }

    private fun parseBraceLambdaParams(): List<LambdaParameter> {
        val params = arrayListOf<LambdaParameter>()
        while (true) {
            val token = parseTypeName("lambda parameter name")
            params.add(LambdaParameter(token.text, null, token.span))
            if (!at(TokenKind.COMMA)) break
            advance()
            skipNewlines()
            if (at(TokenKind.ARROW)) break
        }
        return params
    }

    private fun parseExpression(): Expr = parseAssignment()

    private fun parseAssignment(): Expr {
        val left = parseBinary(1)
        if (at(TokenKind.EQUAL)) {
            advance()
            if (left !is VariableExpr && left !is FieldAccessExpr) {
                diagnostics.error("Assignment target must be a variable or field", left.span)
            }
            skipNewlines()
            val value = parseAssignment()
            return AssignExpr(left, value, Span(left.span.start, value.span.end))
        }
        return left
    }

    private fun parseBinary(minPrecedence: Int): Expr {
        var left = parseUnary()
        while (true) {
            val operator = binaryOperator(current())
            if (operator != null) {
                if (operator.precedence < minPrecedence)
                    break
                advance()
                val right = parseBinary(operator.precedence + 1)
                left = BinaryExpr(left, operator, right, Span(left.span.start, right.span.end))
                continue
            }
            if (INFIX_PRECEDENCE < minPrecedence || current().kind != TokenKind.IDENTIFIER)
                break
            val name = advance()
            val right = parseBinary(INFIX_PRECEDENCE + 1)
            left = InfixExpr(name.text, name.span, left, right, Span(left.span.start, right.span.end))
        }
        return left
    }

    private fun isSimpleIdentifier(name: String): Boolean =
        name.isNotEmpty() &&
            (name[0] == '_' || name[0].isLetter()) &&
            name.all { it == '_' || it.isLetterOrDigit() }

    private fun parseUnary(): Expr {
        val operator = when (current().kind) {
            TokenKind.BANG  -> UnaryOperator.NOT
            TokenKind.MINUS -> UnaryOperator.NEGATE
            TokenKind.PLUS  -> UnaryOperator.POSITIVE
            else            -> null
        }
        if (operator != null) {
            val start = current().span.start
            advance()
            val operand = parseUnary()
            return UnaryExpr(operator, operand, Span(start, operand.span.end))
        }
        return parsePostfix()
    }

    private fun parsePostfix(): Expr {
        var expression = parsePrimary()
        while (true) {
            when {
                match(TokenKind.DOT) -> {
                    if (at(TokenKind.INT_LITERAL)) {
                        val indexToken = advance()
                        val index = indexToken.text.replace("_", "").toIntOrNull()
                        if (index == null) {
                            diagnostics.error("Tuple index is not a valid integer", indexToken.span)
                        }
                        expression = TupleIndexExpr(
                            expression,
                            index ?: 0,
                            Span(expression.span.start, indexToken.span.end),
                        )
                    } else {
                        val name = parseFunctionName("member name").text
                        expression = FieldAccessExpr(expression, name, Span(expression.span.start, lastConsumedEnd()))
                    }
                }
                at(TokenKind.LPAREN) -> {
                    val arguments = parseArguments()
                    expression = CallExpr(expression, arguments, Span(expression.span.start, lastConsumedEnd()))
                }
                at(TokenKind.LBRACE) -> {
                    val lambda = parseTrailingLambda()
                    expression = if (expression is CallExpr) {
                        CallExpr(
                            expression.callee,
                            expression.arguments + Argument(null, lambda, lambda.span),
                            Span(expression.span.start, lambda.span.end),
                        )
                    } else {
                        CallExpr(
                            expression,
                            listOf(Argument(null, lambda, lambda.span)),
                            Span(expression.span.start, lambda.span.end),
                        )
                    }
                }
                else                 -> return expression
            }
        }
    }

    private fun parseArguments(): List<Argument> {
        expect(TokenKind.LPAREN, "argument list '('")
        skipNewlines()
        val arguments = arrayListOf<Argument>()
        if (!at(TokenKind.RPAREN)) {
            while (true) {
                val start = current().span.start
                val name = if (atArgumentLabel()) {
                    val argumentName = parseTypeName("argument name").text
                    advance()
                    argumentName
                } else {
                    null
                }
                skipNewlines()
                val value = parseExpression()
                arguments.add(Argument(name, value, Span(start, value.span.end)))
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RPAREN))
                        break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RPAREN, "argument list ')'")
        return arguments
    }

    private fun parsePrimary(): Expr {
        val token = current()
        return when (token.kind) {
            TokenKind.INT_LITERAL   -> {
                advance()
                IntLiteralExpr(token.text, token.span)
            }
            TokenKind.FLOAT_LITERAL -> {
                advance()
                FloatLiteralExpr(token.text, token.span)
            }
            TokenKind.CHAR_LITERAL  -> {
                advance()
                CharLiteralExpr(token.text.firstOrNull() ?: '\uFFFD', token.span)
            }
            TokenKind.STRING_START  -> parseStringLiteral()
            TokenKind.LPAREN        -> {
                if (looksLikeLambda()) {
                    parseLambda()
                } else {
                    parseParenthesized()
                }
            }
            TokenKind.LBRACE        -> parseBlock()
            TokenKind.KEYWORD       -> when (token.text) {
                "true"   -> {
                    advance()
                    BoolLiteralExpr(true, token.span)
                }
                "false"  -> {
                    advance()
                    BoolLiteralExpr(false, token.span)
                }
                "if"     -> parseIf()
                "handle" -> parseHandle()
                "throw"  -> parseThrow()
                "catch"  -> parseCatch()
                "match"  -> parseMatch()
                "super"  -> parseSuper()
                "var"    -> unsupported(token, "var binding")
                else     -> fail(token, "Expected an expression, found ${token.describe()}")
            }
            TokenKind.IDENTIFIER    -> {
                advance()
                VariableExpr(token.text, token.span)
            }
            else                    -> if (isSafeSymbolToken(token)) {
                val name = parseTypeName("expression name")
                VariableExpr(name.text, name.span)
            } else {
                fail(token, "Expected an expression, found ${token.describe()}")
            }
        }
    }

    private fun parseParenthesized(): Expr {
        val start = expect(TokenKind.LPAREN, "'('").span.start
        if (match(TokenKind.RPAREN)) {
            return UnitLiteralExpr(Span(start, lastConsumedEnd()))
        }
        val expression = parseExpression()
        if (!at(TokenKind.COMMA)) {
            expect(TokenKind.RPAREN, "')'")
            return expression
        }
        val elements = arrayListOf(expression)
        while (match(TokenKind.COMMA)) {
            skipNewlines()
            if (at(TokenKind.RPAREN))
                break
            elements.add(parseExpression())
        }
        expect(TokenKind.RPAREN, "tuple expression ')'")
        return TupleExpr(elements, Span(start, lastConsumedEnd()))
    }

    private fun parseLambda(): Expr {
        val start = expect(TokenKind.LPAREN, "lambda parameter list '('").span.start
        val params = arrayListOf<LambdaParameter>()
        skipNewlines()
        if (!at(TokenKind.RPAREN)) {
            while (true) {
                val paramStart = current().span.start
                val name = parseTypeName("lambda parameter name").text
                val type = if (match(TokenKind.COLON)) parseType() else null
                params.add(LambdaParameter(name, type, Span(paramStart, lastConsumedEnd())))
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RPAREN)) break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RPAREN, "lambda parameter list ')'")
        expect(TokenKind.FAT_ARROW, "lambda '=>'")
        skipNewlines()
        val body = parseExpression()
        return LambdaExpr(params, body, Span(start, body.span.end))
    }

    private fun parseIf(): Expr {
        val start = expectKeyword("if").span.start
        expect(TokenKind.LPAREN, "if condition '('")
        val condition = parseExpression()
        expect(TokenKind.RPAREN, "if condition ')'")

        val thenBranch = parseExpression()
        skipNewlines()
        var elseBranch: Expr? = null
        if (matchKeyword("else")) {
            skipNewlines()
            elseBranch = parseExpression()
        } else {
            diagnostics.error("An if expression must have an else branch", Span(start, lastConsumedEnd()))
        }
        return IfExpr(condition, thenBranch, elseBranch, Span(start, lastConsumedEnd()))
    }

    private fun parseThrow(): Expr {
        val start = expectKeyword("throw").span.start
        skipNewlines()
        val value = parseExpression()
        return ThrowExpr(value, Span(start, value.span.end))
    }

    private fun parseCatch(): Expr {
        val start = expectKeyword("catch").span.start
        skipNewlines()
        if (!at(TokenKind.LBRACE)) {
            fail(current(), "catch must be followed by a '{' action block")
        }
        val action = parseBlock()
        skipNewlines()
        expectKeyword("with")
        skipNewlines()
        expect(TokenKind.LBRACE, "catch handler '{'")
        skipSeparators()
        val binding = expectIdentifier("catch binding").text
        expect(TokenKind.ARROW, "catch handler '->'")
        skipNewlines()
        val handler = parseExpression()
        skipSeparators()
        expect(TokenKind.RBRACE, "catch handler '}'")
        return CatchExpr(action, binding, handler, Span(start, lastConsumedEnd()))
    }

    private fun parseHandle(): Expr {
        val start = expectKeyword("handle").span.start
        if (!at(TokenKind.LBRACE)) {
            fail(current(), "handle must be followed by a '{' action block")
        }
        val action = parseBlock()
        skipNewlines()
        expectKeyword("with")
        skipNewlines()
        expect(TokenKind.LBRACE, "handler clause '{'")
        skipSeparators()

        val clauses = arrayListOf<HandlerClause>()
        while (!at(TokenKind.RBRACE) && !at(TokenKind.EOF)) {
            val before = index
            try {
                clauses.add(parseHandlerClause())
                requireBoundary()
            } catch (_: ParseException) {
                if (index == before) advance()
                synchronizeBlock()
            }
            skipSeparators()
        }
        expect(TokenKind.RBRACE, "handler clause '}'")
        return HandleExpr(action, clauses, Span(start, lastConsumedEnd()))
    }

    private fun parseHandlerClause(): HandlerClause {
        val start = current().span.start
        val operation = parseTypeName("operation name").text
        expect(TokenKind.LPAREN, "operation parameter list '('")
        val params = arrayListOf<String>()
        skipNewlines()
        if (!at(TokenKind.RPAREN)) {
            while (true) {
                params.add(parseTypeName("operation parameter name").text)
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RPAREN)) break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RPAREN, "operation parameter list ')'")
        expect(TokenKind.ARROW, "handler clause '->'")
        skipNewlines()
        val body = parseExpression()
        return HandlerClause(operation, params, body, Span(start, body.span.end))
    }

    private fun parseMatch(): Expr {
        val start = expectKeyword("match").span.start
        expect(TokenKind.LPAREN, "match scrutinee '('")
        val scrutinee = parseExpression()
        expect(TokenKind.RPAREN, "match scrutinee ')'")
        skipNewlines()
        expect(TokenKind.LBRACE, "match branch '{'")
        skipSeparators()

        val branches = arrayListOf<MatchBranch>()
        while (!at(TokenKind.RBRACE) && !at(TokenKind.EOF)) {
            val before = index
            try {
                branches.add(parseMatchBranch())
                requireBoundary()
            } catch (_: ParseException) {
                if (index == before) advance()
                synchronizeBlock()
            }
            skipSeparators()
        }
        expect(TokenKind.RBRACE, "match branch '}'")
        return MatchExpr(scrutinee, branches, Span(start, lastConsumedEnd()))
    }

    private fun parseMatchBranch(): MatchBranch {
        val start = current().span.start
        if (matchKeyword("default")) {
            expect(TokenKind.ARROW, "default branch '->'")
            skipNewlines()
            val body = parseExpression()
            return MatchBranch(null, null, body, Span(start, body.span.end))
        }
        expectKeyword("case")
        val pattern = parsePattern()
        val guard = if (matchKeyword("if")) parseExpression() else null
        expect(TokenKind.ARROW, "match branch '->'")
        skipNewlines()
        val body = parseExpression()
        return MatchBranch(pattern, guard, body, Span(start, body.span.end))
    }

    private fun parsePattern(): Pattern {
        val first = parsePrimaryPattern()
        if (!at(TokenKind.PIPE))
            return first
        val alternatives = arrayListOf(first)
        while (match(TokenKind.PIPE)) {
            skipNewlines()
            alternatives.add(parsePrimaryPattern())
        }
        return OrPattern(alternatives, Span(first.span.start, alternatives.last().span.end))
    }

    private fun parsePrimaryPattern(): Pattern {
        val token = current()
        return when (token.kind) {
            TokenKind.INT_LITERAL    -> {
                advance()
                LiteralPattern(IntLiteralExpr(token.text, token.span), token.span)
            }
            TokenKind.CHAR_LITERAL   -> {
                advance()
                LiteralPattern(CharLiteralExpr(token.text.firstOrNull() ?: '\uFFFD', token.span), token.span)
            }
            TokenKind.STRING_START   -> {
                val literal = parseStringLiteral()
                LiteralPattern(literal, literal.span)
            }
            TokenKind.LPAREN         -> parseTuplePattern()
            TokenKind.IDENTIFIER     -> {
                if (atDottedConstructorPattern()) {
                    val start = token.span.start
                    val name = parseQualifiedName().text
                    val arguments = if (at(TokenKind.LPAREN)) parsePatternArguments() else emptyList()
                    ConstructorPattern(name, arguments, Span(start, lastConsumedEnd()))
                } else {
                    advance()
                    when {
                        token.text == "_"                -> WildcardPattern(token.span)
                        token.text.first().isUpperCase() -> {
                            val arguments = if (at(TokenKind.LPAREN)) parsePatternArguments() else emptyList()
                            ConstructorPattern(token.text, arguments, Span(token.span.start, lastConsumedEnd()))
                        }
                        else                             -> VariablePattern(token.text, token.span)
                    }
                }
            }
            TokenKind.KEYWORD        -> when (token.text) {
                "true", "false" -> {
                    advance()
                    LiteralPattern(BoolLiteralExpr(token.text == "true", token.span), token.span)
                }
                else            -> fail(token, "Expected a pattern, found ${token.describe()}")
            }
            else                     -> if (isSafeSymbolToken(token)) {
                val name = parseTypeName("pattern name")
                if (at(TokenKind.LPAREN)) {
                    val arguments = parsePatternArguments()
                    ConstructorPattern(name.text, arguments, Span(name.span.start, lastConsumedEnd()))
                } else {
                    VariablePattern(name.text, name.span)
                }
            } else {
                fail(token, "Expected a pattern, found ${token.describe()}")
            }
        }
    }

    private fun parseTuplePattern(): Pattern {
        val start = expect(TokenKind.LPAREN, "tuple pattern '('").span.start
        skipNewlines()
        if (match(TokenKind.RPAREN)) {
            return LiteralPattern(UnitLiteralExpr(Span(start, lastConsumedEnd())), Span(start, lastConsumedEnd()))
        }
        val elements = arrayListOf(parsePattern())
        while (match(TokenKind.COMMA)) {
            skipNewlines()
            if (at(TokenKind.RPAREN))
                break
            elements.add(parsePattern())
        }
        expect(TokenKind.RPAREN, "tuple pattern ')'")
        return if (elements.size == 1) elements.first() else TuplePattern(elements, Span(start, lastConsumedEnd()))
    }

    private fun parsePatternArguments(): List<Pattern> {
        expect(TokenKind.LPAREN, "constructor pattern '('")
        skipNewlines()
        val arguments = arrayListOf<Pattern>()
        if (!at(TokenKind.RPAREN)) {
            while (true) {
                arguments.add(parsePattern())
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RPAREN))
                        break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RPAREN, "constructor pattern ')'")
        return arguments
    }

    private fun parseSuper(): Expr {
        val start = expectKeyword("super").span.start
        var traitName: String? = null
        if (match(TokenKind.LBRACKET)) {
            traitName = parseTypeName("trait name").text
            expect(TokenKind.RBRACKET, "super[Trait] ']'")
        }
        return SuperExpr(traitName, Span(start, lastConsumedEnd()))
    }

    private fun parseStringLiteral(): Expr {
        val start = expect(TokenKind.STRING_START, "string start").span.start
        val parts = arrayListOf<StringPart>()
        while (true) {
            when (current().kind) {
                TokenKind.STRING_TEXT         -> {
                    val token = advance()
                    parts.add(StringTextPart(token.text, token.span))
                }
                TokenKind.STRING_INTERP_START -> {
                    val interpolationStart = advance()
                    skipNewlines()
                    val expression = parseExpression()
                    skipNewlines()
                    val end = expect(TokenKind.STRING_INTERP_END, "end of string interpolation")
                    parts.add(StringInterpolationPart(expression, Span(interpolationStart.span.start, end.span.end)))
                }
                TokenKind.STRING_END          -> {
                    val end = advance()
                    return StringLiteralExpr(parts, Span(start, end.span.end))
                }
                else                          -> fail(current(), "Unexpected token in string literal: ${current().describe()}")
            }
        }
    }

    private fun parseType(): TypeAST {
        val left = parsePrimaryType()
        if (!at(TokenKind.ARROW)) {
            return left
        }

        advance()
        val params = when (left) {
            is TupleTypeAST -> left.elements
            is UnitTypeAST  -> emptyList()
            else            -> listOf(left)
        }
        val result = parseType()
        val effect = if (at(TokenKind.AT)) parseEffect() else null
        val end = effect?.span?.end ?: result.span.end
        return FunctionTypeAST(params, result, effect, Span(left.span.start, end))
    }

    private fun parsePrimaryType(): TypeAST {
        val token = current()
        return when {
            token.kind == TokenKind.LPAREN                          -> parseParenthesizedType()
            token.kind == TokenKind.LBRACKET                        -> parseTypeLambda()
            token.kind == TokenKind.IDENTIFIER && token.text == "_" -> {
                advance()
                WildcardTypeAST(token.span)
            }
            isTypeNameToken(token)                                  -> parseNamedType()
            else                                                    -> fail(token, "Expected a type, found ${token.describe()}")
        }
    }

    private fun parseParenthesizedType(): TypeAST {
        val start = expect(TokenKind.LPAREN, "type parenthesis '('").span.start
        skipNewlines()
        if (match(TokenKind.RPAREN)) {
            return UnitTypeAST(Span(start, lastConsumedEnd()))
        }
        val first = parseType()
        if (match(TokenKind.COMMA)) {
            val elements = ArrayList<TypeAST>()
            elements.add(first)
            while (true) {
                skipNewlines()
                elements.add(parseType())
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RPAREN)) break
                } else {
                    break
                }
            }
            expect(TokenKind.RPAREN, "tuple type ')'")
            return TupleTypeAST(elements, Span(start, lastConsumedEnd()))
        }
        expect(TokenKind.RPAREN, "type parenthesis ')'")
        return first
    }

    private fun parseTypeLambda(): TypeAST {
        val start = expect(TokenKind.LBRACKET, "type lambda '['").span.start
        val params = arrayListOf<TypeParam>()
        skipNewlines()
        if (at(TokenKind.RBRACKET)) {
            fail(current(), "A type lambda requires at least one parameter")
        }
        while (true) {
            params.add(parseTypeParam())
            if (match(TokenKind.COMMA)) {
                skipNewlines()
                if (at(TokenKind.RBRACKET))
                    break
            } else {
                break
            }
        }
        expect(TokenKind.RBRACKET, "type lambda parameter list ']'")
        expect(TokenKind.TYPE_LAMBDA_ARROW, "type lambda '=>>'")
        skipNewlines()
        val body = parseType()
        return TypeLambdaAST(params, body, Span(start, body.span.end))
    }

    private fun parseNamedType(): NamedTypeAST {
        val name = parseQualifiedName()
        val arguments = if (at(TokenKind.LBRACKET)) parseTypeArguments() else emptyList()
        return NamedTypeAST(name, arguments, Span(name.span.start, lastConsumedEnd()))
    }

    private fun parseTypeArguments(): List<TypeAST> {
        expect(TokenKind.LBRACKET, "type argument '['")
        skipNewlines()
        val arguments = arrayListOf<TypeAST>()
        if (!at(TokenKind.RBRACKET)) {
            while (true) {
                arguments.add(parseType())
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    if (at(TokenKind.RBRACKET)) break
                } else {
                    break
                }
            }
        }
        expect(TokenKind.RBRACKET, "type argument ']'")
        return arguments
    }

    private fun parseEffect(): EffectAnnotation {
        val start = expect(TokenKind.AT, "effect annotation '@'").span.start
        if (atKeyword("pure")) {
            advance()
            return EffectAnnotation(true, emptyList(), null, Span(start, lastConsumedEnd()))
        }

        if (match(TokenKind.LPAREN)) {
            skipNewlines()
            val labels = arrayListOf<EffectLabel>()
            var rowVariable: String? = null

            while (!at(TokenKind.RPAREN) && !at(TokenKind.EOF)) {
                if (match(TokenKind.PIPE)) {
                    skipNewlines()
                    rowVariable = parseTypeName("effect row variable").text
                    break
                }
                labels.add(parseEffectLabel())
                if (match(TokenKind.COMMA)) {
                    skipNewlines()
                    continue
                }
                if (at(TokenKind.PIPE)) {
                    continue
                }
                break
            }
            expect(TokenKind.RPAREN, "effect row ')'")
            if (labels.isEmpty() && rowVariable == null) {
                diagnostics.error("Effect row cannot be empty", Span(start, lastConsumedEnd()))
            }
            return EffectAnnotation(false, labels, rowVariable, Span(start, lastConsumedEnd()))
        }

        val label = parseTypeName("effect name")
        if (label.text.first().isUpperCase()) {
            return EffectAnnotation(false, emptyList(), label.text, Span(start, lastConsumedEnd()))
        }
        return EffectAnnotation(false, listOf(parseEffectLabel(label)), null, Span(start, lastConsumedEnd()))
    }

    private fun parseEffectLabel(): EffectLabel = parseEffectLabel(parseTypeName("effect name"))

    private fun parseEffectLabel(identifier: Token): EffectLabel {
        val arguments = if (at(TokenKind.LBRACKET)) parseTypeArguments() else emptyList()
        return EffectLabel(identifier.text, arguments, Span(identifier.span.start, lastConsumedEnd()))
    }

    private fun parseQualifiedName(): QualifiedName {
        val start = current().span.start
        val parts = arrayListOf<String>()
        parts.add(parseTypeName("name").text)
        while (at(TokenKind.DOT) && isTypeNameToken(peek(1))) {
            advance()
            parts.add(parseTypeName("name segment").text)
        }
        return QualifiedName(parts, Span(start, lastConsumedEnd()))
    }

    private fun startsDeclaration(): Boolean {
        var lookahead = index
        while (lookahead < tokens.size && isModifierToken(tokens[lookahead])) {
            lookahead++
        }
        val token = tokens.getOrNull(lookahead) ?: return false
        return token.kind == TokenKind.KEYWORD && token.text in DECLARATION_KEYWORDS
    }

    private fun isModifierToken(token: Token): Boolean
        = token.kind == TokenKind.KEYWORD && token.text in MODIFIER_KEYWORDS

    private fun atConstructorPattern(): Boolean {
        if (atDottedConstructorPattern()) return true
        if (at(TokenKind.IDENTIFIER) && current().text.first().isUpperCase() && peek(1).kind == TokenKind.LPAREN)
            return true
        if (isSafeSymbolToken(current())) {
            val afterName = skipSafeName(index) ?: return false
            return tokens.getOrNull(afterName)?.kind == TokenKind.LPAREN
        }
        return false
    }

    private fun atDottedConstructorPattern(): Boolean {
        if (!at(TokenKind.IDENTIFIER))
            return false
        var lookahead = skipSafeName(index) ?: return false
        if (tokens.getOrNull(lookahead)?.kind != TokenKind.DOT)
            return false
        var segments = 1
        var lastStart = index
        while (tokens.getOrNull(lookahead)?.kind == TokenKind.DOT) {
            val after = skipSafeName(lookahead + 1) ?: break
            lastStart = lookahead + 1
            segments++
            lookahead = after
        }
        if (segments <= 1) return false
        val last = tokens[lastStart]
        return isSafeSymbolToken(last) ||
            (last.kind == TokenKind.IDENTIFIER && last.text.firstOrNull()?.isUpperCase() == true)
    }

    private fun looksLikeLambda(): Boolean {
        if (!at(TokenKind.LPAREN))
            return false
        var depth = 0
        var lookahead = index
        while (lookahead < tokens.size) {
            when (tokens[lookahead].kind) {
                TokenKind.LPAREN -> depth++
                TokenKind.RPAREN -> {
                    depth--
                    if (depth == 0) {
                        return tokens.getOrNull(lookahead + 1)?.kind == TokenKind.FAT_ARROW
                    }
                }
                TokenKind.EOF    -> return false
                else             -> Unit
            }
            lookahead++
        }
        return false
    }

    private fun binaryOperator(token: Token): BinaryOperator? = when (token.kind) {
        TokenKind.OROR      -> BinaryOperator.OR
        TokenKind.ANDAND    -> BinaryOperator.AND
        TokenKind.EQEQ      -> BinaryOperator.EQUAL
        TokenKind.BANGEQ    -> BinaryOperator.NOT_EQUAL
        TokenKind.LT        -> BinaryOperator.LESS
        TokenKind.LTE       -> BinaryOperator.LESS_EQUAL
        TokenKind.GT        -> BinaryOperator.GREATER
        TokenKind.GTE       -> BinaryOperator.GREATER_EQUAL
        TokenKind.PLUS      -> BinaryOperator.ADD
        TokenKind.MINUS     -> BinaryOperator.SUBTRACT
        TokenKind.STAR      -> BinaryOperator.MULTIPLY
        TokenKind.SLASH     -> BinaryOperator.DIVIDE
        TokenKind.PERCENT   -> BinaryOperator.REMAINDER
        TokenKind.PIPE      -> BinaryOperator.BIT_OR
        TokenKind.AMPERSAND -> BinaryOperator.BIT_AND
        else                -> null
    }

    private fun synchronizeTopLevel() {
        while (!at(TokenKind.EOF)) {
            if (at(TokenKind.NEWLINE) || at(TokenKind.SEMICOLON)) {
                advance()
                return
            }
            if (startsDeclaration() || atKeyword("namespace") || atKeyword("using")) {
                return
            }
            advance()
        }
    }

    private fun synchronizeBlock() {
        while (!at(TokenKind.EOF) && !at(TokenKind.RBRACE)) {
            if (at(TokenKind.NEWLINE) || at(TokenKind.SEMICOLON)) {
                advance()
                return
            }
            advance()
        }
    }

    private fun requireBoundary() {
        if (!at(TokenKind.EOF) && !at(TokenKind.NEWLINE)
            && !at(TokenKind.SEMICOLON) && !at(TokenKind.RBRACE)) {
            diagnostics.error("Statements must be separated by a newline or semicolon", current().span)
            throw ParseException()
        }
    }

    private fun skipSeparators() {
        while (at(TokenKind.NEWLINE) || at(TokenKind.SEMICOLON)) {
            advance()
        }
    }

    private fun skipNewlines() {
        while (at(TokenKind.NEWLINE)) {
            advance()
        }
    }

    private fun current(): Token = tokens[index.coerceAtMost(tokens.lastIndex)]

    private fun peek(distance: Int): Token = tokens[(index + distance).coerceAtMost(tokens.lastIndex)]

    private fun advance(): Token {
        val token = current()
        if (index < tokens.lastIndex) {
            index++
        }
        return token
    }

    private fun at(kind: TokenKind): Boolean = current().kind == kind

    private fun atKeyword(text: String): Boolean = current().kind == TokenKind.KEYWORD && current().text == text

    private fun match(kind: TokenKind): Boolean {
        if (!at(kind))
            return false
        advance()
        return true
    }

    private fun matchKeyword(text: String): Boolean {
        if (!atKeyword(text))
            return false
        advance()
        return true
    }

    private fun expect(kind: TokenKind, description: String): Token {
        if (at(kind))
            return advance()
        fail(current(), "Expected $description, found ${current().describe()}")
    }

    private fun expectKeyword(text: String): Token {
        if (atKeyword(text))
            return advance()
        fail(current(), "Expected keyword '$text', found ${current().describe()}")
    }

    private fun expectIdentifier(description: String): Token {
        if (at(TokenKind.IDENTIFIER))
            return advance()
        fail(current(), "Expected $description, found ${current().describe()}")
    }

    private fun isSafeSymbolToken(token: Token): Boolean = when (token.kind) {
        TokenKind.SYMBOL_IDENTIFIER,
        TokenKind.STAR,
        TokenKind.PERCENT,
        TokenKind.AMPERSAND,
        TokenKind.PIPE,
        TokenKind.ANDAND,
        TokenKind.OROR -> true
        else           -> false
    }

    private fun isTypeNameToken(token: Token): Boolean
        = token.kind == TokenKind.IDENTIFIER || isSafeSymbolToken(token)

    private fun isSymbolicNameToken(token: Token): Boolean = when (token.kind) {
        TokenKind.SYMBOL_IDENTIFIER,
        TokenKind.PLUS,
        TokenKind.MINUS,
        TokenKind.STAR,
        TokenKind.SLASH,
        TokenKind.PERCENT,
        TokenKind.BANG,
        TokenKind.AMPERSAND,
        TokenKind.PIPE,
        TokenKind.ANDAND,
        TokenKind.OROR -> true
        else           -> false
    }

    private fun parseTypeName(description: String): Token {
        if (at(TokenKind.IDENTIFIER))
            return advance()
        if (!isSafeSymbolToken(current()))
            fail(current(), "Expected $description, found ${current().describe()}")
        val first = advance()
        val text = StringBuilder(first.text)
        var end = first.span.end
        while (isSafeSymbolToken(current()) && current().span.start == end) {
            text.append(current().text)
            end = current().span.end
            advance()
        }
        return Token(TokenKind.SYMBOL_IDENTIFIER, text.toString(), Span(first.span.start, end))
    }

    private fun parseFunctionName(description: String): Token {
        if (at(TokenKind.IDENTIFIER))
            return advance()
        if (!isSymbolicNameToken(current()))
            fail(current(), "Expected $description, found ${current().describe()}")
        val first = current()
        val text = StringBuilder(first.text)
        var end = first.span.end
        advance()
        while (isSymbolicNameToken(current()) && current().span.start == end) {
            text.append(current().text)
            end = current().span.end
            advance()
        }
        return Token(TokenKind.SYMBOL_IDENTIFIER, text.toString(), Span(first.span.start, end))
    }

    private fun lastConsumedEnd(): Int
        = if (index > 0) tokens[index - 1].span.end else current().span.end

    private fun fail(token: Token, message: String): Nothing {
        diagnostics.error(message, token.span)
        throw ParseException()
    }

    private fun unsupported(token: Token, feature: String): Nothing {
        diagnostics.error("$feature is not implemented (TODO)", token.span)
        throw ParseException()
    }
}