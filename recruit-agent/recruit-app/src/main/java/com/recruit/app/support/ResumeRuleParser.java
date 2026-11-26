package com.recruit.app.support;

import com.recruit.common.util.JsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 规则版简历解析：LLM 不可用时的降级路径（SSD 10.6）。
 */
public final class ResumeRuleParser {

    private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern YEARS = Pattern.compile("(\\d{1,2})\\s*年(?:以上)?(?:的)?(?:工作|开发|相关)?经验");
    private static final List<String> DEGREES = List.of("博士", "硕士", "本科", "大专", "专科");
    private static final List<String> CITIES = List.of("北京", "上海", "深圳", "广州", "杭州",
            "成都", "武汉", "南京", "苏州", "西安", "合肥", "长沙");
    private static final List<String> SKILLS = List.of("Java", "Spring Boot", "Spring Cloud", "MySQL",
            "Redis", "RabbitMQ", "Kafka", "微服务", "分布式", "高并发", "Python", "Go", "Vue", "React",
            "Docker", "Kubernetes", "支付", "电商", "金融");

    private ResumeRuleParser() {
    }

    public static ParsedResume parse(String text, String fallbackName) {
        String safe = text == null ? "" : text.replace('\u0000', ' ');
        ParsedResume parsed = new ParsedResume();
        parsed.rawText = safe;

        Matcher phone = PHONE.matcher(safe);
        if (phone.find()) {
            parsed.phone = phone.group();
        }
        Matcher email = EMAIL.matcher(safe);
        if (email.find()) {
            parsed.email = email.group();
        }
        Matcher years = YEARS.matcher(safe);
        if (years.find()) {
            parsed.years = Double.parseDouble(years.group(1));
        } else {
            parsed.years = guessYears(safe);
        }
        for (String degree : DEGREES) {
            if (safe.contains(degree)) {
                parsed.degree = degree;
                break;
            }
        }
        for (String city : CITIES) {
            if (safe.contains(city)) {
                parsed.city = city;
                break;
            }
        }
        List<String> skills = new ArrayList<>();
        for (String skill : SKILLS) {
            if (safe.toLowerCase().contains(skill.toLowerCase())) {
                skills.add(skill);
            }
        }
        parsed.skills = skills;
        parsed.name = resolveName(safe, fallbackName);
        parsed.jobIntention = guessJobIntention(safe);
        parsed.school = guessSchool(safe);
        parsed.currentCompany = guessCompany(safe);
        parsed.summary = summarize(safe);
        return parsed;
    }

    public static Map<String, Object> confidence(ParsedResume parsed) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", parsed.name == null ? 0.4 : 0.9);
        map.put("phone", parsed.phone == null ? 0.0 : 0.95);
        map.put("email", parsed.email == null ? 0.0 : 0.95);
        map.put("skills", parsed.skills.isEmpty() ? 0.3 : 0.85);
        map.put("degree", parsed.degree == null ? 0.3 : 0.8);
        return map;
    }

    public static String evidence(String text, String field) {
        List<Map<String, Object>> evidence = new ArrayList<>();
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("field", field);
        item.put("text", summarize(text));
        item.put("source", "RESUME");
        item.put("offset", 0);
        evidence.add(item);
        return JsonUtil.safeJson(evidence);
    }

    private static String resolveName(String text, String fallback) {
        if (fallback != null && !fallback.isBlank()) {
            return fallback.replaceAll("(?i)resume|cv|简历", "").trim();
        }
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.length() >= 2 && trimmed.length() <= 12
                    && !trimmed.matches(".*[0-9@：:，,。.].*")
                    && (trimmed.contains("简历") || trimmed.matches("[\\u4e00-\\u9fa5]{2,4}"))) {
                return trimmed.replace("个人简历", "").replace("简历", "").trim();
            }
        }
        return null;
    }

    private static String guessJobIntention(String text) {
        for (String keyword : List.of("Java 开发", "Java开发", "后端开发", "前端开发", "测试工程师", "产品经理", "数据分析")) {
            if (text.contains(keyword)) {
                return keyword;
            }
        }
        return null;
    }

    private static Double guessYears(String text) {
        Matcher matcher = Pattern.compile("(20\\d{2})\\s*[-~至]\\s*(20\\d{2}|至今)").matcher(text);
        if (matcher.find()) {
            int start = Integer.parseInt(matcher.group(1));
            int end = "至今".equals(matcher.group(2)) ? java.time.LocalDate.now().getYear()
                    : Integer.parseInt(matcher.group(2));
            return (double) Math.max(0, end - start);
        }
        return null;
    }

    private static String guessSchool(String text) {
        Matcher matcher = Pattern.compile("([\\u4e00-\\u9fa5]{2,12}(?:大学|学院))").matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String guessCompany(String text) {
        Matcher matcher = Pattern.compile("([\\u4e00-\\u9fa5A-Za-z]{2,20}(?:有限公司|科技|集团|银行))").matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String summarize(String text) {
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() > 200 ? normalized.substring(0, 200) : normalized;
    }

    public static class ParsedResume {
        public String name;
        public String phone;
        public String email;
        public String city;
        public String degree;
        public Double years;
        public List<String> skills = List.of();
        public String jobIntention;
        public String school;
        public String currentCompany;
        public String summary;
        public String rawText;
    }
}
