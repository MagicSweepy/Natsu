package dev.natsu.stdlib

import dev.natsu.compiler.Frontend
import dev.natsu.compiler.ModuleLoader
import dev.natsu.source.SourceFile
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals

class StdlibTest {
    private fun assertAgree(driver: String, expected: String) {
        val loaded = Frontend(ModuleLoader()::read).load(SourceFile("app.nat", driver))
        TestPlatform.assertNoErrors(loaded)
        val interpreted = TestPlatform.runLoaded(loaded)
        val compiled = TestPlatform.runJvmProgram(loaded.program, loaded.rootMain)
        assertEquals(interpreted.output, compiled.output, "backend mismatch")
        assertEquals(expected, compiled.output)
    }

    @Test
    fun `list functor maps and foldable folds`() {
        assertAgree(
            """
            namespace app

            using natsu.collection.{ListFoldable, ListFunctor, of2}

            def main(): Unit @io = {
              let mapped = ListFunctor.map(of2(1, 2), (x) => x + 1)
              println("${'$'}{mapped}")
              println("${'$'}{mapped.length()}")
              println("${'$'}{ListFoldable.foldLeft(mapped, 0, (acc, x) => acc + x)}")
            }
            """.trimIndent(),
            "Cons(2, Cons(3, Nil))\n2\n5\n",
        )
    }

    @Test
    fun `list methods`() {
        assertAgree(
            """
            namespace app

            using natsu.collection.{of3, range}

            def main(): Unit @io = {
              let list = of3(1, 2, 3)
              println("${'$'}{list.isEmpty()} ${'$'}{list.length()} ${'$'}{list.head()}")
              println("${'$'}{list.tail()} ${'$'}{list.getOrElse(1, 0)} ${'$'}{list.getOrElse(9, 42)}")
              println("${'$'}{list.map((x) => x * 2)}")
              println("${'$'}{list.reverse()} ${'$'}{list.take(2)} ${'$'}{list.drop(2)}")
              println("${'$'}{list.filter((x) => x > 1)} ${'$'}{list.find((x) => x > 1)}")
              println("${'$'}{list.exists((x) => x == 3)} ${'$'}{list.forAll((x) => x > 0)} ${'$'}{list.count((x) => x > 1)}")
              println("${'$'}{list.foldLeft(0, (acc, x) => acc + x)} ${'$'}{list.foldRight("", (x, acc) => acc + "${'$'}x")}")
              println("${'$'}{of3(1, 2, 3).concat(of3(4, 5, 6))}")
              println("${'$'}{range(0, 4)} ${'$'}{range(0, 4).length()}")
            }
            """.trimIndent(),
            """
            false 3 Some(1)
            Cons(2, Cons(3, Nil)) 2 42
            Cons(2, Cons(4, Cons(6, Nil)))
            Cons(3, Cons(2, Cons(1, Nil))) Cons(1, Cons(2, Nil)) Cons(3, Nil)
            Cons(2, Cons(3, Nil)) Some(2)
            true true 2
            6 321
            Cons(1, Cons(2, Cons(3, Cons(4, Cons(5, Cons(6, Nil))))))
            Cons(0, Cons(1, Cons(2, Cons(3, Nil)))) 4
            """.trimIndent() + "\n",
        )
    }

    @Test
    fun `iterator traversal`() {
        assertAgree(
            """
            namespace app

            using natsu.collection.range
            using natsu.{None, Some}

            def main(): Unit @io = {
              let items = range(0, 4).iterator()
              println("${'$'}{items.isEmpty()} ${'$'}{items.size()}")
              println("${'$'}{items.toList()}")
              println("${'$'}{items.map((x) => x + 1).toList()}")
              println("${'$'}{items.filter((x) => x % 2 == 0).toList()}")
              println("${'$'}{items.take(2).toList()}")
              println("${'$'}{items.take(0).isEmpty()}")
              match (items.next()) {
                case Some(pair) -> println("${'$'}{pair.0} ${'$'}{pair.1.size()}")
                case None -> println("empty")
              }
            }
            """.trimIndent(),
            """
            false 4
            Cons(0, Cons(1, Cons(2, Cons(3, Nil))))
            Cons(1, Cons(2, Cons(3, Cons(4, Nil))))
            Cons(0, Cons(2, Nil))
            Cons(0, Cons(1, Nil))
            true
            0 3
            """.trimIndent() + "\n",
        )
    }

