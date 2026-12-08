package com.personal.apptruyen.util

import com.personal.apptruyen.tts.TtsManager
import kotlinx.collections.immutable.persistentListOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.text.Normalizer

class TtsAuthorNoteSkipHelperTest {
    private val sixStoryParagraphs =
        listOf(
            "Hàn Lập lặng lẽ bước đi trong rừng sâu, ánh trăng chiếu xuống mặt đất tạo nên những bóng cây dài.",
            "Gió đêm thổi qua làm lá cây xào xạc, không gian tĩnh mịch đến rợn người.",
            "Hắn vận chuyển công pháp trong cơ thể, linh lực từ từ hồi phục sau trận chiến kịch liệt.",
            "Phía trước xuất hiện một tòa cổ điện đổ nát, rêu phong phủ kín những bức tường đá.",
            "Hắn cẩn thận phóng xuất thần thức dò xét xung quanh trước khi bước qua cánh cổng.",
            "Hàn Lập phất tay áo thu chiếc hộp ngọc vào túi trữ vật rồi lập tức xoay người rời đi.",
        )

    @Test
    fun `TC-01 Group A1 and A2 author note and mini-theater prefixes with punctuation or brackets in chapter tail are cut`() {
        val nfdAuthorPrefix =
            Normalizer.normalize("Lời tác giả: Hẹn gặp lại vào ngày mai.", Normalizer.Form.NFD)

        val groupA1AndA2Samples =
            listOf(
                "PS: Hôm nay hơi bận nên chỉ lên được một chương thôi.",
                "P/S: Cảm ơn mọi người đã theo dõi chương mới.",
                "P.S: Ngày mai tác giả sẽ bù thêm một chương.",
                "Ps1: Hôm nay có việc đột xuất.",
                "Ps2: Mai bù canh.",
                "Lời tác giả: Hẹn gặp lại các đạo hữu vào tối mai.",
                "Tác giả nói - Chương sau sẽ vào cao trào.",
                "Tác giả có lời: Quyển 1 đến đây là kết thúc.",
                "Tác giả có lời muốn nói: Cảm ơn mọi người đã đồng hành.",
                "Tác giả nhắn: Cuối tháng nhớ bỏ phiếu nhé.",
                "Lời của tác giả: Chúc anh em đọc truyện vui vẻ.",
                "Ngoài lề: Hôm nay trời mưa to quá.",
                "Tâm sự tác giả: Viết đến chương này thật nhiều cảm xúc.",
                "(Lời tác giả) Hôm nay lên chương hơi trễ.",
                "[Lời tác giả: Cảm ơn các bạn độc giả]",
                "【Tác giả nói: Ngày mai 3 canh】",
                "「PS: Cầu nguyệt phiếu cuối tháng」",
                "- PS: Hôm nay chỉ có một chương.",
                "* Lời tác giả: Cảm ơn mọi người.",
                nfdAuthorPrefix,
                "Tiểu kịch trường: Tiểu Hắc nhìn Hàn Lập hỏi sao ngươi chạy nhanh thế?",
                "Kịch trường nhỏ: Hậu trường cảnh chiến đấu hôm nay.",
                "Phiên ngoại nhỏ: Câu chuyện bên lề của Hàn Lập.",
            )

        for (prefixParagraph in groupA1AndA2Samples) {
            val eightParagraphs =
                sixStoryParagraphs +
                    listOf(
                        prefixParagraph,
                        "Cầu nguyệt phiếu!",
                    )

            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = eightParagraphs,
                    globalSkipEnabled = true,
                )

            assertEquals(
                6,
                filtered.size,
                "Failed to cut from index 6 for sample: $prefixParagraph",
            )
            assertEquals(sixStoryParagraphs, filtered)
        }
    }

    @Test
    fun `TC-02 Group A1 and A2 negative cases do NOT cut narrative sentences or mid-tail translator footnotes`() {
        // (a) Narrative sentences starting with similar words or followed by dialogue quote
        val narrativeEndings =
            listOf(
                "Ngoài lề đường có một tiệm rèn cũ kỹ đang đỏ lửa.",
                "Tác giả nói gì thì độc giả cũng chẳng quan tâm.",
                "Tác giả nói: “Ta sẽ không viết nữa.”",
            )

        for (ending in narrativeEndings) {
            val paragraphs = sixStoryParagraphs + ending
            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = paragraphs,
                    globalSkipEnabled = true,
                )
            assertEquals(paragraphs.size, filtered.size, "Should not cut narrative ending: $ending")
        }

        // (b) 20-paragraph chapter with inline translator note / mini-theater at index 16 followed by 3 normal paragraphs (17..19)
        val twentyWithFootnote =
            (0 until 16).map { "Đoạn truyện chính thứ ${it + 1}: Hàn Lập đang tu luyện trong mật thất." } +
                listOf(
                    "(T/N: Linh thạch là đá chứa linh khí trong giới tu tiên)",
                    "Đoạn 18: Hàn Lập nắm chặt viên linh thạch trong lòng bàn tay, cảm nhận linh khí thuần khiết.",
                    "Đoạn 19: Hắn thở phào một hơi rồi tiếp tục vận chuyển công pháp tầng thứ tư.",
                    "Đoạn 20: Ngoài cửa động phủ, ánh nắng ban mai đã bắt đầu chiếu rọi.",
                )
        val filteredFootnote =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = twentyWithFootnote,
                globalSkipEnabled = true,
            )
        assertEquals(20, filteredFootnote.size)

        val twentyWithMiniTheater =
            (0 until 16).map { "Đoạn truyện chính thứ ${it + 1}: Hàn Lập đang tu luyện trong mật thất." } +
                listOf(
                    "Tiểu kịch trường: Một đoạn bình luận ngắn giữa chương.",
                    "Đoạn 18: Hàn Lập nắm chặt viên linh thạch trong lòng bàn tay, cảm nhận linh khí thuần khiết.",
                    "Đoạn 19: Hắn thở phào một hơi rồi tiếp tục vận chuyển công pháp tầng thứ tư.",
                    "Đoạn 20: Ngoài cửa động phủ, ánh nắng ban mai đã bắt đầu chiếu rọi.",
                )
        val filteredMiniTheater =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = twentyWithMiniTheater,
                globalSkipEnabled = true,
            )
        assertEquals(20, filteredMiniTheater.size)

        // (c) 8-paragraph chapter with translator note at the very last paragraph (index = 7) -> cut index 7
        val eightWithTranslatorEnd =
            sixStoryParagraphs +
                listOf(
                    "Đoạn 7: Hàn Lập bước vào truyền tống trận.",
                    "Lời dịch giả: Cảm ơn các bạn đã đọc!",
                )
        val filteredTranslatorEnd =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = eightWithTranslatorEnd,
                globalSkipEnabled = true,
            )
        assertEquals(7, filteredTranslatorEnd.size)
        assertEquals(eightWithTranslatorEnd.take(7), filteredTranslatorEnd)
    }

    @Test
    fun `TC-03 Group B separator line cuts when followed by valid author note and preserves scene breaks`() {
        val separators = listOf("---", "***", "===", "~~~", "———", "───", "___", "+++", "###")

        // (a) Positive case: 8 paragraphs where index 5 is separator, index 6 is short intermediate note, index 7 is valid vote request
        for (sep in separators) {
            val eightParagraphs =
                sixStoryParagraphs.take(5) +
                    listOf(
                        sep,
                        "Hôm nay nhà có việc đột xuất nên chỉ có một chương.",
                        "Cầu nguyệt phiếu của mọi người!",
                    )
            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = eightParagraphs,
                    globalSkipEnabled = true,
                )
            assertEquals(5, filtered.size, "Failed to cut from separator '$sep' at index 5")
            assertEquals(sixStoryParagraphs.take(5), filtered)
        }

        // (b) Negative Scene Break: 20 paragraphs where index 16 is "***" / "---" followed by 3 normal story paragraphs (17..19)
        for (sceneBreak in listOf("***", "---")) {
            val twentyWithSceneBreak =
                (0 until 16).map { "Đoạn ${it + 1}: Hàn Lập đang phi hành trên bầu trời." } +
                    listOf(
                        sceneBreak,
                        "Đoạn 18: Ba ngày sau, tại một hòn đảo hoang vắng giữa biển khơi.",
                        "Đoạn 19: Hàn Lập đáp xuống một mỏm đá cao nhìn ra bốn phía mênh mông.",
                        "Đoạn 20: Mặt biển phẳng lặng như gương không một bóng thuyền bè qua lại.",
                    )
            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = twentyWithSceneBreak,
                    globalSkipEnabled = true,
                )
            assertEquals(20, filtered.size, "Scene break '$sceneBreak' should NOT be cut")
        }
    }

    @Test
    fun `TC-04 Group B with TextFormatHelper content anchor cuts accurately when long paragraph shifts indices`() {
        val longParagraphOver600Chars =
            listOf(
                "Hàn Lập đứng trên đỉnh núi cao nhìn xuống biển mây mênh mông phía dưới, lòng tràn đầy suy tư về con đường tu tiên đầy chông gai phía trước.",
                "Đã hơn trăm năm trôi qua kể từ ngày hắn rời khỏi quê nhà nhỏ bé để bước chân vào giới tu chân đầy rẫy hiểm nguy này.",
                "Bao nhiêu bằng hữu năm xưa giờ đây người đã tọa hóa, người thì bế quan khổ tu không rõ tung tích nơi chân trời góc bể.",
                "Hắn khẽ thở dài một tiếng, bàn tay nắm chặt thanh trường kiếm màu xanh biếc đang tỏa ra hàn khí lạnh lẽo thấu xương.",
                "Dù phía trước có là vạn kiếp bất phục, hắn cũng quyết tâm phải tìm cho ra chân tướng của bí cảnh Thượng Cổ kia.",
                "Chỉ cần vượt qua được bình cảnh Nguyên Anh kỳ này, thiên địa rộng lớn sẽ thực sự mở ra một trang hoàn toàn mới.",
                "Ánh bình minh bắt đầu ló dạng nơi chân trời phía đông, nhuộm đỏ cả một vùng biển mây trắng xóa.",
            ).joinToString(" ")
        assertTrue(longParagraphOver600Chars.length > 600)

        val rawStoryBody =
            listOf(
                "Đoạn mở đầu: Gió núi thổi mạnh qua vách đá dựng đứng.",
                "Đoạn thứ hai: Hàn Lập bước ra khỏi thạch thất sau ba tháng bế quan.",
                longParagraphOver600Chars,
                "Đoạn thứ tư: Một đạo kim quang từ chân trời bay tới rơi vào tay hắn.",
                "Đoạn thứ năm: Hắn đọc xong truyền âm phù liền lập tức khởi hành.",
            ).joinToString("\n\n")

        for (rawSeparator in listOf("***", "###")) {
            val rawContent =
                "$rawStoryBody\n\n$rawSeparator\n\n" +
                    "Hôm nay tác giả bận việc gia đình nên chỉ có một chương.\n\n" +
                    "Cầu nguyệt phiếu của các độc giả!"

            val formattedContent = TextFormatHelper.formatChapter(rawContent)
            val splitParagraphs = TtsManager.splitIntoParagraphs(formattedContent)

            val result =
                TtsAuthorNoteSkipHelper.filterChapterForTts(
                    processedContent = formattedContent,
                    splitParagraphs = splitParagraphs,
                    globalSkipEnabled = true,
                    storyConfig = null,
                    rawContent = rawContent,
                    autoFormatEnabled = true,
                )

            assertEquals(2, result.skippedParagraphCount, "Expected 2 tail paragraphs skipped for separator $rawSeparator")
            assertEquals(splitParagraphs.dropLast(2), result.ttsParagraphs)
            assertTrue(result.ttsParagraphs.none { it.contains("Hôm nay tác giả bận việc") })
            assertTrue(result.ttsParagraphs.none { it.contains("Cầu nguyệt phiếu") })
        }
    }

    @Test
    fun `TC-05 Group C thank you with web novel donation terms and multi-paragraph author suffix`() {
        // (a) Single tail paragraph matching Group C
        val groupCSamples =
            listOf(
                "Cảm ơn đại gia Vũ Phong đã đánh thưởng 1000 điểm tệ",
                "Đa tạ các đạo hữu đã ủng hộ nguyệt phiếu",
                "Thanks các thư hữu đã donate và bầu phiếu",
                "Cảm ơn độc giả đã tự động đặt mua chương mới",
            )
        for (sample in groupCSamples) {
            val paragraphs = sixStoryParagraphs + sample
            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = paragraphs,
                    globalSkipEnabled = true,
                )
            assertEquals(sixStoryParagraphs, filtered, "Failed to cut Group C sample: $sample")
        }

        // (b) 20-paragraph chapter with 3 consecutive author notes at indices 17, 18, 19 (Group C -> Group D -> Group A1)
        val twentyParagraphs =
            (0 until 17).map { "Đoạn truyện thứ ${it + 1}: Nội dung chiến đấu hấp dẫn." } +
                listOf(
                    "Cảm ơn các thư hữu đã đánh thưởng 500 điểm tệ.",
                    "Cuối tháng rồi, cầu nguyệt phiếu!",
                    "PS: Mai tác giả bù canh.",
                )
        val filteredTwenty =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = twentyParagraphs,
                globalSkipEnabled = true,
            )
        assertEquals(17, filteredTwenty.size)
        assertEquals(twentyParagraphs.take(17), filteredTwenty)
    }

    @Test
    fun `TC-06 Group D vote requests and canh update context within 30 chars are cut`() {
        val groupDSamples =
            listOf(
                "Cuối tháng rồi, cầu nguyệt phiếu, cầu phiếu đề cử, cầu đặt mua!",
                "Canh 2 sẽ cập nhật lúc 10h tối nay, hôm nay gia canh trả nợ chương",
                "Đệ tam canh lên sóng, cầu nguyệt phiếu của độc giả!",
                "Hôm nay cập nhật 2 chương, chúc mọi người đọc truyện vui vẻ!",
                "Cảm ơn các bạn đã theo dõi.",
                "Xin một vé đề cử cho truyện!",
            )

        for (sample in groupDSamples) {
            assertTrue(
                TtsAuthorNoteSkipHelper.isAuthorNoteParagraph(sample),
                "Expected isAuthorNoteParagraph == true for: $sample",
            )
            val paragraphs = sixStoryParagraphs + sample
            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = paragraphs,
                    globalSkipEnabled = true,
                )
            assertEquals(sixStoryParagraphs, filtered, "Failed to cut Group D sample: $sample")
        }
    }

    @Test
    fun `TC-07 comprehensive false-positive guard for dialogues historical canh compound cau words and suffix constraint`() {
        val falsePositiveTailSamples =
            listOf(
                // (1) Dialogues in quotes / dashes / brackets
                "\"Đa tạ đạo hữu đã đánh thưởng!\"",
                "Hàn Lập nói: “Cảm ơn minh chủ đã tặng thưởng!”",
                "- Đa tạ đạo hữu đã ủng hộ!",
                "— Cảm ơn lão bản đã tặng quà!",
                "「Đa tạ đạo hữu đã ủng hộ!」",
                "『Cảm ơn đại gia!』",
                // (2) Historical watch time "canh N" with "tối nay" / "ngày mai" / "mọi người"
                "Đến canh 3, hắn lặng lẽ rời phủ.",
                "Hắn quyết định canh 3 tối nay sẽ lẻn vào phủ Thành chủ.",
                "Canh 2 ngày mai, mọi người tập trung ở cổng thành.",
                "Lúc canh 10 cả thành đã ngủ say.",
                "Tiểu nhị, thêm canh!",
                // (3) System / urban / writer narrative sentences
                "Hệ thống thông báo: hôm nay cập nhật nhiệm vụ mới, phần thưởng gấp đôi.",
                "Nhân viên cúi đầu cảm ơn quý khách đã đặt mua.",
                "Tác giả nói gì thì độc giả cũng chẳng quan tâm.",
                // (4) Compound words with "cầu" at the very last paragraph of the chapter (index = total - 1, Fix R3-01 & R4-04)
                "Lão giả yêu cầu chia sẻ một nửa số linh thạch.",
                "Hệ thống yêu cầu bình luận về nhiệm vụ vừa hoàn thành.",
                "Khách hàng yêu cầu đặt mua thêm mười thanh kiếm.",
                "Triều đình có nhu cầu đặt mua toàn bộ số lương thảo này.",
                "Hắn nhận được yêu cầu chương trình huấn luyện mới.",
                "Khách hàng yêu\u00A0cầu đặt mua thêm mười thanh kiếm.",
                "Khách hàng yêu  cầu đặt mua thêm mười thanh kiếm.",
                // Advisory R4-01 guards
                "Cô ra ga xin một vé tàu về quê.",
                "Hắn thầm cảm ơn độc giả trong lòng.",
            )

        for (sample in falsePositiveTailSamples) {
            assertFalse(
                TtsAuthorNoteSkipHelper.isAuthorNoteParagraph(sample),
                "Expected isAuthorNoteParagraph == false for: $sample",
            )
            // Place at the very last paragraph of a 20-paragraph chapter (index = 19)
            val twentyParagraphs =
                (0 until 19).map { "Đoạn ${it + 1}: Nội dung chương truyện chính." } + sample
            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = twentyParagraphs,
                    globalSkipEnabled = true,
                )
            assertEquals(20, filtered.size, "Should NOT cut false positive at index 19: $sample")
        }

        // (5) Negative Suffix Constraint (N-02): 20 paragraphs where index 15 matches Group C/D but is followed by 4 normal paragraphs (16..19)
        val twentyWithMidTailMatch =
            (0 until 15).map { "Đoạn ${it + 1}: Nội dung truyện chính." } +
                listOf(
                    "Hắn đăng chương mới, khu bình luận đầy độc giả cầu nguyệt phiếu, cảm ơn độc giả đã đánh thưởng.",
                    "Đoạn 17: Tắt màn hình máy tính, hắn đứng dậy pha một ly cà phê nóng.",
                    "Đoạn 18: Ngoài cửa sổ, những ánh đèn đường vàng vọt chiếu xuống mặt đường ướt mưa.",
                    "Đoạn 19: Điện thoại trên bàn bất ngờ đổ chuông báo có cuộc gọi từ số lạ.",
                    "Đoạn 20: Hắn nhìn màn hình hồi lâu rồi mới chậm rãi bắt máy.",
                )
        val filteredMidTail =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = twentyWithMidTailMatch,
                globalSkipEnabled = true,
            )
        assertEquals(20, filteredMidTail.size)
    }

    @Test
    fun `TC-08 explicit Group A1 author note inside quotes or dashes IS detected and cut`() {
        val quotedOrDashedAuthorNotes =
            listOf(
                "\"PS: Hôm nay tác giả xin phép nghỉ một canh.\"",
                "“Lời tác giả: Cảm ơn mọi người.”",
                "- PS: Cầu nguyệt phiếu!",
            )

        for (note in quotedOrDashedAuthorNotes) {
            assertTrue(
                TtsAuthorNoteSkipHelper.isAuthorNoteParagraph(note),
                "Expected explicit author note to be detected: $note",
            )
            val paragraphs = sixStoryParagraphs + note
            val filtered =
                TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                    paragraphs = paragraphs,
                    globalSkipEnabled = true,
                )
            assertEquals(sixStoryParagraphs, filtered)
        }
    }

    @Test
    fun `TC-09 tail window scan limit 25 percent min 3 max 12 protects body paragraphs`() {
        val twentyParagraphs =
            listOf(
                "Đoạn 1: Hàn Lập bước vào căn phòng cổ.",
                "Đoạn 2: Trên bàn gỗ có một bức thư đã ố vàng.",
                "PS: Đây là bức thư nhân vật chính để lại trên bàn.",
            ) + (4..20).map { "Đoạn $it: Nội dung truyện bình thường tiếp diễn." }

        assertEquals(15, TtsAuthorNoteSkipHelper.computeTailScanStartIndex(20))
        val filtered =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = twentyParagraphs,
                globalSkipEnabled = true,
            )
        assertEquals(20, filtered.size)
    }

    @Test
    fun `TC-10 short chapter boundary of 1 or 2 paragraphs never cuts chapter empty`() {
        // 1-paragraph chapter
        val oneParagraph = listOf("PS: Hôm nay tác giả bị ốm xin nghỉ.")
        val filteredOne =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = oneParagraph,
                globalSkipEnabled = true,
                storyConfig = StoryTtsEndSkipConfig(enabled = true, skipLastParagraphs = 5),
            )
        assertEquals(1, filteredOne.size)
        assertEquals(oneParagraph, filteredOne)

        // 2-paragraph chapter with skipLastParagraphs = 5
        val twoParagraphs =
            listOf(
                "Đoạn 1: Nội dung ngắn.",
                "PS: Hôm nay tác giả xin nghỉ.",
            )
        val filteredTwo =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = twoParagraphs,
                globalSkipEnabled = true,
                storyConfig = StoryTtsEndSkipConfig(enabled = true, skipLastParagraphs = 5),
            )
        assertEquals(1, filteredTwo.size)
        assertEquals(listOf("Đoạn 1: Nội dung ngắn."), filteredTwo)
    }

    @Test
    fun `TC-11 per-story skipLastParagraphs cuts fixed tail and does not double-cut when marker also matches`() {
        val config = StoryTtsEndSkipConfig(enabled = true, skipLastParagraphs = 2)
        val tenParagraphs = (1..10).map { "Đoạn truyện thứ $it: Hàn Lập đang phi hành." }

        // Case A: No marker -> keeps first 8 paragraphs (0..7)
        val filteredA =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = tenParagraphs,
                globalSkipEnabled = true,
                storyConfig = config,
            )
        assertEquals(8, filteredA.size)
        assertEquals(tenParagraphs.take(8), filteredA)

        // Case B: Index 8 has "PS: Xin nguyệt phiếu" -> minOf(8, 10 - 2) = 8 (no double-cut to 6)
        val tenWithMarkerAt8 =
            (1..8).map { "Đoạn truyện thứ $it: Hàn Lập đang phi hành." } +
                listOf(
                    "PS: Xin nguyệt phiếu",
                    "Cảm ơn độc giả đã ủng hộ!",
                )
        val filteredB =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = tenWithMarkerAt8,
                globalSkipEnabled = true,
                storyConfig = config,
            )
        assertEquals(8, filteredB.size)
        assertEquals(tenWithMarkerAt8.take(8), filteredB)
    }

    @Test
    fun `TC-12 per-story customMarkers cuts from matching paragraph only when storyConfig enabled is true`() {
        val eightParagraphs =
            sixStoryParagraphs +
                listOf(
                    "Nhóm dịch: Bạch Ngọc Sách - Chúc các bạn buổi tối vui vẻ",
                    "Hẹn gặp lại ở chương sau nhé!",
                )
        val enabledConfig =
            StoryTtsEndSkipConfig(
                enabled = true,
                skipLastParagraphs = 0,
                customMarkers = persistentListOf("Bạch Ngọc Sách"),
            )
        val disabledConfig = enabledConfig.copy(enabled = false)

        val filteredWhenEnabled =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = eightParagraphs,
                globalSkipEnabled = false,
                storyConfig = enabledConfig,
            )
        assertEquals(6, filteredWhenEnabled.size)
        assertEquals(sixStoryParagraphs, filteredWhenEnabled)

        val filteredWhenDisabled =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = eightParagraphs,
                globalSkipEnabled = false,
                storyConfig = disabledConfig,
            )
        assertEquals(8, filteredWhenDisabled.size)
    }

    @Test
    fun `TC-13 sanitizeCustomMarkers removes empty blank 1-char strings and case-insensitive duplicates`() {
        val rawInput = listOf("", "   ", "a", "  Bạch Ngọc Sách  ", "bạch ngọc sách")
        val sanitized = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(rawInput)

        assertEquals(listOf("Bạch Ngọc Sách"), sanitized)

        // Only blank/1-char markers -> matchesCustomMarkers always returns false and never cuts tail
        val invalidOnly = listOf("", "   ", "a")
        assertFalse(
            TtsAuthorNoteSkipHelper.matchesCustomMarkers(
                "Đoạn văn có chứa chữ a bên trong.",
                invalidOnly,
            ),
        )
        val filtered =
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(
                paragraphs = sixStoryParagraphs,
                globalSkipEnabled = false,
                storyConfig =
                    StoryTtsEndSkipConfig(
                        enabled = true,
                        customMarkers = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(invalidOnly),
                    ),
            )
        assertEquals(sixStoryParagraphs.size, filtered.size)
    }

    @Test
    fun `TC-14 parseAllStoryConfigs serializeAllStoryConfigs updateStoryConfigInJson and mergeStoryConfigsJson work safely`() {
        // Broken/blank JSON returns emptyMap
        assertTrue(TtsAuthorNoteSkipHelper.parseAllStoryConfigs(null).isEmpty())
        assertTrue(TtsAuthorNoteSkipHelper.parseAllStoryConfigs("").isEmpty())
        assertTrue(TtsAuthorNoteSkipHelper.parseAllStoryConfigs("{broken_json").isEmpty())

        // Out-of-range skipLastParagraphs clamped to 0..5 & invalid markers filtered
        val rawJson =
            """
            {
              "story_neg": {"enabled": true, "skipLastParagraphs": -3, "customMarkers": ["", "a", "Nhóm Dịch"]},
              "story_high": {"enabled": true, "skipLastParagraphs": 99, "customMarkers": []}
            }
            """.trimIndent()
        val parsed = TtsAuthorNoteSkipHelper.parseAllStoryConfigs(rawJson)
        assertEquals(0, parsed["story_neg"]?.skipLastParagraphs)
        assertEquals(listOf("Nhóm Dịch"), parsed["story_neg"]?.customMarkers)
        assertEquals(5, parsed["story_high"]?.skipLastParagraphs)

        // Updating a story back to default prunes it from JSON
        val (afterResetJson, resetConfig) =
            TtsAuthorNoteSkipHelper.updateStoryConfigInJson(
                existingJson = TtsAuthorNoteSkipHelper.serializeAllStoryConfigs(parsed),
                storyId = "story_high",
            ) {
                StoryTtsEndSkipConfig(enabled = false, skipLastParagraphs = 0, customMarkers = persistentListOf())
            }
        assertTrue(resetConfig.isDefault)
        val afterResetMap = TtsAuthorNoteSkipHelper.parseAllStoryConfigs(afterResetJson)
        assertFalse(afterResetMap.containsKey("story_high"))
        assertTrue(afterResetMap.containsKey("story_neg"))

        // mergeStoryConfigsJson keeps existing-only stories and lets backup override overlapping storyId
        val existingJson =
            """{"story_local":{"enabled":true,"skipLastParagraphs":1,"customMarkers":[]},"story_shared":{"enabled":false,"skipLastParagraphs":1,"customMarkers":["Cũ"]}}"""
        val backupJson =
            """{"story_shared":{"enabled":true,"skipLastParagraphs":3,"customMarkers":["Mới"]},"story_backup":{"enabled":true,"skipLastParagraphs":2,"customMarkers":[]}}"""

        val mergedJson = TtsAuthorNoteSkipHelper.mergeStoryConfigsJson(existingJson, backupJson)
        val mergedMap = TtsAuthorNoteSkipHelper.parseAllStoryConfigs(mergedJson)

        assertEquals(3, mergedMap.size)
        assertEquals(1, mergedMap["story_local"]?.skipLastParagraphs)
        assertEquals(true, mergedMap["story_shared"]?.enabled)
        assertEquals(3, mergedMap["story_shared"]?.skipLastParagraphs)
        assertEquals(listOf("Mới"), mergedMap["story_shared"]?.customMarkers)
        assertEquals(2, mergedMap["story_backup"]?.skipLastParagraphs)
    }

    @Test
    fun `TC-15 filterChapterForTts preserves exact processedContent reference when skippedParagraphCount is 0`() {
        val processedContent = sixStoryParagraphs.joinToString("\n\n")

        val result =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = processedContent,
                splitParagraphs = sixStoryParagraphs,
                globalSkipEnabled = true,
                storyConfig = null,
            )

        assertEquals(0, result.skippedParagraphCount)
        assertSame(processedContent, result.ttsContent)
    }

    @Test
    fun `Wikidich convert thank-you notes with bai ta cam ta ve thang co vu and tau chuong xong are skipped`() {
        // Exact Screenshot 1 text + variant without trailing ", cảm ơn!"
        val screenshot1Note =
            "Bái tạ đại lão 1944272962 đánh thưởng khởi điểm tệ 500! Cảm tạ 1944272962, vân nghiên thấy chu, " +
                "vân hoa rơi có nước mắt, thơ luật minh, Phong Vũ Sơn nguyệt, thời gian nước chảy xôn xao, BillZ, " +
                "Đại Tần lĩnh một sợi phong vé tháng cổ vũ, cảm tạ chư vị đặt mua, cảm tạ bỏ phiếu đề cử bằng hữu, cảm ơn!"
        val chapter1 = sixStoryParagraphs + listOf(screenshot1Note, "( tấu chương xong )")
        val filtered1 = TtsAuthorNoteSkipHelper.filterTtsParagraphs(chapter1, globalSkipEnabled = true)
        assertEquals(sixStoryParagraphs, filtered1)

        // Screenshot 1 variant without ", cảm ơn!" at the end (only "Bái tạ" / "Cảm tạ" + "vé tháng" / "chư vị đặt mua")
        val variantWithoutCamOn =
            "Cảm tạ vân nghiên thấy chu, Phong Vũ Sơn nguyệt vé tháng cổ vũ, cảm tạ chư vị đặt mua!"
        val chapter1Variant = sixStoryParagraphs + listOf(variantWithoutCamOn, "( tấu chương xong )")
        assertEquals(
            sixStoryParagraphs,
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(chapter1Variant, globalSkipEnabled = true),
        )

        // Exact Screenshot 2 text (donor names wrapped in curly quotes including "Thư hữu ..." inside quotes)
        val screenshot2Note =
            "Cảm tạ “Thương thị”, “Cung trường tiểu thiếu”, “Diệp theo gió khởi vũ”, “Tát Farah tư”, " +
                "“Tiểu sư ca”, “Thư hữu 20170408165146761”, “X long ảnh”, “30 tuổi, khờ khạo, trung nhị, trở lên”, " +
                "“Trời xanh vũ” vé tháng cổ vũ, cảm tạ đại gia đặt mua, cảm tạ bỏ phiếu đề cử bằng hữu, cảm ơn!"
        val chapter2 = sixStoryParagraphs + listOf(screenshot2Note, "( tấu chương xong )")
        assertEquals(sixStoryParagraphs, TtsAuthorNoteSkipHelper.filterTtsParagraphs(chapter2, globalSkipEnabled = true))

        // Standalone "( tấu chương xong )" at the end of a chapter without thank-you note
        val standaloneEndMarker = sixStoryParagraphs + listOf("( tấu chương xong )")
        assertEquals(
            sixStoryParagraphs,
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(standaloneEndMarker, globalSkipEnabled = true),
        )

        // Multi-paragraph author note with 1 intermediate remark + "( tấu chương xong )"
        val multiParaBeforeEndMarker =
            sixStoryParagraphs +
                listOf(
                    "Bái tạ đại lão 1944272962 đánh thưởng khởi điểm tệ 500!",
                    "Hôm nay cập nhật hơi muộn một chút.",
                    "( tấu chương xong )",
                )
        assertEquals(
            sixStoryParagraphs,
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(multiParaBeforeEndMarker, globalSkipEnabled = true),
        )
    }

    @Test
    fun `Fanqie rating complaint author notes with or without PS prefix are skipped`() {
        // Exact Screenshot 3 text
        val screenshot3Note =
            "PS. Quyển sách này cho điểm vấn đề...... Cà chua sửa lại cho điểm hệ thống, ta cũng không biết " +
                "như thế nào liền từ 9.3 té 8.3, bất quá gần nhất lượng đi lên một ít sau xác thật có không ít " +
                "đọc thời gian nhỏ hơn 30 phút người đọc trực tiếp đánh kém bình......"
        val chapter3 = sixStoryParagraphs + listOf(screenshot3Note)
        assertEquals(sixStoryParagraphs, TtsAuthorNoteSkipHelper.filterTtsParagraphs(chapter3, globalSkipEnabled = true))

        // Same Fanqie rating complaint without "PS." prefix (matched via Group D keywords)
        val withoutPsPrefix =
            "Quyển sách này cho điểm vấn đề...... Cà chua sửa lại cho điểm hệ thống, ta cũng không biết " +
                "như thế nào liền từ 9.3 té 8.3, bất quá gần nhất lượng đi lên một ít sau xác thật có không ít " +
                "đọc thời gian nhỏ hơn 30 phút người đọc trực tiếp đánh kém bình......"
        val chapter3NoPs = sixStoryParagraphs + listOf(withoutPsPrefix)
        assertEquals(
            sixStoryParagraphs,
            TtsAuthorNoteSkipHelper.filterTtsParagraphs(chapter3NoPs, globalSkipEnabled = true),
        )
    }

    @Test
    fun `invisible zero-width fullwidth PS and star-wrapped author notes are cut from tail`() {
        val variants =
            listOf(
                "\u200BPS. Quyển sách này cho điểm vấn đề......",
                "\uFEFF\u3000(PS: Quyển sách này mỗi ngày đều là hai canh... )",
                "ＰＳ．Cà chua sửa lại cho điểm hệ thống.",
                "PS。Cầu phiếu đề cử!",
                "PＳ. Mai bù canh.",
                "★ PS: Hôm nay tác giả bận việc gia đình.",
            )
        variants.forEach { note ->
            val chapter = sixStoryParagraphs + listOf(note)
            val result =
                TtsAuthorNoteSkipHelper.filterChapterForTts(
                    processedContent = chapter.joinToString("\n\n"),
                    splitParagraphs = chapter,
                    globalSkipEnabled = true,
                    storyConfig = null,
                )
            assertEquals(sixStoryParagraphs, result.ttsParagraphs, "Failed to cut variant: $note")
            assertEquals(1, result.skippedParagraphCount, "Expected skippedCount=1 for: $note")
        }
    }

    @Test
    fun `TextFormatHelper p s spacing pipeline cuts lowercase and mixed-case ps notes end-to-end`() {
        val rawSamples =
            listOf(
                sixStoryParagraphs.joinToString("\n\n") + "\n\np.s: Quyển sách này cho điểm vấn đề...",
                sixStoryParagraphs.joinToString("\n\n") + "\n\nP.s. Mai hai canh.",
            )
        rawSamples.forEach { raw ->
            val formatted = TextFormatHelper.formatChapter(raw)
            val split = TtsManager.splitIntoParagraphs(formatted)
            val result =
                TtsAuthorNoteSkipHelper.filterChapterForTts(
                    processedContent = formatted,
                    splitParagraphs = split,
                    globalSkipEnabled = true,
                    storyConfig = null,
                    rawContent = raw,
                    autoFormatEnabled = true,
                )
            assertEquals(1, result.skippedParagraphCount, "Failed end-to-end pipeline for: $raw")
            assertFalse(result.ttsContent.contains("p. s", ignoreCase = true))
        }
    }

    @Test
    fun `single-newline merged tail paragraph preserves story line strips note and does not roll back separator`() {
        val chapterA =
            sixStoryParagraphs +
                listOf(
                    "---",
                    "Hắn quát: \"Đồ khốn!\"\nPS. Quyển sách này cho điểm vấn đề......",
                )
        val processedA = chapterA.joinToString("\n\n")
        val resultA =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = processedA,
                splitParagraphs = chapterA,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(sixStoryParagraphs + listOf("---", "Hắn quát: \"Đồ khốn!\""), resultA.ttsParagraphs)
        assertEquals(1, resultA.skippedParagraphCount)
        assertTrue(resultA.ttsContent != processedA)
        assertFalse(resultA.ttsContent.contains("PS."))

        val chapterB = sixStoryParagraphs + listOf("Hắn đóng cửa.\nTruyện được nhúng bởi Wikidich.")
        val processedB = chapterB.joinToString("\n\n")
        val resultB =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = processedB,
                splitParagraphs = chapterB,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(sixStoryParagraphs + listOf("Hắn đóng cửa."), resultB.ttsParagraphs)
        assertEquals(1, resultB.skippedParagraphCount)
        assertTrue(resultB.ttsContent != processedB)
    }

    @Test
    fun `inline trailing PS chapter-end and credit trimmed accurately on NFD ZWSP and apostrophe`() {
        // (a) Inline (PS: ...) after story sentence
        val chapterA =
            sixStoryParagraphs +
                listOf("Hắn rớt xuống... (PS: Quyển sách này mỗi ngày đều là hai canh, đừng nói ta là canh một đảng... )")
        val resultA =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = chapterA.joinToString("\n\n"),
                splitParagraphs = chapterA,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(sixStoryParagraphs + listOf("Hắn rớt xuống..."), resultA.ttsParagraphs)
        assertEquals(1, resultA.skippedParagraphCount)
        assertFalse(resultA.ttsContent.contains("(PS:"))

        // (b) NFD-decomposed Vietnamese + leading ZWSP + apostrophe word Kha'Zix
        val nfdStoryPrefix = "\u200B" + Normalizer.normalize("Kha'Zix nhẹ nhàng tiến lên phía trước...", Normalizer.Form.NFD)
        val chapterB = sixStoryParagraphs + listOf("$nfdStoryPrefix  (PS: Mai hai canh)")
        val resultB =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = chapterB.joinToString("\n\n"),
                splitParagraphs = chapterB,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(nfdStoryPrefix, resultB.ttsParagraphs.last())
        assertEquals(1, resultB.skippedParagraphCount)

        // (c) Inline site attribution credit after story sentence
        val chapterC = sixStoryParagraphs + listOf("Hắn bước vào trận. Truyện được dịch bởi Nhóm ABC.")
        val resultC =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = chapterC.joinToString("\n\n"),
                splitParagraphs = chapterC,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(sixStoryParagraphs + listOf("Hắn bước vào trận."), resultC.ttsParagraphs)
        assertEquals(1, resultC.skippedParagraphCount)
    }

    @Test
    fun `Screenshot 2 VietPhrase Group D idioms without PS prefix are cut and trailing site credit keeps Group C valid`() {
        // (a) Screenshot 2 text without "(PS:" prefix
        val screenshot2NoPs =
            "Quyển sách này mỗi ngày đều là hai canh, đừng nói ta là canh một đảng, thời gian đổi mới là " +
                "mười hai giờ rưỡi trưa cùng buổi tối bảy giờ. Sách mới kỳ đổi mới có thể sẽ chậm một chút, " +
                "dạng này có thể tại bảng truyện mới chờ lâu sẽ, lên khung lại tăng thêm, mặt khác sách mới cái gì đều cầu a..."
        val chapterA = sixStoryParagraphs + listOf(screenshot2NoPs)
        assertEquals(sixStoryParagraphs, TtsAuthorNoteSkipHelper.filterTtsParagraphs(chapterA, globalSkipEnabled = true))

        // (b) Group C thank-you note followed by trailing Group A3 site credit -> both cut cleanly
        val chapterB =
            sixStoryParagraphs +
                listOf(
                    "Cảm ơn các đạo hữu đã tặng nguyệt phiếu ủng hộ truyện!",
                    "Truyện được nhúng bởi Wikidich.",
                )
        val resultB =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = chapterB.joinToString("\n\n"),
                splitParagraphs = chapterB,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(sixStoryParagraphs, resultB.ttsParagraphs)
        assertEquals(2, resultB.skippedParagraphCount)
    }

    @Test
    fun `site embed translation and attribution credits at chapter tail are truncated`() {
        val tailCredits =
            listOf(
                "Truyện được nhúng bởi wikicv.org",
                "Truyện được dịch bởi Nhóm Dịch Mùa Thu.",
                "Truyện được convert bởi Lão Hạc.",
                "Truyện được biên tập bởi Team A.",
                "Truyện được edit bởi Tiểu Bạch.",
                "Truyện được đăng tải tại sstruyen.pics",
                "Truyện được cập nhật tại wikicv.org",
                "Truyện được tổng hợp bởi ABC.",
                "Truyện được sưu tầm bởi ABC.",
                "Truyện được chia sẻ bởi ABC.",
                "Truyện được thực hiện bởi Nhóm Dịch XYZ.",
                "[Truyện được dịch bởi ABC]",
                "Bản dịch thuộc về nhóm XYZ.",
            )
        tailCredits.forEach { credit ->
            val chapter = sixStoryParagraphs + listOf(credit)
            val filtered = TtsAuthorNoteSkipHelper.filterTtsParagraphs(chapter, globalSkipEnabled = true)
            assertEquals(sixStoryParagraphs, filtered, "Failed to cut tail credit: $credit")
        }
    }

    @Test
    fun `body and header site credits use skippedInlineIndices without index shift or double-newline synthesis`() {
        // (a) Header index 0 + middle index 3 credits preserve 8-paragraph 1:1 alignment
        val eightParagraphs =
            listOf(
                "Truyện được nhúng bởi ABC.",
                sixStoryParagraphs[0],
                sixStoryParagraphs[1],
                "Truyện được dịch bởi XYZ.",
                sixStoryParagraphs[2],
                sixStoryParagraphs[3],
                sixStoryParagraphs[4],
                sixStoryParagraphs[5],
            )
        val resultA =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = eightParagraphs.joinToString("\n\n"),
                splitParagraphs = eightParagraphs,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(8, resultA.ttsParagraphs.size)
        assertEquals(setOf(0, 3), resultA.skippedInlineIndices)
        assertEquals(2, resultA.skippedParagraphCount)
        assertEquals(8, TtsManager.splitIntoParagraphs(resultA.ttsContent).size)

        // (b) Multi-line all-credit body paragraph keeps non-blank placeholder + skippedInlineIndices;
        //     mixed multi-line paragraph strips only credit lines without synthesizing \n\n
        val bodyMultiLine =
            listOf(
                "Truyện được nhúng bởi A.\nTruyện được dịch bởi B.",
                sixStoryParagraphs[0],
                "Truyện được nhúng bởi A.\nHắn mở cửa.\nTruyện được dịch bởi B.",
                sixStoryParagraphs[1],
                sixStoryParagraphs[2],
                sixStoryParagraphs[3],
            )
        val resultB =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = bodyMultiLine.joinToString("\n\n"),
                splitParagraphs = bodyMultiLine,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(bodyMultiLine.size, resultB.ttsParagraphs.size)
        assertEquals(setOf(0), resultB.skippedInlineIndices)
        assertTrue(resultB.ttsParagraphs[0].isNotBlank())
        assertEquals("Hắn mở cửa.", resultB.ttsParagraphs[2])
        assertEquals(2, resultB.skippedParagraphCount)
        assertEquals(bodyMultiLine.size, TtsManager.splitIntoParagraphs(resultB.ttsContent).size)

        // (c) Chapter containing only credits preserves at least 1 speakable paragraph
        val creditsOnly =
            listOf(
                "Truyện được nhúng bởi A.",
                "Truyện được dịch bởi B.",
                "Bản dịch thuộc về nhóm C.",
            )
        val resultC =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = creditsOnly.joinToString("\n\n"),
                splitParagraphs = creditsOnly,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertTrue(resultC.ttsParagraphs.size - resultC.skippedInlineIndices.size >= 1)
    }

    @Test
    fun `zero false positives on dialogue gaming PS5 xianxia canh tang them and narrative prose`() {
        val safeParagraphs =
            listOf(
                "\"Truyện được dịch bởi sư phụ ta.\"",
                "Hắn nhớ lại thời kỳ đổi mới của thành phố.",
                "Thợ mộc dựng lên khung gỗ mới.",
                "Hắn nói: \"PS là tên gọi tắt.\"",
                "Hắn mua một chiếc máy (PS5 mới ra) cho em trai.",
                "Đến canh hai, quân địch bất ngờ tăng thêm viện binh.",
                "Đêm đã vào canh ba, gió lạnh càng tăng thêm vẻ thê lương.",
                "Mỗi ngày đến canh ba, hắn đều ra sau núi tu luyện.",
                "Truyện được sưu tầm từ dân gian kể rằng có một vị tiên nhân.",
                "Truyện được dịch bởi một học giả đời Đường, lưu truyền qua nhiều thế hệ. Về sau bản thảo bị thất lạc.",
                "Hắn cầm bản dịch cũ trong tay.",
            )

        // Test each sentence both in body and at chapter tail
        safeParagraphs.forEach { sentence ->
            val chapter = sixStoryParagraphs + listOf(sentence)
            val processed = chapter.joinToString("\n\n")
            val result =
                TtsAuthorNoteSkipHelper.filterChapterForTts(
                    processedContent = processed,
                    splitParagraphs = chapter,
                    globalSkipEnabled = true,
                    storyConfig = null,
                )
            assertEquals(chapter, result.ttsParagraphs, "False positive at tail for: $sentence")
            assertTrue(result.skippedInlineIndices.isEmpty(), "False inline skip for: $sentence")
            assertEquals(0, result.skippedParagraphCount, "Expected skippedCount=0 for: $sentence")
            assertSame(processed, result.ttsContent, "Expected unmodified reference for: $sentence")
        }

        // Also verify all of them together in one body+tail chapter
        val combinedProcessed = safeParagraphs.joinToString("\n\n")
        val combinedResult =
            TtsAuthorNoteSkipHelper.filterChapterForTts(
                processedContent = combinedProcessed,
                splitParagraphs = safeParagraphs,
                globalSkipEnabled = true,
                storyConfig = null,
            )
        assertEquals(safeParagraphs, combinedResult.ttsParagraphs)
        assertTrue(combinedResult.skippedInlineIndices.isEmpty())
        assertEquals(0, combinedResult.skippedParagraphCount)
        assertSame(combinedProcessed, combinedResult.ttsContent)
    }
}
