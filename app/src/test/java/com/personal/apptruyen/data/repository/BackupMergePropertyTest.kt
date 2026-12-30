package com.personal.apptruyen.data.repository

import com.personal.apptruyen.util.TextReplacementHelper
import com.personal.apptruyen.util.TextReplacementItem
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Locale

class BackupMergePropertyTest {

    private val fromArb: Arb<String> = Arb.element("abc", "ABC", "đạo", "Đạo", "linh", "hồn", "qi", "QI")
    private val toArb: Arb<String> = Arb.element("x", "y", "thần", "ma", "tiên", "")

    private val itemListJsonArb: Arb<String> =
        Arb
            .list(
                arbitrary {
                    TextReplacementItem(
                        from = fromArb.bind(),
                        to = toArb.bind(),
                        caseSensitive = Arb.boolean().bind(),
                    )
                },
                range = 0..6,
            ).let { listArb ->
                arbitrary {
                    val list = listArb.bind()
                    if (list.isEmpty()) "" else TextReplacementHelper.serializeReplacementItems(list)
                }
            }

    private fun keyOf(item: TextReplacementItem): Pair<String, Boolean> {
        val normalized = if (item.caseSensitive) item.from else item.from.lowercase(Locale.ROOT)
        return normalized to item.caseSensitive
    }

    @Test
    fun `mergeStoryReplacements satisfies identity, idempotence, prefix preservation, union completeness, and associativity`() =
        runTest {
            checkAll(
                PropTestConfig(seed = 20261229L, iterations = 100),
                itemListJsonArb,
                itemListJsonArb,
                itemListJsonArb,
            ) { aJson, bJson, cJson ->
                // Blank identity
                assertEquals(bJson, BackupRepository.mergeStoryReplacements("", bJson))
                assertEquals(aJson, BackupRepository.mergeStoryReplacements(aJson, ""))

                val aItems = TextReplacementHelper.parseReplacementItems(aJson)
                val bItems = TextReplacementHelper.parseReplacementItems(bJson)
                val cItems = TextReplacementHelper.parseReplacementItems(cJson)

                // Idempotence
                val selfMerged = TextReplacementHelper.parseReplacementItems(BackupRepository.mergeStoryReplacements(aJson, aJson))
                assertEquals(aItems, selfMerged)

                // Prefix preservation & union key completeness
                val abJson = BackupRepository.mergeStoryReplacements(aJson, bJson)
                val abItems = TextReplacementHelper.parseReplacementItems(abJson)
                assertEquals(aItems, abItems.take(aItems.size))

                val expectedKeys = (aItems + bItems).map(::keyOf).toSet()
                assertEquals(expectedKeys, abItems.map(::keyOf).toSet())

                // Uniqueness preservation when existing list is non-empty with unique keys
                // (empty existing list preserves backupJson verbatim per blank-identity contract)
                val uniqueA = aItems.distinctBy(::keyOf)
                if (uniqueA.isNotEmpty()) {
                    val uniqueAJson = TextReplacementHelper.serializeReplacementItems(uniqueA)
                    val mergedUnique =
                        TextReplacementHelper.parseReplacementItems(
                            BackupRepository.mergeStoryReplacements(uniqueAJson, bJson),
                        )
                    val mergedUniqueKeys = mergedUnique.map(::keyOf)
                    assertEquals(mergedUniqueKeys.toSet().size, mergedUniqueKeys.size)
                }

                // Key-set associativity across 3 inputs
                val leftAssoc =
                    TextReplacementHelper
                        .parseReplacementItems(
                            BackupRepository.mergeStoryReplacements(abJson, cJson),
                        ).map(::keyOf)
                        .toSet()
                val bcJson = BackupRepository.mergeStoryReplacements(bJson, cJson)
                val rightAssoc =
                    TextReplacementHelper
                        .parseReplacementItems(
                            BackupRepository.mergeStoryReplacements(aJson, bcJson),
                        ).map(::keyOf)
                        .toSet()
                assertEquals((aItems + bItems + cItems).map(::keyOf).toSet(), leftAssoc)
                assertEquals(leftAssoc, rightAssoc)
            }
        }
}