    @Test
    fun `option functor and foldable`() {
        assertAgree(
            """
            namespace app

            using natsu.{Option, OptionFoldable, OptionFunctor, Some}

            def main(): Unit @io = {
              let doubled = OptionFunctor.map(Some(21), (x) => x * 2)
              println("${'$'}{doubled}")
              println("${'$'}{OptionFoldable.foldLeft(doubled, 0, (acc, x) => acc + x)}")
              let empty: Option[Int] = None
              println("${'$'}{OptionFoldable.foldLeft(empty, 7, (acc, x) => acc + x)}")
            }
            """.trimIndent(),
            "Some(42)\n42\n7\n",
        )
    }

    @Test
    fun `monad flatMap for option and list`() {
        assertAgree(
            """
            namespace app

            using natsu.{None, Option, OptionMonad, Some}
            using natsu.collection.{ListMonad, of2}

            def main(): Unit @io = {
              println("${'$'}{OptionMonad.point(5)}")
              println("${'$'}{OptionMonad.flatMap(Some(2), (x) => Some(x * 10))}")
              let empty: Option[Int] = None
              println("${'$'}{OptionMonad.flatMap(empty, (x) => Some(x))}")
              let expanded = ListMonad.flatMap(of2(1, 2), (x) => of2(x, x))
              println("${'$'}{expanded}")
              println("${'$'}{expanded.length()}")
            }
            """.trimIndent(),
            "Some(5)\nSome(20)\nNone\nCons(1, Cons(1, Cons(2, Cons(2, Nil))))\n4\n",
        )
    }

    @Test
    fun `applicative ap for option and list`() {
        assertAgree(
            """
            namespace app

            using natsu.{OptionApplicative, Some}
            using natsu.collection.{ListApplicative, of2}

            def main(): Unit @io = {
              println("${'$'}{OptionApplicative.point(7)}")
              println("${'$'}{OptionApplicative.ap(Some((x) => x + 1), Some(41))}")
              println("${'$'}{ListApplicative.ap(of2((x) => x + 1, (x) => x * 10), of2(1, 2))}")
            }
            """.trimIndent(),
            "Some(7)\nSome(42)\nCons(2, Cons(3, Cons(10, Cons(20, Nil))))\n",
        )
    }

    @Test
    fun `monad is a functor through trait inheritance`() {
        assertAgree(
            """
            namespace app

            using natsu.{Functor, Monad}
            using natsu.collection.{ListMonad, of2}

            def widen[F[_]](dict: Functor[F], fa: F[Int], f: (Int) -> Int): F[Int] @pure = dict.map(fa, f)

            def viaMonad[F[_]](dict: Monad[F], fa: F[Int], f: (Int) -> Int): F[Int] @pure = widen(dict, fa, f)

            def main(): Unit @io = {
              println("${'$'}{widen(ListMonad, of2(1, 2), (x) => x + 1)}")
              println("${'$'}{viaMonad(ListMonad, of2(3, 4), (x) => x * 2)}")
            }
            """.trimIndent(),
            "Cons(2, Cons(3, Nil))\nCons(6, Cons(8, Nil))\n",
        )
    }

