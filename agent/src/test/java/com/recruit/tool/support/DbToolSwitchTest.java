package com.recruit.tool.support;

import com.recruit.tool.entity.AgentTool;
import com.recruit.tool.mapper.AgentToolMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * DbToolSwitch 单元测试：enabled=0 停用、未登记默认启用、invalidate 后立即生效。
 */
@ExtendWith(MockitoExtension.class)
class DbToolSwitchTest {

    @Mock private AgentToolMapper toolMapper;

    private DbToolSwitch toolSwitch;

    @BeforeEach
    void setUp() {
        toolSwitch = new DbToolSwitch(toolMapper);
    }

    @Test
    void disabledTool_returnsFalse() {
        when(toolMapper.selectList(any())).thenReturn(List.of(tool("listMails", 0)));

        assertThat(toolSwitch.isEnabled("listMails")).isFalse();
    }

    @Test
    void enabledTool_returnsTrue() {
        when(toolMapper.selectList(any())).thenReturn(List.of(tool("listMails", 1)));

        assertThat(toolSwitch.isEnabled("listMails")).isTrue();
    }

    @Test
    void unregisteredTool_defaultsToEnabled() {
        when(toolMapper.selectList(any())).thenReturn(List.of());

        assertThat(toolSwitch.isEnabled("brandNewTool")).isTrue();
    }

    @Test
    void invalidate_reloadsImmediately() {
        when(toolMapper.selectList(any()))
                .thenReturn(List.of(tool("listMails", 0)))
                .thenReturn(List.of(tool("listMails", 1)));

        assertThat(toolSwitch.isEnabled("listMails")).isFalse();
        toolSwitch.invalidate();
        assertThat(toolSwitch.isEnabled("listMails")).isTrue();
    }

    @Test
    void readFailure_defaultsToEnabled() {
        when(toolMapper.selectList(any())).thenThrow(new RuntimeException("db down"));

        assertThat(toolSwitch.isEnabled("listMails")).isTrue();
    }

    private AgentTool tool(String code, int enabled) {
        AgentTool entity = new AgentTool();
        entity.setToolCode(code);
        entity.setEnabled(enabled);
        return entity;
    }
}
