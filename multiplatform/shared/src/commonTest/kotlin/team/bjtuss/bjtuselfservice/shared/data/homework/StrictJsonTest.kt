package team.bjtuss.bjtuselfservice.shared.data.homework

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class StrictJsonTest {
    @Test
    fun rejectsDeepContainersWithoutConsumingTheCallStack() {
        fun array(n: Int) = "[".repeat(n) + "1" + "]".repeat(n)
        assertNotNull(parseStrictJsonArray(array(64)))
        assertNull(parseStrictJsonArray(array(65)))
        assertNull(parseStrictJsonArray("[".repeat(65) + "]".repeat(65)))
        assertNull(parseStrictJsonArray(array(10_000)))
        assertNull(parseStrictJsonObject("""{"key":""".repeat(10_000) + "1" + "}".repeat(10_000)))
        assertNotNull(parseStrictJsonObject("""{"key":"[[[[","items":[true,null]}"""))
    }

    @Test
    fun rejectsExcessiveNodeCountsAndLongDocuments() {
        assertNull(parseStrictJsonArray("[" + "0,".repeat(250_000) + "1]"))
        assertNull(parseStrictJsonObject("{}" + " ".repeat(8 * 1024 * 1024)))
    }
}
