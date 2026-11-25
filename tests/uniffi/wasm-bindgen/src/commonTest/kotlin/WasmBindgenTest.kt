/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import wasm_bindgen.absolute
import wasm_bindgen.jsonString

class WasmBindgenTest {
    @Test
    fun rustCallsAJavaScriptFunction() {
        absolute(-2.5) shouldBe 2.5
    }

    @Test
    fun rustPassesStringsToJavaScriptAndBack() {
        jsonString("hi") shouldBe "\"hi\""
    }
}
