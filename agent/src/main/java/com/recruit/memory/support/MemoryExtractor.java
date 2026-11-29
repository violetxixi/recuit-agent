package com.recruit.memory.support;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 记忆提取器：从一轮对话中抽取长期偏好与关键事实（纯规则，不调用模型）。
 * <p>
 * 设计取舍：记忆捕获发生在每轮对话之后，必须足够快且零外部依赖，
 * 因此这里只用正则/关键词规则，不调用 LLM，避免拖慢对话链路。
 * 抽取规则：
 * <ul>
 *   <li><b>长期偏好</b>：用户输入按句切分，命中"以后/默认/优先/请记住/不要"等词 → LONG_TERM；
 *       含"请记住/必须/固定/永远"等强要求时重要度记为 5（后续会被标记为永久保留）；</li>
 *   <li><b>关键事实</b>：邮箱、手机号、姓名、岗位、公司，以及"我的X是Y"句式 → KEY_FACT。</li>
 * </ul>
 * 助手回复同样参与实体扫描（模型可能复述/确认用户提供的信息），但偏好只从用户输入提取，
 * 避免把模型自己的建议当成用户偏好。
 */
@Component
public class MemoryExtractor {

    /** 单轮最多抽取的记忆条数：防止长文本产生大量噪声记忆 */
    private static final int MAX_ITEMS = 8;
    /** 单条记忆内容最大字符数 */
    private static final int MAX_CONTENT_CHARS = 300;
    /** 关键词最大字符数（与 agent_memory.keywords 列宽对齐） */
    private static final int MAX_KEYWORDS_CHARS = 400;
    /** 关键词最多保留个数 */
    private static final int MAX_KEYWORDS = 10;

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern NAME = Pattern.compile("(?:我叫|我的名字是|叫我)([\\u4e00-\\u9fa5]{2,4})");
    private static final Pattern POSITION = Pattern.compile(
            "(?:目标岗位|招聘岗位|应聘岗位|岗位名称)[是为:：\\s]*([\\u4e00-\\u9fa5A-Za-z0-9+/（）() ]{2,20})");
    private static final Pattern COMPANY = Pattern.compile(
            "(?:我所在的公司|我的公司|我们公司)[是为:：\\s]*([\\u4e00-\\u9fa5A-Za-z0-9（）() ]{2,30})");
    /** 通用事实句式："我的工作年限是 5 年" → "工作年限：5 年" */
    private static final Pattern MY_INFO = Pattern.compile("我的([\\u4e00-\\u9fa5]{1,8})(?:是|为)([^，。；;！!？?\\n]{1,40})");

    /** 偏好触发词：命中任意一个即认为是用户在表达偏好/要求 */
    private static final List<String> PREFERENCE_WORDS = List.of(
            "请记住", "记住", "以后", "今后", "默认", "优先", "偏好",
            "我喜欢", "我习惯", "我要求", "我希望", "不要", "别用", "必须", "固定");
    /** 强要求词：命中时重要度=5，自动标记为永久保留 */
    private static final List<String> STRONG_WORDS = List.of("请记住", "必须", "固定", "永远");

    /** 抽取结果：类型 + 内容 + 关键词 + 重要度 */
    public record ExtractedMemory(String type, String content, String keywords, int importance) {
    }