    @Test
    fun `foldable combinators`() {
        assertAgree(
            """
            namespace app

            using natsu.{OptionFoldable, Some}
            using natsu.collection.{ListFoldable, of2}

            def main(): Unit @io = {
              let list = of2(1, 2)
              println("${'$'}{ListFoldable.length(list)}")
              println("${'$'}{ListFoldable.isEmpty(list)}")
              println("${'$'}{ListFoldable.exists(list, (x) => x == 2)}")
              println("${'$'}{ListFoldable.forAll(list, (x) => x > 0)}")
              println("${'$'}{ListFoldable.count(list, (x) => x > 1)}")
              println("${'$'}{ListFoldable.find(list, (x) => x > 1)}")
              println("${'$'}{ListFoldable.foldMap(list, 0, (x) => x * 2, (a, b) => a + b)}")
              println("${'$'}{OptionFoldable.find(Some(9), (x) => x > 5)}")
            }
            """.trimIndent(),
            "2\nfalse\ntrue\ntrue\n1\nSome(2)\n6\nSome(9)\n",
        )
    }

    @Test
    fun `result monad through a type lambda`() {
        assertAgree(
            """
            namespace app

            using natsu.{Failure, Functor, Monad, Result, ResultMonad, Success}

            def bump[F[_]](dict: Functor[F], value: F[Int]): F[Int] @pure = dict.map(value, (x) => x + 1)

            def lift[F[_]](value: F[Int], dict: Monad[F]): F[Int] @pure = dict.flatMap(value, (x) => dict.point(x + 1))

            def chain[F[_]](dict: Monad[F], value: F[Int]): F[Int] @pure = dict.flatMap(value, (x) => dict.point(x * 10))

            def main(): Unit @io = {
              let result: Monad[[X] =>> Result[X, String]] = ResultMonad
              println("${'$'}{result.point(1)}")
              println("${'$'}{result.map(Success(3), (x) => x + 1)}")
              println("${'$'}{result.flatMap(Success(2), (x) => Success(x * 10))}")
              println("${'$'}{result.ap(Success((x) => x * 2), Success(21))}")
              let bad: Result[Int, String] = Failure("boom")
              let badFunction: Result[(Int) -> Int, String] = Failure("missing")
              println("${'$'}{result.map(bad, (x) => x + 1)} ${'$'}{result.flatMap(bad, (x) => Success(x))}")
              println("${'$'}{result.ap(badFunction, Success(1))} ${'$'}{result.ap(Success((x) => x + 1), bad)}")
              println("${'$'}{ResultMonad.flatMap(Success(4), (x) => Success(x + 1))}")
              println("${'$'}{bump(result, Success(1))} ${'$'}{chain(result, Success(2))}")
              println("${'$'}{lift(Success(5), ResultMonad)} ${'$'}{lift(bad, ResultMonad)}")
              println("${'$'}{bump(ResultMonad, Failure("no"))}")
            }
            """.trimIndent(),
            """
            Success(1)
            Success(4)
            Success(20)
            Success(42)
            Failure(boom) Failure(boom)
            Failure(missing) Failure(boom)
            Success(5)
            Success(2) Success(20)
            Success(6) Failure(boom)
            Failure(no)
            """.trimIndent() + "\n",
        )
    }

