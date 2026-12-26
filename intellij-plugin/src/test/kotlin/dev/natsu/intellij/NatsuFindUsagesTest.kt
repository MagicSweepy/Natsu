package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor

class NatsuFindUsagesTest : BasePlatformTestCase() {
    fun testFindUsagesFindsCallSites() {
        val code = """
            namespace app

            def hello(): Unit = ()

            def main(): Unit = hello()
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val element = file.findElementAt(code.indexOf("def hello") + "def ".length)
        assertNotNull(element)
        val factory = NatsuFindUsagesHandlerFactory()
        assertTrue(factory.canFindUsages(element!!))
        val handler = factory.createFindUsagesHandler(element, false)
        val usages = arrayListOf<UsageInfo>()
        val result = handler.processElementUsages(
            element,
            Processor { usage ->
                usages.add(usage)
                true
            },
            handler.findUsagesOptions,
        )

        assertTrue(result)
        assertTrue(usages.any { it.file?.name == "test.nat" && it.element?.text == "hello" })
    }

    fun testFindUsagesFindsLocalVariable() {
        val code = """
            namespace app

            def main(limit: Int): Int = {
              let count = 1
              count + limit
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val element = file.findElementAt(code.indexOf("let count") + "let ".length)
        assertNotNull(element)
        val handler = NatsuFindUsagesHandlerFactory().createFindUsagesHandler(element!!, false)
        val usages = arrayListOf<UsageInfo>()
        val result = handler.processElementUsages(
            element,
            Processor { usage ->
                usages.add(usage)
                true
            },
            handler.findUsagesOptions,
        )

        assertTrue(result)
        assertTrue(usages.any { it.element?.text == "count" })
    }

    fun testFindUsagesFindsMemberUsage() {
        val code = """
            namespace app

            object Math {
              def twice(value: Int): Int = value + value
            }

            def main(): Int = Math.twice(2)
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val element = file.findElementAt(code.indexOf("def twice") + "def ".length)
        assertNotNull(element)
        val handler = NatsuFindUsagesHandlerFactory().createFindUsagesHandler(element!!, false)
        val usages = arrayListOf<UsageInfo>()
        val result = handler.processElementUsages(
            element,
            Processor { usage ->
                usages.add(usage)
                true
            },
            handler.findUsagesOptions,
        )

        assertTrue(result)
        assertTrue(usages.any { it.element?.text == "twice" })
    }

    fun testFindUsagesFindsInstanceMemberUsage() {
        val code = """
            namespace app

            class Box(let value: Int) {
              def get(): Int = value
            }

            def main(): Int = {
              let box = Box(1)
              box.get()
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val element = file.findElementAt(code.indexOf("def get") + "def ".length)
        assertNotNull(element)
        val handler = NatsuFindUsagesHandlerFactory().createFindUsagesHandler(element!!, false)
        val usages = arrayListOf<UsageInfo>()
        val result = handler.processElementUsages(
            element,
            Processor { usage ->
                usages.add(usage)
                true
            },
            handler.findUsagesOptions,
        )

        assertTrue(result)
        assertTrue(usages.any { it.element?.text == "get" })
    }
}
