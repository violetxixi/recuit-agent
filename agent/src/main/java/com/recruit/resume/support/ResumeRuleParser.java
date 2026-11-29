package com.recruit.resume.support;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 简历规则解析器：基于关键字 + 正则从纯文本简历中提取结构化信息。
 * <p>
 * 提取字段：姓名、手机号、邮箱、工作年限、最高学历、毕业院校、专业、工作经历、技能标签。
 * 纯规则实现、可解释、无外部依赖；解析结果允许用户通过接口人工修正。
 * 解析顺序与策略见各私有方法注释。
 */
@Component
public class ResumeRuleParser {

    // ---------- 正则 ----------
    /** 手机号：允许中间有空格或短横线 */
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d[\\s-]?\\d{4}[\\s-]?\\d{4})(?!\\d)");
    /** 固定电话兜底 */
    private static final Pattern TEL = Pattern.compile("(?<!\\d)(0\\d{2,3}-?\\d{7,8})(?!\\d)");
    /** 邮箱 */
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    /** 姓名标签 */
    private static final Pattern NAME_LABEL = Pattern.compile(
            "(?:姓\\s*名|Name)\\s*[:：]\\s*([\\u4e00-\\u9fa5·]{2,8}|[A-Za-z][A-Za-z .]{1,30})",
            Pattern.CASE_INSENSITIVE);

    /** 工作年限的多种写法 */
    private static final Pattern[] YEAR_PATTERNS = {
            // "5年以上Java开发经验" / "3年相关工作经验"：允许"经验"前夹少量修饰词
            Pattern.compile("(?<![0-9])(\\d{1,2}(?:\\.\\d)?)\\s*年(?:以上)?[^\\n。；;]{0,10}经验"),
            Pattern.compile("工作年限\\s*[:：]?\\s*(\\d{1,2}(?:\\.\\d)?)"),
            Pattern.compile("(?<![0-9])(\\d{1,2}(?:\\.\\d)?)\\s*年(?:以上)?(?:工作|开发|从业)"),
            Pattern.compile("(?<![0-9])(\\d{1,2})\\s*[-~至]\\s*\\d{1,2}\\s*年")
    };

    /** 工作经历段落起始标题 */
    private static final List<String> WORK_HEADERS =
            List.of("工作经历", "工作经验", "工作履历", "职业经历", "项目经历", "实习经历");
    /** 段落结束标题（遇到任意一个即截断） */
    private static final List<String> SECTION_END_HEADERS = List.of(
            "教育经历", "教育背景", "专业技能", "技能特长", "自我评价", "个人评价",
            "工作经历", "工作履历", "获奖情况", "荣誉证书", "求职意向",
            "个人信息", "联系方式", "基本信息");

    /** 姓名候选行的排除词 */
    private static final Set<String> NAME_STOPWORDS = Set.of(
            "简历", "个人简历", "求职简历", "应聘", "求职意向", "基本信息", "个人信息",
            "联系方式", "教育经历", "工作经历", "自我评价", "项目经历");

    /** 单段工作经历最大保留字符数，避免超大文本进入匹配计算 */
    private static final int MAX_EXPERIENCE_CHARS = 2000;
    /** 技能标签最大数量 */
    private static final int MAX_SKILLS = 30;

    /**
     * 解析简历全文。
     *
     * @param rawText 抽取/识别出的简历纯文本
     * @return 结构化结果；rawText 为空时返回全空结果（不抛异常）
     */
    public ParsedResume parse(String rawText) {
        ParsedResume result = new ParsedResume();
        if (rawText == null || rawText.isBlank()) {
            return result;
        }
        String text = rawText.replace("\r\n", "\n").replace('\r', '\n');
        result.phone = extractPhone(text);
        result.email = extractEmail(text);
        result.name = extractName(text);
        result.education = extractEducation(text);
        result.school = extractSchool(text);
        result.major = extractMajor(text);
        result.workExperience = extractWorkExperience(text);
        result.workYears = extractWorkYears(text, result.workExperience);
        result.skills = extractSkills(text);
        return result;
    }

    // ==================== 各字段提取 ====================

    private String extractPhone(String text) {
        Matcher mobile = PHONE.matcher(text);
        if (mobile.find()) {
            String digits = mobile.group(1).replaceAll("[\\s-]", "");
            // 去掉国际区号 86
            if (digits.length() == 13 && digits.startsWith("86")) {
                digits = digits.substring(2);
            }
            return digits;
        }
        Matcher tel = TEL.matcher(text);
        return tel.find() ? tel.group(1) : null;
    }

    private String extractEmail(String text) {
        Matcher matcher = EMAIL.matcher(text);
        return matcher.find() ? matcher.group() : null;
    }

    /**
     * 姓名提取：
     * 1) 优先匹配 "姓名：xxx" 标签；
     * 2) 否则在前 6 个非空行里找 2-4 个连续汉字（可能形如 "张三 | 男 | ..."）。
     */
    private String extractName(String text) {
        Matcher label = NAME_LABEL.matcher(text);
        if (label.find()) {
            return label.group(1).trim();
        }
        String[] lines = text.split("\n");
        int checked = 0;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (++checked > 6) {
                break;
            }
            String first = trimmed.split("[|｜\\s,，]+")[0].trim();
            if (first.matches("[\\u4e00-\\u9fa5·]{2,4}")
                    && !NAME_STOPWORDS.contains(first)
                    && !first.endsWith("大学")
                    && !first.endsWith("学院")) {
                return first;
            }
        }
        return null;
    }

    /** 最高学历：从高到低匹配第一个出现的关键字 */
    private String extractEducation(String text) {
        if (text.contains("博士")) return "博士";
        if (text.contains("硕士") || text.contains("研究生")) return "硕士";
        if (text.contains("本科") || text.contains("学士")) return "本科";
        if (text.contains("大专") || text.contains("专科")) return "大专";
        if (text.contains("高中") || text.contains("中专") || text.contains("职高") || text.contains("技校")) {
            return "高中";
        }
        return null;
    }

    /** 学历档位：0=未知，1=高中，2=大专，3=本科，4=硕士，5=博士 */
    public static int educationRank(String education) {
        if (education == null) {
            return 0;
        }
        String value = education.trim();
        if (value.contains("博士")) return 5;
        if (value.contains("硕士") || value.contains("研究生")) return 4;
        if (value.contains("本科") || value.contains("学士")) return 3;
        if (value.contains("大专") || value.contains("专科")) return 2;
        if (value.contains("高中") || value.contains("中专") || value.contains("职高") || value.contains("技校")) {
            return 1;
        }
        return 0;
    }

    /** 毕业院校：优先取标签后的内容，再从内容中匹配 "XX大学/学院/学校" */
    private String extractSchool(String text) {
        Matcher label = Pattern.compile("(?:毕业院校|院\\s*校|学校)\\s*[:：]\\s*([^\\n]{2,40})").matcher(text);
        if (label.find()) {
            String institution = findInstitution(label.group(1));
            if (institution != null) {
                return institution;
            }
        }
        return findInstitution(text);
    }

    private String findInstitution(String source) {
        Matcher matcher = Pattern.compile("([\\u4e00-\\u9fa5]{2,20}(?:大学|学院|学校))").matcher(source);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** 专业：优先标签，其次 "XX专业" */
    private String extractMajor(String text) {
        // 标签必须带冒号（"专业：xxx"）：若冒号可选，会把"专业技能"当成专业标签并取到"技能"。
        Matcher label = Pattern.compile("(?:专\\s*业|Major)\\s*[:：]\\s*([^\\n，,；;|]{2,30})",
                Pattern.CASE_INSENSITIVE).matcher(text);
        if (label.find()) {
            return label.group(1).trim();
        }
        Matcher matcher = Pattern.compile("([\\u4e00-\\u9fa5]{2,15})专业").matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        // 兜底：教育经历行常见格式 "XX大学  计算机科学与技术  本科"，取院校后的第一个非学历词
        Matcher afterSchool = Pattern.compile("(?:大学|学院|学校)\\s+([\\u4e00-\\u9fa5]{2,20})").matcher(text);
        if (afterSchool.find()) {
            String candidate = afterSchool.group(1);
            if (!isDegreeWord(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isDegreeWord(String value) {
        return value.contains("本科") || value.contains("硕士") || value.contains("博士")
                || value.contains("大专") || value.contains("学士") || value.contains("研究生")
                || value.contains("学历") || value.contains("学位");
    }

    /**
     * 工作年限：优先显式写法（"3年经验"/"工作年限：3"），"3-5年"取下限；
     * 出现 "应届/无工作经验" 视为 0；没有显式写法时，用工作经历中的起止年份估算。
     */
    private BigDecimal extractWorkYears(String text, String workExperience) {
        if (text.contains("应届") || text.contains("无工作经验")) {
            return BigDecimal.ZERO;
        }
        for (Pattern pattern : YEAR_PATTERNS) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                try {
                    BigDecimal years = new BigDecimal(matcher.group(1));
                    if (years.compareTo(BigDecimal.ZERO) >= 0 && years.compareTo(new BigDecimal("60")) <= 0) {
                        return years;
                    }
                } catch (NumberFormatException ignored) {
                    // 尝试下一个模式
                }
            }
        }
        return estimateYearsFromExperience(workExperience);
    }

    /**
     * 从工作经历中的年份跨度估算年限（最早起始年 → 最晚结束年/"至今"）。
     * 这是显式年限缺失时的兜底，可能因职业空窗略微高估，但比"未识别"更有参考价值。
     */
    private BigDecimal estimateYearsFromExperience(String workExperience) {
        if (workExperience == null || workExperience.isBlank()) {
            return null;
        }
        Matcher matcher = Pattern.compile("(20\\d{2})").matcher(workExperience);
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        while (matcher.find()) {
            int year = Integer.parseInt(matcher.group(1));
            min = Math.min(min, year);
            max = Math.max(max, year);
        }
        if (min == Integer.MAX_VALUE) {
            return null;
        }
        // "至今/现在" 视为当前年份
        if (workExperience.contains("至今") || workExperience.contains("现在")) {
            max = Math.max(max, java.time.Year.now().getValue());
        }
        int years = max - min;
        if (years < 0 || years > 60) {
            return null;
        }
        return BigDecimal.valueOf(years);
    }

    /** 截取工作经历段落：从工作/项目标题开始，到下一个章节标题结束 */
    private String extractWorkExperience(String text) {
        int start = -1;
        String matchedHeader = null;
        for (String header : WORK_HEADERS) {
            int index = text.indexOf(header);
            if (index >= 0 && (start < 0 || index < start)) {
                start = index;
                matchedHeader = header;
            }
        }
        if (start < 0 || matchedHeader == null) {
            return null;
        }
        int bodyStart = start + matchedHeader.length();
        int end = text.length();
        for (String header : SECTION_END_HEADERS) {
            int index = text.indexOf(header, bodyStart + 1);
            if (index > bodyStart && index < end) {
                end = index;
            }
        }
        String body = text.substring(bodyStart, end).trim();
        if (body.isEmpty()) {
            return null;
        }
        // 去掉段落标题后可能残留的冒号
        if (body.startsWith("：") || body.startsWith(":")) {
            body = body.substring(1).trim();
        }
        return body.length() <= MAX_EXPERIENCE_CHARS ? body : body.substring(0, MAX_EXPERIENCE_CHARS);
    }

    /**
     * 技能标签：
     * 1) 词典全文识别（Java/Redis/微服务 等）；
     * 2) 显式 "技能/技术栈" 行及其后 3 行按分隔符切分补充。
     */
    private List<String> extractSkills(String text) {
        LinkedHashSet<String> skills = new LinkedHashSet<>(SkillDictionary.detect(text));

        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.contains("技能") || line.contains("技术栈")) {
                String inline = line.replaceFirst("^[^:：]*[:：]", "");
                skills.addAll(SkillDictionary.fromSkillLine(inline));
                for (int j = i + 1; j < Math.min(lines.length, i + 4); j++) {
                    skills.addAll(SkillDictionary.fromSkillLine(lines[j].trim()));
                }
            }
        }

        List<String> result = new ArrayList<>(skills);
        if (result.size() > MAX_SKILLS) {
            return new ArrayList<>(result.subList(0, MAX_SKILLS));
        }
        return result;
    }

    /**
     * 结构化解析结果。
     * <p>
     * 字段为 null / 空列表表示未识别到，前端可提示用户人工补充。
     */
    public static class ParsedResume {
        private String name;
        private String phone;
        private String email;
        private BigDecimal workYears;
        private String education;
        private String school;
        private String major;
        private String workExperience;
        private List<String> skills = List.of();

        public String getName() { return name; }
        public String getPhone() { return phone; }
        public String getEmail() { return email; }
        public BigDecimal getWorkYears() { return workYears; }
        public String getEducation() { return education; }
        public String getSchool() { return school; }
        public String getMajor() { return major; }
        public String getWorkExperience() { return workExperience; }
        public List<String> getSkills() { return skills; }
    }
}
