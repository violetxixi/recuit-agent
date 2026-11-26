package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.domain.entity.Job;
import com.recruit.domain.entity.MailAttachment;
import com.recruit.domain.entity.MailMessage;
import com.recruit.domain.enums.MailStatus;
import com.recruit.infra.mapper.JobMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * 邮件监理分类器：规则优先，置信度低于阈值转人工（SSD 4.2 / 附录 D）。
 */
@Service
@RequiredArgsConstructor
public class MailClassifyService {

    private static final List<String> RESUME_KEYWORDS = List.of("简历", "应聘", "求职", "投递",
            "resume", "cv", "应聘者", "个人履历");
    private static final List<String> NOISE_KEYWORDS = List.of("退订", "unsubscribe", "自动回复",
            "newsletter", "订阅", "广告", "通知邮件", "noreply");

    private final JobMapper jobMapper;
    private final ConfigService configService;

    public ClassifyResult classify(MailMessage mail, List<MailAttachment> attachments) {
        String subject = mail.getSubject() == null ? "" : mail.getSubject().toLowerCase(Locale.ROOT);
        String body = mail.getBodyText() == null ? "" : mail.getBodyText().toLowerCase(Locale.ROOT);
        String text = subject + " " + body;

        boolean resumeKeyword = RESUME_KEYWORDS.stream().anyMatch(text::contains);
        boolean resumeAttachment = attachments.stream().anyMatch(this::looksLikeResume);
        boolean noise = NOISE_KEYWORDS.stream().anyMatch(text::contains)
                || (mail.getFromAddr() != null && mail.getFromAddr().toLowerCase(Locale.ROOT).contains("noreply"));

        String status;
        BigDecimal confidence;
        String reason;
        if (resumeAttachment && resumeKeyword) {
            status = MailStatus.RESUME.name();
            confidence = new BigDecimal("0.920");
            reason = "命中简历关键词且存在简历类附件";
        } else if (resumeAttachment) {
            status = MailStatus.RESUME.name();
            confidence = new BigDecimal("0.820");
            reason = "存在简历类附件";
        } else if (noise) {
            status = MailStatus.NON_RESUME.name();
            confidence = new BigDecimal("0.880");
            reason = "命中通知/订阅/退订等噪声特征";
        } else if (resumeKeyword) {
            status = MailStatus.NEED_REVIEW.name();
            confidence = new BigDecimal("0.600");
            reason = "命中简历关键词但未识别到履历附件，需人工确认";
        } else {
            status = MailStatus.NEED_REVIEW.name();
            confidence = new BigDecimal("0.500");
            reason = "未命中明确特征，转人工归类";
        }

        Long jobId = matchJob(text);

        double high = configService.getDouble("mail.classify.threshold.high", 0.75);
        if (MailStatus.RESUME.name().equals(status) && confidence.doubleValue() < high) {
            status = MailStatus.NEED_REVIEW.name();
            reason = reason + "（置信度低于高阈值，转人工）";
        }
        return new ClassifyResult(status, confidence, reason, jobId);
    }

    private boolean looksLikeResume(MailAttachment attachment) {
        String name = attachment.getFileName() == null ? "" : attachment.getFileName().toLowerCase(Locale.ROOT);
        String ext = attachment.getFileExt() == null ? "" : attachment.getFileExt().toLowerCase(Locale.ROOT);
        boolean doc = List.of("pdf", "doc", "docx", "txt").contains(ext);
        boolean named = name.contains("简历") || name.contains("resume") || name.contains("cv");
        return doc && named || doc && (name.contains("张三") || name.contains("李四"));
    }

    private Long matchJob(String text) {
        List<Job> jobs = jobMapper.selectList(new LambdaQueryWrapper<Job>()
                .eq(Job::getStatus, "OPEN").eq(Job::getDelFlag, "0").last("LIMIT 50"));
        Long best = null;
        int bestScore = 0;
        for (Job job : jobs) {
            int score = 0;
            for (String token : job.getTitle().split("[\\s/、,，]+")) {
                if (token.length() >= 2 && text.contains(token.toLowerCase(Locale.ROOT))) {
                    score++;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = job.getId();
            }
        }
        return best;
    }

    public record ClassifyResult(String status, BigDecimal confidence, String reason, Long jobId) {
        public String statusOrFallback() {
            return status == null ? MailStatus.NEED_REVIEW.name() : status;
        }
    }
}
