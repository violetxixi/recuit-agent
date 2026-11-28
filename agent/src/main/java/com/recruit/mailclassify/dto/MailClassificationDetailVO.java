package com.recruit.mailclassify.dto;

import java.time.LocalDateTime;

/**
 * 分类详情：在列表项基础上补充完整邮件内容（正文为解密后的明文），供审核人员判断。
 */
public class MailClassificationDetailVO extends MailClassificationVO {

    private String mailboxEmail;
    private String toAddr;
    private LocalDateTime sentAt;
    /** 解密后的邮件正文 */
    private String body;

    public String getMailboxEmail() { return mailboxEmail; }
    public void setMailboxEmail(String mailboxEmail) { this.mailboxEmail = mailboxEmail; }

    public String getToAddr() { return toAddr; }
    public void setToAddr(String toAddr) { this.toAddr = toAddr; }

    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }
}
