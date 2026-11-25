/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

import async_callbacks.*
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class AsyncCallbacksTest {
    /** A store whose methods suspend before they answer, so Rust has to wait for them. */
    class MapStore(initial: Map<String, String> = emptyMap()) : Store {
        val entries = initial.toMutableMap()

        override suspend fun get(key: String): String {
            delay(1)
            return entries[key] ?: throw StoreException.NotFound(key)
        }

        override suspend fun put(key: String, value: String) {
            delay(1)
            entries[key] = value
        }

        override suspend fun count(): ULong {
            delay(1)
            return entries.size.toULong()
        }
    }

    @Test
    fun rustAwaitsAValueFromKotlin() = runTest {
        fetch(MapStore(mapOf("a" to "1")), "a") shouldBe "1"
    }

    @Test
    fun rustAwaitsAnErrorFromKotlin() = runTest {
        shouldThrow<StoreException.NotFound> {
            fetch(MapStore(), "missing")
        }.key shouldBe "missing"
    }

    @Test
    fun rustAwaitsKotlinMethodsThatReturnNothing() = runTest {
        val store = MapStore(mapOf("a" to "1"))
        putThenCount(store, "b", "2") shouldBe 2UL
        store.entries shouldBe mapOf("a" to "1", "b" to "2")
    }
}
