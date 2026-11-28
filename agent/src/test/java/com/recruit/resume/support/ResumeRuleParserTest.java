package com.recruit.resume.support;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 简历规则解析器单元测试。
 * <p>
 * 覆盖：姓名/手机/邮箱/学历/院校/专业/工作年限/技能/工作经历的提取，
 * 以及空文本降级、学历档位映射。
 */
class ResumeRuleParserTest {

    private final ResumeRuleParser parser = new ResumeRuleParser();

    private static final String SAMPLE = """
            张三
            手机：13812345678
            邮箱：zhangsan@example.com
            性别：男 | 年龄：28
            求职意向：Java开发工程师

            教育背景
            2013.09-2017.06  北京大学  计算机科学与技术  本科

            工作经历
            2019.07-2023.06  某互联网公司  Java开发工程师
            负责订单系统开发，使用 Spring Boot、MySQL、Redis，参与微服务改造。
            2017.07-2019.06  某科技公司  后端开发
            参与高并发系统优化，使用 Docker 部署。

            专业技能
            Java、Spring、MyBatis、MySQL、Redis、Docker

            自我评价
            学习能力强，具备良好的团队协作意识。
            """;

    @Test
    void parse_extractsCoreFields() {
        ResumeRuleParser.ParsedResume parsed = parser.parse(SAMPLE);

        assertThat(parsed.getName()).isEqualTo("张三");
        assertThat(parsed.getPhone()).isEqualTo("13812345678");
        assertThat(parsed.getEmail()).isEqualTo("zhangsan@example.com");
        assertThat(parsed.getEducation()).isEqualTo("本科");
        assertThat(parsed.getSchool()).isEqualTo("北京大学");
        assertThat(parsed.getMajor()).isEqualTo("计算机科学与技术");
        // 没有显式 "X年经验"，用工作经历年份跨度 2017→2023 估算
        assertThat(parsed.getWorkYears()).isEqualByComparingTo(new BigDecimal("6"));
        assertThat(parsed.getWorkExperience()).contains("订单系统开发");
        assertThat(parsed.getSkills()).contains("Java", "Spring", "MySQL", "Redis", "Docker");
    }

    @Test
    void parse_explicitYears_takesPriority() {
        String text = "李四\n手机 13900001111\n邮箱 lisi@test.com\n5年以上Java开发经验\n本科\n清华大学";
        ResumeRuleParser.ParsedResume parsed = parser.parse(text);

        assertThat(parsed.getName()).isEqualTo("李四");
        assertThat(parsed.getWorkYears()).isEqualByComparingTo(new BigDecimal("5"));
        assertThat(parsed.getEducation()).isEqualTo("本科");
    }

    @Test
    void parse_blankText_returnsEmptyWithoutException() {
        ResumeRuleParser.ParsedResume parsed = parser.parse("   ");

        assertThat(parsed.getName()).isNull();
        assertThat(parsed.getPhone()).isNull();
        assertThat(parsed.getWorkYears()).isNull();
        assertThat(parsed.getSkills()).isEmpty();
    }

    @Test
    void educationRank_mapsLevels() {
        assertThat(ResumeRuleParser.educationRank("博士")).isEqualTo(5);
        assertThat(ResumeRuleParser.educationRank("硕士")).isEqualTo(4);
        assertThat(ResumeRuleParser.educationRank("本科")).isEqualTo(3);
        assertThat(ResumeRuleParser.educationRank("大专")).isEqualTo(2);
        assertThat(ResumeRuleParser.educationRank("高中")).isEqualTo(1);
        assertThat(ResumeRuleParser.educationRank(null)).isZero();
    }
}
