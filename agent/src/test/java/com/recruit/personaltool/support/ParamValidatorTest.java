package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.dto.ParamDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ParamValidator 单元测试：定义校验、必填校验、默认值、类型转换与 MCP schema 推导。
 */
class ParamValidatorTest {

    private final ParamValidator validator = new ParamValidator(new ObjectMapper());

    @Test
    void parseAndWrite_roundTrip() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("keyword", "string", true, "关键词", null));
        String json = validator.write(definitions);
        List<ParamDefinition> parsed = validator.parse(json);
        assertThat(parsed).hasSize(1);
        assertThat(parsed.get(0).getName()).isEqualTo("keyword");
        assertThat(parsed.get(0).getRequired()).isTrue();
    }

    @Test
    void validate_missingRequired_throws() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("keyword", "string", true, null, null));
        assertThatThrownBy(() -> validator.validate(definitions, Map.of()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("缺少必填参数");
    }

    @Test
    void validate_defaultValue_appliedAndCoerced() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("page", "integer", false, null, "2"));
        Map<String, Object> result = validator.validate(definitions, Map.of());
        assertThat(result.get("page")).isEqualTo(2L);
    }

    @Test
    void validate_typeCoercion_works() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("count", "integer", true, null, null),
                new ParamDefinition("ratio", "number", false, null, null),
                new ParamDefinition("enabled", "boolean", false, null, null));
        Map<String, Object> result = validator.validate(definitions,
                Map.of("count", "7", "ratio", "0.5", "enabled", "true"));
        assertThat(result.get("count")).isEqualTo(7L);
        assertThat(result.get("ratio")).isEqualTo(0.5D);
        assertThat(result.get("enabled")).isEqualTo(true);
    }

    @Test
    void validate_invalidType_throws() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("tags", "array", true, null, null));
        assertThatThrownBy(() -> validator.validate(definitions, Map.of("tags", "not-array")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("tags");
    }

    @Test
    void validate_extraArguments_areKept() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("keyword", "string", false, null, null));
        Map<String, Object> result = validator.validate(definitions,
                Map.of("keyword", "a", "extra", 1));
        assertThat(result).containsEntry("extra", 1);
    }

    @Test
    void validateDefinitions_duplicateName_throws() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("name", "string", false, null, null),
                new ParamDefinition("name", "integer", false, null, null));
        assertThatThrownBy(() -> validator.validateDefinitions(definitions))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重复");
    }

    @Test
    void validateDefinitions_invalidName_throws() {
        List<ParamDefinition> definitions = List.of(
                new ParamDefinition("bad-name", "string", false, null, null));
        assertThatThrownBy(() -> validator.validateDefinitions(definitions))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不合法");
    }

    @Test
    void fromJsonSchema_derivesDefinitionsAndSkipsInvalidNames() {
        String schema = """
                {
                  "type": "object",
                  "properties": {
                    "text": {"type": "string", "description": "文本"},
                    "limit": {"type": "integer", "default": 10},
                    "bad-name": {"type": "string"}
                  },
                  "required": ["text"]
                }
                """;
        List<ParamDefinition> definitions = validator.fromJsonSchema(schema);
        assertThat(definitions).extracting(ParamDefinition::getName)
                .containsExactly("text", "limit");
        assertThat(definitions.get(0).getRequired()).isTrue();
        assertThat(definitions.get(1).getType()).isEqualTo("integer");
    }

    @Test
    void fromJsonSchema_invalidJson_returnsEmpty() {
        assertThat(validator.fromJsonSchema("{not-json")).isEmpty();
        assertThat(validator.fromJsonSchema(null)).isEmpty();
    }
}
