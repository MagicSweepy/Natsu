# Natsu <img src="logo.svg" alt="logo" width="160" align="right" style="margin-left: 16px; vertical-align: middle">

![Platform](https://img.shields.io/badge/Platform-JVM-red.svg)
[![Based Language](https://img.shields.io/badge/Based%20Language-Kotlin-purple.svg)]()
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](https://github.com/MagicSweepy/Natsu/blob/main/LICENSE)

An *Experimental Programming Language* on JVM platform, reference with **Scala 3**, **Kotlin** and **Koka**.
The language is intended more for *learning* than for *engineering*, but it still has [**Gradle Plugin**](gradle-plugin)
and [**IntelliJ IDEA Plugin**](intellij-plugin), so you can use it in application.

## :books: Features

<details><summary><b>Functional Programming with Effect-First design</b></summary>

#### Effect / Parameterized Effect
```natsu
effect state[S] {
  def get(): S
  def put(value: S): Unit
}

def runState[S, A](initial: S, action: () -> A @state[S]): (A, S) @pure = {
  let current by state(initial = initial)
  let result = handle {
    action()
  } with {
    get() -> resume(current)
    put(value) -> {
      current = value
      resume(())
    }
  }
  (result, current)
}
```

#### HKT / Type Constructor

```natsu
trait Functor[F[_]] {
  def map[A, B, E](fa: F[A], f: (A) -> B @E): F[B] @E
}
```

#### Type Lambda

```natsu
def use(f: Functor[[X] =>> Either[String, X]]): Unit = ()
```

</details>

<details><summary><b>Syntax Sugar</b></summary>

#### Symbolic Name
```natsu
class **(let *: Int, let &&: Int)
```

#### Operator & Infix
```natsu
operator def +(a: Vec, b: Vec): Vec = a // a + b

infix def Box.withRight(right: Box) // a withRight b
```

#### Trailing Lambda
```natsu
def combine(f: (Int, Int) -> Int): Int = f(1, 2)

def main(): Int = combine { it + it }
```

#### Extension & Top Level Function

```natsu
def [A] Box[A].unwrap(): A = self
```

#### Inline / Non-Inline Function & class

```natsu
inline def foo(a: Int) // expanded in calling content

inline class Record(let a: Int) // unboxed value class
```

</details>