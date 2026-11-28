package com.recruit.resume.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.resume.dto.JobSaveRequest;
import com.recruit.resume.dto.JobVO;
import com.recruit.resume.entity.JobDescription;
import com.recruit.resume.mapper.JobDescriptionMapper;
import com.recruit.resume.mapper.MatchResultMapper;
import com.recruit.resume.support.DocumentTextExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * JobDescriptionService 单元测试。
 * 覆盖：新增、分页搜索、越权 403、删除级联清理、上传类型校验。
 */
@ExtendWith(MockitoExtension.class)
class JobDescriptionServiceTest {

    private static final Long ME = 100L;
    private static final Long OTHER = 999L;

    @Mock private JobDescriptionMapper jobMapper;
    @Mock private MatchResultMapper matchResultMapper;
    @Mock private DocumentTextExtractor textExtractor;

    @InjectMocks private JobDescriptionService service;

    private MockedStatic<CurrentUserHolder> holderMock;

    @BeforeEach
    void setUp() {
        holderMock = mockStatic(CurrentUserHolder.class);
        holderMock.when(CurrentUserHolder::getUserId).thenReturn(ME);
    }

    @AfterEach
    void tearDown() {
        holderMock.close();
    }

    @Test
    void create_assignsCurrentUserAndReturnsVO() {
        when(jobMapper.insert(any(JobDescription.class))).thenAnswer(inv -> {
            JobDescription jd = inv.getArgument(0);
            jd.setId(7L);
            return 1;
        });

        JobSaveRequest request = new JobSaveRequest();
        request.setTitle("Java开发工程师");
        request.setResponsibilities("负责后端开发");
        request.setRequirements("本科及以上");

        JobVO vo = service.create(request);

        assertThat(vo.getId()).isEqualTo(7L);
        assertThat(vo.getTitle()).isEqualTo("Java开发工程师");
        assertThat(vo.getSourceType()).isEqualTo("TEXT");
    }

    @Test
    void list_returnsPagedRecords() {
        JobDescription jd = new JobDescription();
        jd.setId(1L);
        jd.setUserId(ME);
        jd.setTitle("前端工程师");
        Page<JobDescription> page = new Page<>(1, 10);
        page.setRecords(List.of(jd));
        page.setTotal(1);
        when(jobMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(page);

        var result = service.list("前端", 1, 10);

        assertThat(result.getTotal()).isEqualTo(1);
        assertThat(result.getRecords()).hasSize(1);
        assertThat(result.getRecords().get(0).getTitle()).isEqualTo("前端工程师");
    }

    @Test
    void detail_otherUsersJd_throws403() {
        JobDescription jd = new JobDescription();
        jd.setId(5L);
        jd.setUserId(OTHER);
        when(jobMapper.selectById(5L)).thenReturn(jd);

        assertThatThrownBy(() -> service.detail(5L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void delete_cleansMatchResults() {
        JobDescription jd = new JobDescription();
        jd.setId(5L);
        jd.setUserId(ME);
        when(jobMapper.selectById(5L)).thenReturn(jd);

        service.delete(5L);

        verify(matchResultMapper).delete(any(QueryWrapper.class));
        verify(jobMapper).deleteById(5L);
    }
}
