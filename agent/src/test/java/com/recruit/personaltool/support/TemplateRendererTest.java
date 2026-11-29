package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TemplateRenderer 单元测试：变量替换、过滤器、条件分支、缺失变量与常用变量根。
 */
class TemplateRendererTest {

    private final TemplateRenderer renderer = new TemplateRenderer(new ObjectMapper());

    private Map<String, Object> variables() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("name", "张三");
        args.put("city", "");
        args.put("meta", Map.of("source", "test"));
        return TemplateRenderer.variables(args, 7L, "query_weather", "天气查询");
    }

    @Test
    void render_plainVariable_replaces() {
        assertThat(renderer.render("你好 {{args.name}}", variables())).isEqualTo("你好 张三");
        assertThat(renderer.render("{{tool.code}}-{{user.id}}", variables()))
                .isEqualTo("query_weather-7");
    }

    @Test
    void render_jsonFilter_serializesObject() {
        assertThat(renderer.render("{{args.meta|json}}", variables()))
                .isEqualTo("{\"source\":\"test\"}");
    }

    @Test
    void render_urlFilter_encodesValue() {
        String encoded = renderer.render("{{args.name|url}}", variables());
        assertThat(encoded).isNotEqualTo("张三");
        assertThat(encoded).contains("%");
    }

    @Test
    void render_ifBlock_respectsTruthiness() {
        String template = "{{#if args.city}}城市：{{args.city}}{{else}}未填写城市{{/if}}";
        assertThat(renderer.render(template, variables())).isEqualTo("未填写城市");

        Map<String, Object> withCity = new LinkedHashMap<>();
        withCity.put("city", "北京");
        Map<String, Object> variables = TemplateRenderer.variables(withCity, 1L, "code", "name");
        assertThat(renderer.render(template, variables)).isEqualTo("城市：北京");
    }

    @Test
    void render_ifBlockWithoutElse_rendersEmptyWhenFalse() {
        String template = "结果：{{#if args.city}}{{args.city}}{{/if}}";
        assertThat(renderer.render(template, variables())).isEqualTo("结果：");
    }

    @Test
    void render_missingVariable_rendersEmpty() {
        assertThat(renderer.render("A{{args.none}}B", variables())).isEqualTo("AB");
    }

    @Test
    void render_nowAndUuid_areAvailable() {
        String rendered = renderer.render("{{now}}|{{uuid}}", variables());
        assertThat(rendered).contains("|");
        assertThat(rendered.split("\\|")).hasSize(2);
        assertThat(rendered.split("\\|")[1]).isNotBlank();
    }

    @Test
    void render_blankTemplate_returnsEmpty() {
        assertThat(renderer.render(null, variables())).isEmpty();
        assertThat(renderer.render("", variables())).isEmpty();
    }
}
