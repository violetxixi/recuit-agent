package com.recruit.conversation;

import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.ConversationUpdateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.dto.MessageUpdateRequest;
import com.recruit.conversation.dto.MessageVO;
import com.recruit.conversation.dto.PageResult;
import com.recruit.conversation.dto.SessionDetailVO;
import com.recruit.conversation.dto.SessionVO;
import com.recruit.conversation.service.ConversationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 对话持久化集成测试：连真实 MySQL，验证 Flyway V6 建表、CRUD 全链路、
 * 以及并发追加消息时 message_count 与会话内实际消息数的一致性。
 * <p>
 * 运行前提：先执行 docker compose up -d 启动 MySQL（端口 3307）。
 */
@SpringBootTest
class ConversationIntegrationTest {

    /** 使用一个不会与真实账号冲突的测试用户 id（会话表无外键，可直接写入） */
    private static final Long TEST_USER = 999_000_001L;

    @Autowired
    private ConversationService service;

    private final List<Long> createdSessionIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        authenticate(TEST_USER);
    }

    @AfterEach
    void tearDown() {
        for (Long id : createdSessionIds) {
            try {
                service.delete(id);
            } catch (Exception ignored) {
                // 已删除或不存在都忽略
            }
        }
        createdSessionIds.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void lifecycle_crudAndPagination() {
        ConversationCreateRequest create = new ConversationCreateRequest();
        create.setTitle("集成测试会话");
        create.setContent("你好，帮我看看邮件");
        SessionVO session = service.create(create);
        createdSessionIds.add(session.getId());

        assertThat(session.getMessageCount()).isEqualTo(1);

        // 分页列表（按用户 id）
        PageResult<SessionVO> page = service.listByUser(TEST_USER, 1, 10, null, null, null);
        assertThat(page.getRecords()).extracting(SessionVO::getId).contains(session.getId());

        // 详情（含 1 条消息）
        SessionDetailVO detail = service.detail(session.getId());
        assertThat(detail.getMessages()).hasSize(1);

        // 追加消息 → 计数 2
        MessageAppendRequest append = new MessageAppendRequest();
        append.setRole("ASSISTANT");
        append.setContent("你目前有 10 封邮件");
        MessageVO appended = service.appendMessage(session.getId(), append);

        PageResult<MessageVO> messages = service.listMessages(session.getId(), 1, 20);
        assertThat(messages.getTotal()).isEqualTo(2);

        // 更新消息内容
        MessageUpdateRequest updateMessage = new MessageUpdateRequest();
        updateMessage.setContent("你目前有 10 封未读邮件");
        MessageVO updated = service.updateMessage(session.getId(), appended.getId(), updateMessage);
        assertThat(updated.getContent()).contains("未读");

        // 更新会话标题
        ConversationUpdateRequest updateSession = new ConversationUpdateRequest();
        updateSession.setTitle("面试邮件整理");
        assertThat(service.update(session.getId(), updateSession).getTitle()).isEqualTo("面试邮件整理");

        // 删除单条消息 → 计数 1
        service.deleteMessage(session.getId(), appended.getId());
        assertThat(service.detail(session.getId()).getSession().getMessageCount()).isEqualTo(1);

        // 删除会话
        service.delete(session.getId());
        createdSessionIds.remove(session.getId());
        assertThatThrownBy(() -> service.detail(session.getId()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void concurrentAppends_keepCountConsistent() throws Exception {
        ConversationCreateRequest create = new ConversationCreateRequest();
        create.setTitle("并发追加测试");
        SessionVO session = service.create(create);
        createdSessionIds.add(session.getId());

        int threadCount = 10;
        int perThread = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);

        for (int t = 0; t < threadCount; t++) {
            final int threadIndex = t;
            pool.submit(() -> {
                // SecurityContext 是 ThreadLocal，工作线程需各自注入登录态
                authenticate(TEST_USER);
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        MessageAppendRequest request = new MessageAppendRequest();
                        request.setRole("USER");
                        request.setContent("并发消息-" + threadIndex + "-" + i);
                        service.appendMessage(session.getId(), request);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    SecurityContextHolder.clearContext();
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertThat(done.await(60, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();

        int expected = threadCount * perThread;
        SessionDetailVO detail = service.detail(session.getId());
        assertThat(detail.getSession().getMessageCount()).isEqualTo(expected);
        assertThat(detail.getMessages()).hasSize(expected);
        assertThat(service.listMessages(session.getId(), 1, 1).getTotal()).isEqualTo(expected);
    }

    private void authenticate(Long userId) {
        CurrentUser user = new CurrentUser(userId, "it-user", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
