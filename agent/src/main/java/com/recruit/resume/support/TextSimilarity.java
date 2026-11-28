package com.recruit.resume.support;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 轻量文本相似度（纯规则，无分词库）。
 * <p>
 * 做法：
 * <ul>
 *   <li>中文按连续汉字切 2-gram（滑窗），过滤含常见虚词的 bigram；</li>
 *   <li>英文/数字按 2 字符以上的词切分；</li>
 *   <li>用 F1 = 2PR/(P+R) 衡量两段文本的词汇重合度，输出 0-100 的整数。</li>
 * </ul>
 * 该分数只作为"职责契合度/任职要求满足度"的量化参考，不追求语义理解。
 */
public final class TextSimilarity {

    private TextSimilarity() {}

    /** 常见虚词：bigram 中任一字符命中即丢弃，减少噪声 */
    private static final String STOP_CHARS = "的了和与及或等在是有为这那就都也而并个之其我你他她它们";

    private static final Pattern HAN_RUN = Pattern.compile("[\\u4e00-\\u9fa5]+");
    private static final Pattern WORD_RUN = Pattern.compile("[a-z0-9+#.]{2,}");

    /**
     * 计算两段文本的 F1 相似度（0-100）。
     *
     * @param a 通常为 JD 侧文本
     * @param b 通常为简历侧文本
     */
    public static int f1(String a, String b) {
        Set<String> ta = tokens(a);
        Set<String> tb = tokens(b);
        if (ta.isEmpty() || tb.isEmpty()) {
            return 0;
        }
        int overlap = 0;
        for (String token : ta) {
            if (tb.contains(token)) {
                overlap++;
            }
        }
        if (overlap == 0) {
            return 0;
        }
        double precision = (double) overlap / ta.size();
        double recall = (double) overlap / tb.size();
        double f1 = 2 * precision * recall / (precision + recall);
        return (int) Math.max(1, Math.round(f1 * 100));
    }

    /** 文本 → token 集合（中文 bigram + 英文单词） */
    public static Set<String> tokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return tokens;
        }
        String lower = text.toLowerCase(Locale.ROOT);

        Matcher han = HAN_RUN.matcher(lower);
        while (han.find()) {
            String run = han.group();
            for (int i = 0; i + 1 < run.length(); i++) {
                String bigram = run.substring(i, i + 2);
                if (!containsStopChar(bigram)) {
                    tokens.add(bigram);
                }
            }
        }

        Matcher word = WORD_RUN.matcher(lower);
        while (word.find()) {
            tokens.add(word.group());
        }
        return tokens;
    }

    private static boolean containsStopChar(String bigram) {
        return STOP_CHARS.indexOf(bigram.charAt(0)) >= 0 || STOP_CHARS.indexOf(bigram.charAt(1)) >= 0;
    }
}
