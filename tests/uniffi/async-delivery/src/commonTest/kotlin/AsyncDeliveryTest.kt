/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

import async_delivery.*
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class AsyncDeliveryTest {
    @Test
    fun synchronousFunctionsSuspend() = runTest {
        add(2u, 3u) shouldBe 5u
    }

    @Test
    fun synchronousFunctionsThrowTheirErrors() = runTest {
        checkedDiv(6u, 3u) shouldBe 2u
        shouldThrow<MathException.DivisionByZero> { checkedDiv(1u, 0u) }
    }

    @Test
    fun thePrimaryConstructorIsTheCompanionsInvoke() = runTest {
        val counter = Counter(5u)
        counter.increment() shouldBe 6u
        counter.value() shouldBe 6u
    }

    @Test
    fun alternateConstructorsSuspend() = runTest {
        Counter.parse("7").value() shouldBe 7u
        shouldThrow<MathException.NotANumber> { Counter.parse("seven") }
    }

    @Test
    fun anAsyncPrimaryConstructorIsTheCompanionsInvoke() = runTest {
        Later(3u).value() shouldBe 3u
    }

    @Test
    fun objectTraitMethodsSuspend() = runTest {
        val a = Label("a")
        val alsoA = Label("a")
        val b = Label("b")
        a.asyncToString() shouldBe "Label(a)"
        a.asyncEquals(alsoA) shouldBe true
        a.asyncEquals(b) shouldBe false
        a.asyncHashCode() shouldBe alsoA.asyncHashCode()
        (a.asyncCompareTo(b) < 0) shouldBe true
    }

    @Test
    fun recordMethodsAndTraitMethodsSuspend() = runTest {
        val point = Point(3, 4)
        point.lengthSquared() shouldBe 25
        point.asyncToString() shouldBe "(3, 4)"
        point.asyncEquals(Point(3, 4)) shouldBe true
        (point.asyncCompareTo(Point(3, 5)) < 0) shouldBe true
    }

    @Test
    fun rustAwaitsAsyncMethodsImplementedInKotlin() = runTest {
        val doubler = object : Doubler {
            override suspend fun double(value: UInt): UInt = value * 2u
        }
        doubleWith(doubler, 21u) shouldBe 42u
    }
}
