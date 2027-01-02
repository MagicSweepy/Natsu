package dev.natsu.stdlib

import dev.natsu.compiler.Frontend
import dev.natsu.compiler.ModuleLoader
import dev.natsu.source.SourceFile
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals

class StdlibTest {
    private fun assertAgree(name: String, input: String = "") {
        val driver = TestPlatform.fixture("stdlib/$name.nat")
        val expected = TestPlatform.fixture("stdlib/$name.out").replace("\r\n", "\n")
        val loaded = Frontend(ModuleLoader()::read).load(SourceFile("$name.nat", driver))
        TestPlatform.assertNoErrors(loaded)
        val interpreted = TestPlatform.runLoaded(loaded, input)
        val compiled = TestPlatform.runJvmProgram(loaded.program, loaded.rootMain, input)
        assertEquals(interpreted.output, compiled.output, "backend mismatch in $name")
        assertEquals(expected, compiled.output, "output mismatch in $name")
    }

    @Test
    fun `list functor maps and foldable folds`() = assertAgree("list_functor")

    @Test
    fun `list methods`() = assertAgree("list_methods")

    @Test
    fun `iterator traversal`() = assertAgree("iterator_traversal")

    @Test
    fun `iterator operations`() = assertAgree("iterator_operations")

    @Test
    fun `option functor and foldable`() = assertAgree("option_functor_foldable")

    @Test
    fun `monad flatMap for option and list`() = assertAgree("monad_flat_map")

    @Test
    fun `applicative ap for option and list`() = assertAgree("applicative_ap")

    @Test
    fun `monad is a functor through trait inheritance`() = assertAgree("monad_functor_inheritance")

    @Test
    fun `foldable combinators`() = assertAgree("foldable_combinators")

    @Test
    fun `result monad through a type lambda`() = assertAgree("result_monad")

    @Test
    fun `result functor and foldable`() = assertAgree("result_functor_foldable")

    @Test
    fun `typeclass methods accept effectful functions`() = assertAgree("effect_polymorphism")

    @Test
    fun `standard effect handlers`() = assertAgree("effects_library")

    @Test
    fun `standard state effect`() = assertAgree("state_effect")

    @Test
    fun `console input and output`() = assertAgree("console", "Alice\n")

    @Test
    fun `string utilities`() = assertAgree("string_utilities")

    @Test
    fun `numeric utilities and conversions`() = assertAgree("numeric_utilities")

    @Test
    fun `result methods`() = assertAgree("result_methods")

    @Test
    fun `functional foundations`() = assertAgree("functional_foundations")

    @Test
    fun `seq abstraction and traversable instances`() = assertAgree("seq_traversable")

    @Test
    fun `map set and hashing`() = assertAgree("map_set_hash")

    @Test
    fun `collection equality and hashing`() = assertAgree("collection_eq_hash")

    @Test
    fun `special collections`() = assertAgree("special_collections")

    @Test
    fun `monad error and exn bridge`() = assertAgree("monad_error")

    @Test
    fun `lazy sequence operations and conversions`() = assertAgree("sequence_operations")

    @Test
    fun `lazy sequence effects and short circuiting`() = assertAgree("sequence_effects")

    @Test
    fun `collection interop and direct operations`() = assertAgree("collection_interop")

    @Test
    fun `show instances across standard types`() = assertAgree("show_facilities")

    @Test
    fun `show based string output`() = assertAgree("show_output")

    @Test
    fun `functional facilities and profunctor`() = assertAgree("functional_facilities")

    @Test
    fun `optics lens prism iso and vl conversions`() = assertAgree("optics_facilities")

    @Test
    fun `optics traversal and structure entries`() = assertAgree("optics_traversal")

    @Test
    fun `optics read write and affine capabilities`() = assertAgree("optics_capabilities")

    @Test
    fun `optics indexed families and index composition`() = assertAgree("optics_indexed")

    @Test
    fun `optics indexed iso prism and grate`() = assertAgree("optics_indexed_extra")
}
