package com.recruit.memory.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MemoryExtractor 单元测试：验证规则抽取的偏好、实体事实与边界场景。
 * <p>
 * 纯规则实现，不依赖 Spring / 数据库 / 模型，可直接断言抽取结果。
 */
class MemoryExtractorTest {

    private final MemoryExtractor extractor = new MemoryExtractor();

    @Test
    void extract_preferenceSentence_returnsLongTermMemory() {
        List<MemoryExtractor.ExtractedMemory> result = extractor.extract("我以后都优先使用中文回答", "");

        assertThat(result).anySatisfy(memory -> {
            assertThat(memory.type()).isEqualTo(MemoryTypes.LONG_TERM);
            assertThat(memory.content()).contains("优先使用中文");
            assertThat(memory.importance()).isEqualTo(4);
        });
    }

    @Test
    void extract_strongPreference_getsHighestImportance() {
        List<MemoryExtractor.ExtractedMemory> result = extractor.extract("请记住：以后回答必须简洁", "");

        assertThat(result).anySatisfy(memory -> {
            assertThat(memory.type()).isEqualTo(MemoryTypes.LONG_TERM);
            // 含"请记住/必须"强要求词 → 重要度 5（保存时自动标记永久保留）
            assertThat(memory.importance()).isEqualTo(5);
        });
    }

    @Test
    void extract_entities_returnsKeyFacts() {
        List<MemoryExtractor.ExtractedMemory> result = extractor.extract(
                "我叫张三，我的邮箱是 zhangsan@example.com，手机号 13800138000", "");

        assertThat(result)
                .extracting(MemoryExtractor.ExtractedMemory::content)
                .contains("姓名：张三", "邮箱：zhangsan@example.com", "手机号：13800138000");
        assertThat(result).allSatisfy(memory -> assertThat(memory.type()).isEqualTo(MemoryTypes.KEY_FACT));
    }

    @Test
    void extract_myInfoPattern_returnsGenericFact() {
        List<MemoryExtractor.ExtractedMemory> result = extractor.extract("我的工作年限是5年", "");

        assertThat(result)
                .extracting(MemoryExtractor.ExtractedMemory::content)
                .contains("工作年限：5年");
    }

    @Test
    void extract_entityInReply_isCaptured() {
        // 助手复述用户提供的邮箱也应记为事实（模型常会确认用户信息）
        List<MemoryExtractor.ExtractedMemory> result = extractor.extract("我的联系方式稍后发你", "已记录：lisi@test.com");

        assertThat(result)
                .extracting(MemoryExtractor.ExtractedMemory::content)
                .contains("邮箱：lisi@test.com");
    }

    @Test
    void extract_plainChat_returnsEmpty() {
        assertThat(extractor.extract("你好", "你好，有什么可以帮你")).isEmpty();
    }

    @Test
    void extract_nullAndBlankInput_returnsEmpty() {
        assertThat(extractor.extract(null, null)).isEmpty();
        assertThat(extractor.extract("   ", "")).isEmpty();
    }

    @Test
    void extract_manyPreferences_cappedAtMaxItems() {
        String input = "以后都用中文。以后都先列结论。以后都简洁。以后都分条。"
                + "以后都标注来源。以后都别用表情。以后都用正式语气。以后都先确认。"
                + "以后都记录待办。以后都提醒我。";

        List<MemoryExtractor.ExtractedMemory> result = extractor.extract(input, "");

        // 单轮最多 8 条，避免长文本产生大量噪声记忆
        assertThat(result).hasSizeLessThanOrEqualTo(8);
    }

    @Test
    void extract_longPreference_truncatedToMaxContent() {
        String longSentence = "以后都" + "很".repeat(500);

        List<MemoryExtractor.ExtractedMemory> result = extractor.extract(longSentence, "");

        assertThat(result).isNotEmpty();
        assertThat(result.get(0).content().length()).isLessThanOrEqualTo(300);
    }

    @Test
    void extractKeywords_containsEntities() {
        String keywords = extractor.extractKeywords("我的邮箱 zhangsan@example.com，手机号 13800138000");

        assertThat(keywords).contains("zhangsan@example.com").contains("13800138000");
    }
}
