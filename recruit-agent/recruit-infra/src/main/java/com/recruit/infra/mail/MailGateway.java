package com.recruit.infra.mail;

import com.recruit.domain.entity.MailAccount;
import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.Transport;
import jakarta.mail.UIDFolder;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.ReceivedDateTerm;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * IMAP 只读拉取 + SMTP 发送适配器。
 * fake=true 时使用内置模拟邮箱，便于无真实邮箱的本地演示。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MailGateway {

    @Value("${recruit.mail.fake:true}")
    private boolean fake;

    @Value("${recruit.mail.connect-timeout-ms:8000}")
    private int connectTimeout;

    @Value("${recruit.mail.read-timeout-ms:10000}")
    private int readTimeout;

    public boolean verify(String host, int port, boolean ssl, String email, String password) {
        if (fake) {
            return true;
        }
        try (Store store = openStore(host, port, ssl, email, password)) {
            return store.isConnected();
        } catch (Exception e) {
            log.warn("IMAP 校验失败 {}:{} - {}", host, port, e.getMessage());
            return false;
        }
    }

    public List<FetchedMail> fetch(MailAccount account, String password, long lastUid, int limit) {
        if (fake) {
            return List.of(fakeMail(account, lastUid + 1));
        }
        List<FetchedMail> result = new ArrayList<>();
        Properties props = imapProps(account.getImapHost(), account.getImapPort(), "1".equals(account.getImapSsl()));
        boolean oauth2 = "OAUTH2".equalsIgnoreCase(account.getAuthType());
        if (oauth2) {
            props.put("mail.imaps.auth.mechanisms", "XOAUTH2");
            props.put("mail.imap.auth.mechanisms", "XOAUTH2");
        }
        Session session = Session.getInstance(props);
        try (Store store = session.getStore("imaps")) {
            store.connect(account.getImapHost(), account.getImapPort(), account.getAccountEmail(), password);
            Folder folder = store.getFolder(account.getFolder() == null ? "INBOX" : account.getFolder());
            folder.open(Folder.READ_ONLY);
            // 仅拉取最近 7 天，避免首次同步全量
            Date since = Date.from(LocalDateTime.now().minusDays(7).atZone(ZoneId.systemDefault()).toInstant());
            Message[] messages = folder.search(new ReceivedDateTerm(ComparisonTerm.GE, since));
            for (Message message : messages) {
                if (result.size() >= limit) {
                    break;
                }
                try {
                    long uid = folder instanceof UIDFolder uidFolder ? uidFolder.getUID(message) : 0L;
                    if (uid <= lastUid) {
                        continue;
                    }
                    FetchedMail fetched = convert(message);
                    fetched.setUid(uid);
                    result.add(fetched);
                } catch (Exception e) {
                    log.warn("解析邮件失败: {}", e.getMessage());
                }
            }
            folder.close(false);
        } catch (Exception e) {
            throw new IllegalStateException("IMAP 同步失败: " + e.getMessage(), e);
        }
        return result;
    }

    /**
     * SMTP 发送。P0 假定 SMTP 主机由 IMAP 主机推导（imap.xxx → smtp.xxx），真实环境需在配置中补充。
     */
    public String send(String imapHost, String username, String password, String from, String fromName,
                       String to, String subject, String html, String icsContent) {
        return send(imapHost, username, password, from, fromName, to, subject, html, icsContent, false);
    }

    /**
     * @param oauth2 true 时 password 参数为 OAuth2 access token，使用 XOAUTH2 认证
     */
    public String send(String imapHost, String username, String password, String from, String fromName,
                       String to, String subject, String html, String icsContent, boolean oauth2) {
        if (fake) {
            String messageId = "<fake-smtp-" + UUID.randomUUID() + "@recruit.local>";
            log.info("[FAKE SMTP] to={}, subject={}, messageId={}", to, subject, messageId);
            return messageId;
        }
        String smtpHost = imapHost == null ? null : imapHost.replaceFirst("^imap", "smtp");
        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.host", smtpHost);
        props.put("mail.smtp.port", "465");
        props.put("mail.smtp.ssl.enable", "true");
        props.put("mail.smtp.connectiontimeout", String.valueOf(connectTimeout));
        props.put("mail.smtp.timeout", String.valueOf(readTimeout));
        if (oauth2) {
            props.put("mail.smtp.auth.mechanisms", "XOAUTH2");
        }
        Session session = Session.getInstance(props);
        try {
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from, fromName));
            message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to));
            message.setSubject(subject, "UTF-8");
            if (icsContent != null && !icsContent.isBlank()) {
                Multipart multipart = new jakarta.mail.internet.MimeMultipart("mixed");
                BodyPart htmlPart = new jakarta.mail.internet.MimeBodyPart();
                htmlPart.setContent(html, "text/html;charset=UTF-8");
                multipart.addBodyPart(htmlPart);
                BodyPart icsPart = new jakarta.mail.internet.MimeBodyPart();
                icsPart.setContent(icsContent, "text/calendar;charset=UTF-8;method=REQUEST");
                multipart.addBodyPart(icsPart);
                message.setContent(multipart);
            } else {
                message.setContent(html, "text/html;charset=UTF-8");
            }
            message.saveChanges();
            try (Transport transport = session.getTransport("smtp")) {
                transport.connect(smtpHost, 465, username, password);
                transport.sendMessage(message, message.getAllRecipients());
            }
            return message.getMessageID();
        } catch (Exception e) {
            throw new IllegalStateException("SMTP 发送失败: " + e.getMessage(), e);
        }
    }

    private Store openStore(String host, int port, boolean ssl, String email, String password) throws Exception {
        Session session = Session.getInstance(imapProps(host, port, ssl));
        Store store = session.getStore(ssl ? "imaps" : "imap");
        store.connect(host, port, email, password);
        return store;
    }

    private Properties imapProps(String host, int port, boolean ssl) {
        Properties props = new Properties();
        props.put("mail.store.protocol", ssl ? "imaps" : "imap");
        props.put("mail.imaps.host", host);
        props.put("mail.imaps.port", String.valueOf(port));
        props.put("mail.imaps.ssl.enable", String.valueOf(ssl));
        props.put("mail.imaps.connectiontimeout", String.valueOf(connectTimeout));
        props.put("mail.imaps.timeout", String.valueOf(readTimeout));
        props.put("mail.imap.host", host);
        props.put("mail.imap.port", String.valueOf(port));
        return props;
    }

    private FetchedMail convert(Message message) throws Exception {
        FetchedMail mail = new FetchedMail();
        mail.setMessageId(message.getHeader("Message-ID") == null
                ? "<generated-" + UUID.randomUUID() + "@recruit>"
                : message.getHeader("Message-ID")[0]);
        mail.setSubject(message.getSubject());
        Address[] from = message.getFrom();
        if (from != null && from.length > 0) {
            InternetAddress address = (InternetAddress) from[0];
            mail.setFromAddr(address.getAddress());
            mail.setFromName(address.getPersonal());
        }
        mail.setSentTime(message.getSentDate() == null ? LocalDateTime.now()
                : LocalDateTime.ofInstant(message.getSentDate().toInstant(), ZoneId.systemDefault()));
        mail.setReceivedTime(message.getReceivedDate() == null ? LocalDateTime.now()
                : LocalDateTime.ofInstant(message.getReceivedDate().toInstant(), ZoneId.systemDefault()));
        String[] inReplyTo = message.getHeader("In-Reply-To");
        if (inReplyTo != null && inReplyTo.length > 0) {
            mail.setInReplyTo(inReplyTo[0]);
        }
        String[] references = message.getHeader("References");
        if (references != null && references.length > 0) {
            mail.setReferences(String.join(" ", references));
        }
        StringBuilder text = new StringBuilder();
        List<FetchedAttachment> attachments = new ArrayList<>();
        extract(message, text, attachments);
        mail.setBodyText(text.toString());
        mail.setAttachments(attachments);
        return mail;
    }

    private void extract(Part part, StringBuilder text, List<FetchedAttachment> attachments) throws Exception {
        if (part.isMimeType("text/plain")) {
            text.append(part.getContent().toString());
            return;
        }
        if (part.isMimeType("text/html")) {
            text.append(part.getContent().toString());
            return;
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                extract(multipart.getBodyPart(i), text, attachments);
            }
            return;
        }
        String fileName = part.getFileName();
        if (fileName != null) {
            FetchedAttachment attachment = new FetchedAttachment();
            attachment.setFileName(MimeUtility.decodeText(fileName));
            attachment.setMimeType(part.getContentType());
            try (InputStream in = part.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                in.transferTo(out);
                attachment.setContent(out.toByteArray());
                attachment.setSize(out.size());
            }
            attachments.add(attachment);
        }
    }

    private FetchedMail fakeMail(MailAccount account, long uid) {
        FetchedMail mail = new FetchedMail();
        mail.setUid(uid);
        mail.setMessageId("<fake-" + account.getId() + "-" + uid + "@demo.local>");
        mail.setSubject("招聘平台通知 #" + uid + "（模拟邮件）");
        mail.setFromAddr("noreply@demo.local");
        mail.setFromName("招聘平台");
        mail.setSentTime(LocalDateTime.now());
        mail.setReceivedTime(LocalDateTime.now());
        mail.setBodyText("这是一封由系统模拟生成的同步邮件，用于演示邮件监理流程。"
                + "如需接入真实邮箱，请将 recruit.mail.fake 设为 false 并配置 IMAP 授权码。");
        mail.setAttachments(List.of());
        return mail;
    }

    @Data
    public static class FetchedMail {
        private String messageId;
        private Long uid;
        private String subject;
        private String fromAddr;
        private String fromName;
        private LocalDateTime sentTime;
        private LocalDateTime receivedTime;
        private String bodyText;
        /** 原始邮件 In-Reply-To 头，用于识别候选人对邀约的回复 */
        private String inReplyTo;
        /** 原始邮件 References 头 */
        private String references;
        private List<FetchedAttachment> attachments = new ArrayList<>();

        public boolean hasAttachment() {
            return attachments != null && !attachments.isEmpty();
        }
    }

    @Data
    public static class FetchedAttachment {
        private String fileName;
        private String mimeType;
        private long size;
        private byte[] content;
    }

    @SuppressWarnings("unused")
    private String decode(String value) {
        return new String(value.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
