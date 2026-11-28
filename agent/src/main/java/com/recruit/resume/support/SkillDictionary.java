package com.recruit.resume.support;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 技能词典：用于从 JD / 简历文本中识别技能标签。
 * <p>
 * 纯规则实现，不依赖分词库：
 * <ul>
 *   <li>拉丁技能词（Java、Redis 等）按单词边界匹配，避免 "Go" 命中 "Google"；</li>
 *   <li>含符号的技能（C++、C#、.NET、Node.js）退化为包含匹配；</li>
 *   <li>中文技能词（微服务、高并发等）直接包含匹配。</li>
 * </ul>
 * 词典覆盖常见后端/前端/数据方向，可按需在此追加。
 */
public final class SkillDictionary {

    private SkillDictionary() {}

    /** 规范技能名列表（展示用） */
    private static final List<String> SKILLS = List.of(
            // 后端语言与框架
            "Java", "Spring", "Spring Boot", "Spring Cloud", "MyBatis", "MyBatis-Plus",
            "JVM", "JUC", "Dubbo", "Netty", "Tomcat", "Nginx", "Zookeeper",
            "Python", "Go", "C++", "C#", ".NET", "PHP", "Node.js", "Scala", "Ruby",
            // 数据库与中间件
            "MySQL", "Oracle", "PostgreSQL", "SQL Server", "MongoDB", "Redis",
            "RabbitMQ", "Kafka", "RocketMQ", "Elasticsearch", "ClickHouse", "HBase",
            // 工程化与运维
            "Docker", "Kubernetes", "Linux", "Git", "Maven", "Gradle", "Jenkins", "CI/CD",
            // 前端
            "Vue", "React", "Angular", "JavaScript", "TypeScript", "HTML", "CSS",
            "Element UI", "Element Plus", "Webpack", "Vite",
            // 大数据 / 算法
            "Hadoop", "Spark", "Flink", "Hive", "数据分析", "机器学习", "深度学习", "算法",
            // 通用能力
            "微服务", "分布式", "高并发", "消息队列", "缓存", "性能优化", "设计模式",
            "多线程", "单元测试", "敏捷开发", "项目管理", "数据结构"
    );

    /** 别名 → 规范名（小写匹配） */
    private static final List<String[]> ALIASES = List.of(
            new String[]{"springboot", "Spring Boot"},
            new String[]{"springcloud", "Spring Cloud"},
            new String[]{"mybatisplus", "MyBatis-Plus"},
            new String[]{"k8s", "Kubernetes"},
            new String[]{"nodejs", "Node.js"},
            new String[]{"elementui", "Element UI"},
            new String[]{"elementplus", "Element Plus"},
            new String[]{"devops", "CI/CD"}
    );

    /**
     * 从文本中识别技能（保持词典顺序，去重）。
     */
    public static Set<String> detect(String text) {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return found;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String skill : SKILLS) {
            String key = skill.toLowerCase(Locale.ROOT);
            if (isLatinWord(key)) {
                // 单词边界：前后不能是字母/数字，避免子串误命中
                String regex = "(?<![a-z0-9])" + Pattern.quote(key) + "(?![a-z0-9])";
                if (Pattern.compile(regex).matcher(lower).find()) {
                    found.add(skill);
                }
            } else if (lower.contains(key)) {
                found.add(skill);
            }
        }
        for (String[] alias : ALIASES) {
            if (lower.contains(alias[0])) {
                found.add(alias[1]);
            }
        }
        return found;
    }

    /**
     * 解析显式技能行（如 "技能：Java、MySQL、Redis"），按常见分隔符切分。
     */
    public static Set<String> fromSkillLine(String line) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (line == null || line.isBlank()) {
            return result;
        }
        for (String part : line.split("[,，、;；/|\\s]+")) {
            String token = part.trim();
            if (token.length() >= 2 && token.length() <= 24) {
                result.add(token);
            }
        }
        return result;
    }

    /** 是否纯拉丁字母/数字/空格组成的词（可用单词边界匹配） */
    private static boolean isLatinWord(String key) {
        return key.matches("[a-z0-9 ]+");
    }
}