    @Test
    fun `string utilities`() {
        assertAgree(
            """
            namespace app

            using natsu.{None, Option, Some}
            using natsu.collection.{List, Nil}
            using natsu.text.{charAt, chars, contains, drop, indexOf, isEmpty, length, lines, padEnd, padStart, repeat, replace, reverse, slice, split, substring, take, toInt, toUpperCase, trim}

            def main(): Unit @io = {
              println("${'$'}{length("natsu")} ${'$'}{isEmpty("")} ${'$'}{isEmpty("x")}")
              println("${'$'}{charAt("abc", 1)} ${'$'}{charAt("abc", 5)} ${'$'}{substring("abc", 1, 3)} ${'$'}{substring("abc", 1, 9)}")
              println("${'$'}{slice("hello", 1, 3)} ${'$'}{take("hello", 2)} ${'$'}{drop("hello", 2)} ${'$'}{indexOf("hello", "ll")}")
              println("${'$'}{reverse("abc")} ${'$'}{repeat("ab", 3)} ${'$'}{padStart("7", 3, '0')} ${'$'}{padEnd("7", 3, '.')}")
              println("${'$'}{toUpperCase("aBc")} ${'$'}{trim("  x  ")} ${'$'}{contains("hello", "ell")} ${'$'}{replace("a-b-c", "-", "+")}")
              println("${'$'}{split("a,b,c", ",")}")
              println("${'$'}{lines("one\ntwo")}")
              println("${'$'}{chars("ab")}")
              println("${'$'}{toInt("42")} ${'$'}{toInt("-42")} ${'$'}{toInt("+7")} ${'$'}{toInt("")} ${'$'}{toInt("4x")} ${'$'}{toInt("-")}")
            }
            """.trimIndent(),
            """
            5 true false
            Some(b) None Some(bc) None
            el he llo Some(2)
            cba ababab 007 7..
            ABC x true a+b+c
            Cons(a, Cons(b, Cons(c, Nil)))
            Cons(one, Cons(two, Nil))
            Cons(a, Cons(b, Nil))
            Some(42) Some(-42) Some(7) None None None
            """.trimIndent() + "\n",
        )
    }

    @Test
    fun `numeric utilities and conversions`() {
        assertAgree(
            """
            namespace app

            using natsu.{abs, absDouble, max, maxDouble, min, minDouble, toDouble, toInt, toRadixString}

            def main(): Unit @io = {
              println("${'$'}{abs(-5)} ${'$'}{abs(5)} ${'$'}{min(-2, 3)} ${'$'}{max(-2, 3)}")
              println("${'$'}{absDouble(-1.5)} ${'$'}{minDouble(2.5, -1.0)} ${'$'}{maxDouble(2.5, -1.0)}")
              println("${'$'}{toDouble(3)} ${'$'}{toDouble(-2)}")
              println("${'$'}{toInt(3.9)} ${'$'}{toInt(-3.9)} ${'$'}{toInt(2.0)}")
              println("${'$'}{toRadixString(255, 16)} ${'$'}{toRadixString(-10, 2)} ${'$'}{toRadixString(0, 36)}")
            }
            """.trimIndent(),
            """
            5 5 -2 3
            1.5 -1.0 2.5
            3.0 -2.0
            3 -3 2
            ff -1010 0
            """.trimIndent() + "\n",
        )
    }

    @Test
    fun `result methods`() {
        assertAgree(
            """
            namespace app

            using natsu.{Failure, Result, Success}

            def main(): Unit @io = {
              let ok: Result[Int, String] = Success(1)
              let bad: Result[Int, String] = Failure("boom")
              println("${'$'}{ok.isSuccess()} ${'$'}{bad.isSuccess()} ${'$'}{bad.isFailure()}")
              println("${'$'}{ok.getOrElse(0)} ${'$'}{bad.getOrElse(7)}")
              println("${'$'}{ok.map((x) => x + 1)} ${'$'}{bad.map((x) => x + 1)}")
              println("${'$'}{ok.mapError((e) => e + "!")} ${'$'}{bad.mapError((e) => e + "!")}")
              println("${'$'}{ok.flatMap((x) => Success(x * 10))} ${'$'}{bad.flatMap((x) => Success(x * 10))}")
              println("${'$'}{ok.orElse(Failure("fallback"))} ${'$'}{bad.orElse(Failure("fallback"))}")
              println("${'$'}{ok.toOption()} ${'$'}{bad.toOption()} ${'$'}{ok.getError()} ${'$'}{bad.getError()}")
            }
            """.trimIndent(),
            """
            true false true
            1 7
            Success(2) Failure(boom)
            Success(1) Failure(boom!)
            Success(10) Failure(boom)
            Success(1) Failure(fallback)
            Some(1) None None Some(boom)
            """.trimIndent() + "\n",
        )
    }
}
