package com.recruit.personaltool.support;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JsonPathLite 单元测试：覆盖常用路径、数组下标、路径不存在与空路径。
 */
class JsonPathLiteTest {

    private final Object root = Map.of(
            "data", Map.of(
                    "total", 2,
                    "items", List.of(
                            Map.of("name", "第一条", "tags", List.of("a", "b")),
                            Map.of("name", "第二条"))),
            "code", 0);

    @Test
    void extract_nestedField_returnsValue() {
        assertThat(JsonPathLite.extract(root, "$.data.total")).isEqualTo(2);
        assertThat(JsonPathLite.extract(root, "$.code")).isEqualTo(0);
    }

    @Test
    void extract_arrayIndex_returnsValue() {
        assertThat(JsonPathLite.extract(root, "$.data.items[0].name")).isEqualTo("第一条");
        assertThat(JsonPathLite.extract(root, "$.data.items[1].name")).isEqualTo("第二条");
        assertThat(JsonPathLite.extract(root, "$.data.items[0].tags[1]")).isEqualTo("b");
    }

    @Test
    void extract_withoutDollarPrefix_works() {
        assertThat(JsonPathLite.extract(root, "data.items[0].name")).isEqualTo("第一条");
    }

    @Test
    void extract_missingPath_returnsNull() {
        assertThat(JsonPathLite.extract(root, "$.data.items[9].name")).isNull();
        assertThat(JsonPathLite.extract(root, "$.data.unknown")).isNull();
        assertThat(JsonPathLite.extract(root, "$.data.items.name")).isNull();
    }

    @Test
    void extract_blankPath_returnsRoot() {
        assertThat(JsonPathLite.extract(root, "")).isSameAs(root);
        assertThat(JsonPathLite.extract(root, "$")).isSameAs(root);
    }
}
