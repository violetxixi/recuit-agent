package com.recruit.memory.service;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.memory.config.MemoryProperties;
import com.recruit.memory.dto.MemorySettingsUpdateRequest;
import com.recruit.memory.dto.MemorySettingsVO;
import com.recruit.memory.entity.MemoryConfigEntity;
import com.recruit.memory.mapper.MemoryConfigMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 记忆全局配置服务单元测试。
 * <p>
 * 覆盖：无配置行时回退 yml、ROOT 修改后立即生效、非 ROOT 403、参数范围校验、
 * 部分字段更新不影响其它字段。
 */
@ExtendWith(MockitoExtension.class)
class MemorySettingsServiceTest {

    private static final Long ROOT_ID = 1L;

    @Mock private MemoryConfigMapper mapper;

    private MemoryProperties properties;
    private MemorySettingsService service;
    private MockedStatic<CurrentUserHolder> holderMock;

    @BeforeEach
    void setUp() {
        properties = new MemoryProperties();
        service = new MemorySettingsService(mapper, properties);
        holderMock = mockStatic(CurrentUserHolder.class);
    }

    @AfterEach
    void tearDown() {
        holderMock.close();
    }

    @Test
    @DisplayName("配置表无记录时回退 yml 默认值")
    void currentFallsBackToYmlWhenNoRow() {
        when(mapper.selectById(1L)).thenReturn(null);

        MemorySettingsVO settings = service.current();

        assertThat(settings.isEnabled()).isTrue();
        assertThat(settings.getShortTermRounds()).isEqualTo(properties.getShortTermRounds());
        assertThat(settings.getRetrievalThreshold()).isEqualTo(properties.getRetrievalThreshold());
        assertThat(settings.getMaxCachedSessions()).isEqualTo(properties.getMaxCachedSessions());
        assertThat(settings.getUpdatedBy()).isNull();
    }

    @Test
    @DisplayName("ROOT 修改：首次写入插入新行，并立即对后续读取生效")
    void rootUpdateInsertsAndTakesEffectImmediately() {
        holderMock.when(CurrentUserHolder::getRole).thenReturn("ROOT");
        holderMock.when(CurrentUserHolder::getUserId).thenReturn(ROOT_ID);
        when(mapper.selectById(1L)).thenReturn(null);

        MemorySettingsUpdateRequest request = new MemorySettingsUpdateRequest();
        request.setShortTermRounds(5);
        request.setRetrievalThreshold(40);

        MemorySettingsVO updated = service.update(request);

        assertThat(updated.getShortTermRounds()).isEqualTo(5);
        assertThat(updated.getRetrievalThreshold()).isEqualTo(40);
        assertThat(updated.getUpdatedBy()).isEqualTo(ROOT_ID);
        // 未提交的字段保持 yml 默认值
        assertThat(updated.getLongTermExpireDays()).isEqualTo(properties.getLongTermExpireDays());

        ArgumentCaptor<MemoryConfigEntity> captor = ArgumentCaptor.forClass(MemoryConfigEntity.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(1L);
        assertThat(captor.getValue().getShortTermRounds()).isEqualTo(5);

        // 快照已刷新：再次 current() 直接返回新值（不依赖数据库）
        assertThat(service.current().getShortTermRounds()).isEqualTo(5);
    }

    @Test
    @DisplayName("已有配置行时只更新提交的字段")
    void updateExistingRowKeepsOtherFields() {
        holderMock.when(CurrentUserHolder::getRole).thenReturn("ROOT");
        holderMock.when(CurrentUserHolder::getUserId).thenReturn(ROOT_ID);
        MemoryConfigEntity existing = new MemoryConfigEntity();
        existing.setId(1L);
        existing.setEnabled(1);
        existing.setShortTermRounds(20);
        existing.setShortTermTtlMinutes(180);
        existing.setLongTermExpireDays(90);
        existing.setContextShortTermLimit(6);
        existing.setContextLongTermLimit(8);
        existing.setContextKeyFactLimit(8);
        existing.setContextMaxChars(2000);
        existing.setRetrievalThreshold(0);
        existing.setMaxCachedSessions(500);
        when(mapper.selectById(1L)).thenReturn(existing);

        MemorySettingsUpdateRequest request = new MemorySettingsUpdateRequest();
        request.setMaxCachedSessions(100);

        MemorySettingsVO updated = service.update(request);

        assertThat(updated.getMaxCachedSessions()).isEqualTo(100);
        assertThat(updated.getShortTermRounds()).isEqualTo(20);
        verify(mapper).updateById(any(MemoryConfigEntity.class));
        verify(mapper, never()).insert(any(MemoryConfigEntity.class));
    }

    @Test
    @DisplayName("非 ROOT 修改返回 403，且不写库")
    void nonRootUpdateForbidden() {
        holderMock.when(CurrentUserHolder::getRole).thenReturn("USER");

        MemorySettingsUpdateRequest request = new MemorySettingsUpdateRequest();
        request.setShortTermRounds(5);

        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("ROOT");
        verify(mapper, never()).insert(any(MemoryConfigEntity.class));
        verify(mapper, never()).updateById(any(MemoryConfigEntity.class));
    }

    @Test
    @DisplayName("参数越界直接拒绝，不写库")
    void invalidRangeRejected() {
        holderMock.when(CurrentUserHolder::getRole).thenReturn("ROOT");

        MemorySettingsUpdateRequest request = new MemorySettingsUpdateRequest();
        request.setRetrievalThreshold(120);

        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("检索阈值");
        verify(mapper, never()).insert(any(MemoryConfigEntity.class));
    }

    @Test
    @DisplayName("数据库记录字段为 NULL 时用 yml 值补齐，不抛异常")
    void nullColumnsFallBackToYml() {
        MemoryConfigEntity row = new MemoryConfigEntity();
        row.setId(1L);
        row.setEnabled(null);
        when(mapper.selectById(1L)).thenReturn(row);

        MemorySettingsVO settings = service.current();

        assertThat(settings.isEnabled()).isTrue();
        assertThat(settings.getShortTermRounds()).isEqualTo(properties.getShortTermRounds());
        assertThat(settings.getContextMaxChars()).isEqualTo(properties.getContextMaxChars());
    }
}