    /**
     * 抽取一轮对话中的偏好与关键事实。
     *
     * @param userInput 用户本轮输入（偏好与事实的主要来源）
     * @param reply     助手本轮回复（仅参与实体扫描）
     * @return 去重后的抽取结果，按发现顺序返回；无匹配时返回空列表
     */
    public List<ExtractedMemory> extract(String userInput, String reply) {
        Map<String, ExtractedMemory> result = new LinkedHashMap<>();
        String input = userInput == null ? "" : userInput;
        String answer = reply == null ? "" : reply;

        // 1) 长期偏好：只从用户输入按句提取
        for (String sentence : splitSentences(input)) {
            if (sentence.length() < 4) {
                continue;
            }
            if (PREFERENCE_WORDS.stream().noneMatch(sentence::contains)) {
                continue;
            }
            int importance = STRONG_WORDS.stream().anyMatch(sentence::contains) ? 5 : 4;
            add(result, new ExtractedMemory(
                    MemoryTypes.LONG_TERM, truncate(sentence, MAX_CONTENT_CHARS),
                    extractKeywords(sentence), importance));
        }

        // 2) 关键事实：用户输入与助手回复都扫描（模型常会复述用户提供的邮箱/手机号）
        String combined = input + "\n" + answer;
        for (String email : matches(EMAIL, combined)) {
            add(result, fact("邮箱", email));
        }
        for (String phone : matches(PHONE, combined)) {
            add(result, fact("手机号", phone));
        }
        for (String name : matches(NAME, combined)) {
            add(result, fact("姓名", name));
        }
        for (String position : matches(POSITION, combined)) {
            add(result, fact("岗位", position));
        }
        for (String company : matches(COMPANY, combined)) {
            add(result, fact("公司", company));
        }
        // 通用 "我的X是Y"：只扫描用户输入，避免把模型自由发挥的内容当事实
        Matcher myInfo = MY_INFO.matcher(input);
        while (result.size() < MAX_ITEMS && myInfo.find()) {
            String key = myInfo.group(1).trim();
            String value = cleanValue(myInfo.group(2));
            // 邮箱/手机号/姓名等已有专门规则，这里跳过避免重复
            if (key.isEmpty() || value.isEmpty()
                    || key.contains("邮箱") || key.contains("手机") || key.contains("电话") || key.contains("名字")) {
                continue;
            }
            add(result, new ExtractedMemory(
                    MemoryTypes.KEY_FACT, truncate(key + "：" + value, MAX_CONTENT_CHARS),
                    truncate(key + "," + value, MAX_KEYWORDS_CHARS), 3));
        }
        return new ArrayList<>(result.values());
    }

    /**
     * 提取关键词（邮箱/手机号/姓名/岗位 + 按标点切分出的短词），逗号分隔。
     * <p>
     * 关键词只用于生成前的模糊匹配，不做分词，成本必须极低。
     */
    public String extractKeywords(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        LinkedHashSet<String> keywords = new LinkedHashSet<>();
        keywords.addAll(matches(EMAIL, text));
        keywords.addAll(matches(PHONE, text));
        keywords.addAll(matches(NAME, text));
        keywords.addAll(matches(POSITION, text));
        for (String part : text.split("[\\s，。；;！!？?、,:：()（）\\[\\]【】\"'“”]+")) {
            String token = part.trim();
            if (token.length() >= 2 && token.length() <= 12) {
                keywords.add(token);
            }
            if (keywords.size() >= MAX_KEYWORDS) {
                break;
            }
        }
        return truncate(String.join(",", keywords), MAX_KEYWORDS_CHARS);
    }

    // ==================== 内部辅助 ====================

    /** 事实条目：重要度 4，关键词包含字段名与值，便于按"邮箱""手机号"等检索 */
    private ExtractedMemory fact(String key, String value) {
        return new ExtractedMemory(MemoryTypes.KEY_FACT,
                truncate(key + "：" + value, MAX_CONTENT_CHARS),
                truncate(key + "," + value, MAX_KEYWORDS_CHARS), 4);
    }

    /** 去重写入：同一类型 + 同一内容只保留第一次出现 */
    private void add(Map<String, ExtractedMemory> result, ExtractedMemory memory) {
        if (result.size() >= MAX_ITEMS) {
            return;
        }
        String content = truncate(memory.content(), MAX_CONTENT_CHARS);
        if (content.isBlank()) {
            return;
        }
        String key = memory.type() + "|" + content;
        result.putIfAbsent(key, new ExtractedMemory(
                memory.type(), content, memory.keywords(), memory.importance()));
    }

    /** 按句切分：中文句号/分号/感叹号/问号/换行都视为一轮表达结束 */
    private List<String> splitSentences(String text) {
        List<String> sentences = new ArrayList<>();
        for (String part : text.split("[。；;！!？?\\n]")) {
            String sentence = part.trim();
            if (!sentence.isEmpty()) {
                sentences.add(sentence);
            }
        }
        return sentences;
    }

    /** 正则匹配并去重：有分组时取第 1 组，否则取整个匹配 */
    private List<String> matches(Pattern pattern, String text) {
        List<String> values = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return values;
        }
        Matcher matcher = pattern.matcher(text);
        while (matcher.find() && values.size() < MAX_ITEMS) {
            String value = matcher.groupCount() >= 1 ? matcher.group(1) : matcher.group();
            value = cleanValue(value);
            if (!value.isEmpty() && !values.contains(value)) {
                values.add(value);
            }
        }
        return values;
    }

    /** 清理匹配值两端的空白与标点 */
    private String cleanValue(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replaceAll("^[，。；;、,:：\\s]+|[，。；;、,:：\\s]+$", "");
    }

    /** 安全截断（null → 空串），避免超长内容超出数据库列宽 */
    private String truncate(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String value = text.trim();
        return value.length() <= maxChars ? value : value.substring(0, maxChars);
    }
}
