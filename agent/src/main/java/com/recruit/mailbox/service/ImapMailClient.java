package com.recruit.mailbox.service;

import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.search.AndTerm;
import jakarta.mail.search.BodyTerm;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.FromStringTerm;
import jakarta.mail.search.OrTerm;
import jakarta.mail.search.ReceivedDateTerm;
import jakarta.mail.search.SearchTerm;
import jakarta.mail.search.SubjectTerm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * IMAP 邮件读取客户端（jakarta.mail / angus-mail 实现）。
 * <p>
 * 职责：按用户邮箱的 IMAP 配置建立连接，读取收件箱（INBOX）并完成：
 * 列表、按关键词/发件人/时间筛选、查看完整内容、标记已读/未读。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>每次调用独立建立连接，用完即关（try-with-resources 包装 Store/Folder），无跨请求状态；</li>
 *   <li>列表与详情用 READ_ONLY 打开，避免"查看即已读"；只有标记已读/未读才用 READ_WRITE；</li>
 *   <li>这里是纯技术客户端，只抛原始异常；对外的友好提示与结构化返回由 {@code MailboxTools} 负责。</li>
 * </ul>
 */
@Component
public class ImapMailClient {

    private static final Logger log = LoggerFactory.getLogger(ImapMailClient.class);

    /** 网络超时（毫秒），避免 IMAP 服务器无响应时工具调用长时间挂起 */
    private static final int NETWORK_TIMEOUT_MS = 10_000;
    /** 邮件正文最大返回字符数，防止超大 HTML 邮件撑爆模型上下文 */
    private static final int MAX_BODY_CHARS = 20_000;
    /** 同步摘要（snippet）最大字符数，与 mail_message.snippet 列宽匹配 */
    private static final int MAX_SNIPPET_CHARS = 200;
    /** 单个附件下载上限（20MB），防止超大附件拖垮导入流程 */
    private static final int MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024;
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** IMAP 连接参数（password 为明文，只在内存中使用，不落库、不打日志） */
    public record MailConfig(String host, int port, boolean ssl, String username, String password) {
    }

    /** 邮件摘要（列表/筛选返回） */
    public record MailSummary(int messageNumber, String subject, String from, String fromAddress,
                              String sentDate, boolean seen, int size) {
    }

    /** 邮件轻量摘要（列表 + 正文片段），供聊天页邮件卡片展示 */
    public record MailBrief(int messageNumber, String subject, String from, String fromAddress,
                            String sentDate, boolean seen, String snippet) {
    }

    /** 邮件详情（正文 + 附件名） */
    public record MailDetail(int messageNumber, String subject, String from, String fromAddress,
                             String to, String cc, String sentDate, boolean seen,
                             String contentType, String body, List<String> attachments) {
    }

    /**
     * 增量同步用的邮件快照（按 IMAP UID 定位，而非序号）。
     * <p>
     * 与 {@link MailSummary}/{@link MailDetail} 的区别：这里以 UID 为主键，且一次性带出
     * 主题、发件人、收件人、时间、正文摘要与正文，供 mail_message 本地镜像直接落库。
     */
    public record SyncedMail(long uid, String subject, String fromName, String fromAddress, String to,
                             LocalDateTime sentAt, String snippet, String body,
                             boolean hasAttachment, String attachmentNames, int size, boolean seen) {
    }

    /**
     * 查询/筛选收件箱邮件，按时间倒序（最新的在前）。
     *
     * @param keyword 关键词，匹配主题或正文；为空表示不筛选
     * @param from    发件人关键字；为空表示不筛选
     * @param start   起始日期（按收件时间），可为 null
     * @param end     结束日期（按收件时间，含当天），可为 null
     * @param limit   最大返回条数
     * @param offset  跳过最新邮件的条数（分页）
     */
    public List<MailSummary> list(MailConfig config, String keyword, String from,
                                  LocalDate start, LocalDate end, int limit, int offset)
            throws MessagingException {
        try (Connection connection = open(config, Folder.READ_ONLY)) {
            Message[] messages = searchMessages(connection.folder, keyword, from, start, end);
            List<MailSummary> result = new ArrayList<>();
            // Message[] 按序号升序（旧→新），从尾部开始遍历即"最新优先"
            int index = messages.length - 1 - Math.max(offset, 0);
            while (index >= 0 && result.size() < limit) {
                result.add(toSummary(messages[index]));
                index--;
            }
            return result;
        }
    }

    /**
     * 批量读取邮件轻量摘要（含正文片段），供聊天页的邮件卡片一次性补齐摘要内容。
     * <p>
     * 与 {@link #detail} 的区别：不返回完整正文与附件，只取前 {@link #MAX_SNIPPET_CHARS} 个字符；
     * 单封读取失败只跳过该封，不影响其他邮件。
     *
     * @param config        邮箱连接参数
     * @param messageNumbers 收件箱邮件序号（来自 Agent 的 listMails/searchMails 结果）
     */
    public List<MailBrief> brief(MailConfig config, List<Integer> messageNumbers)
            throws MessagingException, IOException {
        List<MailBrief> result = new ArrayList<>();
        if (messageNumbers == null || messageNumbers.isEmpty()) {
            return result;
        }
        try (Connection connection = open(config, Folder.READ_ONLY)) {
            for (Integer number : messageNumbers) {
                if (number == null || number < 1) {
                    continue;
                }
                try {
                    Message message = requireMessage(connection.folder, number);
                    String body = extractText(message);
                    result.add(new MailBrief(
                            number,
                            safeSubject(message),
                            firstDisplayAddress(message.getFrom()),
                            firstAddress(message.getFrom()),
                            formatDate(message.getSentDate() != null ? message.getSentDate() : message.getReceivedDate()),
                            message.isSet(Flags.Flag.SEEN),
                            toSnippet(body)));
                } catch (Exception e) {
                    // 邮件可能已被移动/删除，跳过该封即可
                    log.debug("读取邮件摘要失败 messageNumber={}: {}", number, e.getMessage());
                }
            }
        }
        return result;
    }

    /** 查看指定邮件（收件箱内序号）的完整内容 */
    public MailDetail detail(MailConfig config, int messageNumber) throws MessagingException, IOException {
        try (Connection connection = open(config, Folder.READ_ONLY)) {
            Message message = requireMessage(connection.folder, messageNumber);
            String body = truncate(extractText(message));
            List<String> attachments = new ArrayList<>();
            collectAttachments(message, attachments);
            return new MailDetail(
                    messageNumber,
                    safeSubject(message),
                    firstDisplayAddress(message.getFrom()),
                    firstAddress(message.getFrom()),
                    joinAddresses(message.getRecipients(Message.RecipientType.TO)),
                    joinAddresses(message.getRecipients(Message.RecipientType.CC)),
                    formatDate(message.getSentDate() != null ? message.getSentDate() : message.getReceivedDate()),
                    message.isSet(Flags.Flag.SEEN),
                    message.getContentType(),
                    body,
                    attachments);
        }
    }

    /**
     * 按 UID 下载指定附件（只读，不改变服务端已读状态）。
     * <p>
     * 邮件同步只保存附件名，不保存文件内容；简历导入时按需回源 IMAP 拉取一次附件。
     * 未找到同名附件返回 null，由调用方转为"跳过"状态。
     *
     * @param uid      IMAP UID（mail_message.uid）
     * @param fileName 附件名（mail_message.attachment_names 中的一项）
     */
    public byte[] downloadAttachment(MailConfig config, long uid, String fileName)
            throws MessagingException, IOException {
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        try (Connection connection = open(config, Folder.READ_ONLY)) {
            UIDFolder uidFolder = requireUidFolder(connection.folder);
            Message message = uidFolder.getMessageByUID(uid);
            if (message == null) {
                return null;
            }
            return findAttachment(message, fileName.trim());
        }
    }

    /** 递归查找同名附件并读取字节（命中第一个即返回） */
    private byte[] findAttachment(Part part, String target) throws MessagingException, IOException {
        String name = part.getFileName();
        if (name != null && !name.isBlank() && decodeText(name).equals(target)) {
            try (InputStream in = part.getInputStream()) {
                byte[] data = in.readAllBytes();
                if (data.length > MAX_ATTACHMENT_BYTES) {
                    throw new IOException("附件超过 20MB 限制");
                }
                return data;
            }
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                byte[] data = findAttachment(multipart.getBodyPart(i), target);
                if (data != null) {
                    return data;
                }
            }
        } else if (part.isMimeType("message/rfc822")) {
            Object nested = part.getContent();
            if (nested instanceof Part nestedPart) {
                return findAttachment(nestedPart, target);
            }
        }
        return null;
    }

    /**
     * 标记已读/未读。
     * <p>
     * IMAP 协议允许设置 \Seen，但"清除 \Seen"依赖服务器支持；不支持的服务器会抛 MessagingException，由调用方转成提示。
     */
    public void markSeen(MailConfig config, int messageNumber, boolean seen) throws MessagingException {
        try (Connection connection = open(config, Folder.READ_WRITE)) {
            Message message = requireMessage(connection.folder, messageNumber);
            message.setFlag(Flags.Flag.SEEN, seen);
        }
    }

    /** 连接测试：能成功打开 INBOX 即视为可用 */
    public void testConnection(MailConfig config) throws MessagingException {
        try (Connection connection = open(config, Folder.READ_ONLY)) {
            // 打开成功即通过，无需读取邮件
            log.debug("IMAP 连接测试成功 host={}, port={}, ssl={}", config.host(), config.port(), config.ssl());
        }
    }

    // ==================== UID 增量同步（独立邮件同步模块专用） ====================

    /**
     * 读取服务端 INBOX 的 UIDVALIDITY。
     * <p>
     * UIDVALIDITY 是"某次 UID 编号规则"的版本号；服务端重建邮箱后该值会变化，
     * 此时历史 UID 全部失效，本地镜像必须清空后从 UID 1 重扫。
     */
    public long uidValidity(MailConfig config) throws MessagingException {
        try (Connection connection = open(config, Folder.READ_ONLY)) {
            UIDFolder uidFolder = requireUidFolder(connection.folder);
            return uidFolder.getUIDValidity();
        }
    }

    /**
     * 拉取 UID 大于等于 {@code fromUid} 的邮件（最多 {@code limit} 封），按 UID 升序返回。
     * <p>
     * 以 READ_ONLY 打开 INBOX，因此读取正文不会把服务端邮件标记为已读。
     * 调用方（{@code MailSyncService}）通过 {@code limit} 分批推进，避免一次性拉全量。
     *
     * @param fromUid 起始 UID（含）；增量同步传 lastUid+1，全量重扫传 1
     * @param limit   本批最多返回条数
     */
    public List<SyncedMail> fetchSince(MailConfig config, long fromUid, int limit)
            throws MessagingException, IOException {
        try (Connection connection = open(config, Folder.READ_ONLY)) {
            UIDFolder uidFolder = requireUidFolder(connection.folder);
            Message[] messages = uidFolder.getMessagesByUID(Math.max(fromUid, 1), UIDFolder.LASTUID);
            List<SyncedMail> result = new ArrayList<>();
            for (Message message : messages) {
                if (result.size() >= limit) {
                    break;
                }
                long uid = uidFolder.getUID(message);
                if (uid <= 0) {
                    // 已被服务端删除或获取不到 UID，跳过
                    continue;
                }
                result.add(toSyncedMail(message, uid));
            }
            return result;
        }
    }

    private UIDFolder requireUidFolder(Folder folder) throws MessagingException {
        if (!(folder instanceof UIDFolder uidFolder)) {
            throw new MessagingException("当前邮件服务器不支持 IMAP UID，无法进行增量同步");
        }
        return uidFolder;
    }

    /** 把 jakarta.mail Message 转成同步快照（正文按需截断，摘要取正文前 200 字符） */
    private SyncedMail toSyncedMail(Message message, long uid) throws MessagingException, IOException {
        String body = truncate(extractText(message));
        List<String> attachments = new ArrayList<>();
        collectAttachments(message, attachments);
        Date sent = message.getSentDate() != null ? message.getSentDate() : message.getReceivedDate();
        return new SyncedMail(
                uid,
                safeSubject(message),
                firstPersonal(message.getFrom()),
                firstAddress(message.getFrom()),
                joinAddresses(message.getRecipients(Message.RecipientType.TO)),
                toLocalDateTime(sent),
                buildSnippet(body),
                body,
                !attachments.isEmpty(),
                joinAttachmentNames(attachments),
                message.getSize(),
                message.isSet(Flags.Flag.SEEN));
    }

    /** 附件名拼接：逗号分隔并截断到 1024 字符（与 mail_message.attachment_names 列宽一致） */
    private String joinAttachmentNames(List<String> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return null;
        }
        String joined = String.join(", ", attachments);
        return joined.length() <= 1024 ? joined : joined.substring(0, 1024);
    }

    /** 正文摘要：折叠空白后截取前 200 字符，用于本地列表预览与模糊搜索 */
    private String buildSnippet(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String flat = body.replaceAll("\\s+", " ").trim();
        return flat.length() <= MAX_SNIPPET_CHARS ? flat : flat.substring(0, MAX_SNIPPET_CHARS);
    }

    /** Date -> LocalDateTime（系统时区），null 安全 */
    private LocalDateTime toLocalDateTime(Date date) {
        return date == null ? null : LocalDateTime.ofInstant(date.toInstant(), ZoneId.systemDefault());
    }

    // ==================== 连接管理 ====================

    private Connection open(MailConfig config, int mode) throws MessagingException {
        String protocol = config.ssl() ? "imaps" : "imap";
        String prefix = "mail." + protocol + ".";

        Properties props = new Properties();
        props.put("mail.store.protocol", protocol);
        props.put(prefix + "host", config.host());
        props.put(prefix + "port", String.valueOf(config.port()));
        props.put(prefix + "connectiontimeout", String.valueOf(NETWORK_TIMEOUT_MS));
        props.put(prefix + "timeout", String.valueOf(NETWORK_TIMEOUT_MS));
        props.put(prefix + "writetimeout", String.valueOf(NETWORK_TIMEOUT_MS));
        if (config.ssl()) {
            props.put(prefix + "ssl.enable", "true");
        }

        Session session = Session.getInstance(props);
        Store store = session.getStore(protocol);
        try {
            store.connect(config.host(), config.port(), config.username(), config.password());
            sendClientId(store, config.host());
            Folder folder = store.getFolder("INBOX");
            folder.open(mode);
            return new Connection(store, folder);
        } catch (MessagingException e) {
            closeQuietly(store);
            throw e;
        }
    }

    /**
     * 网易邮箱（163/126/yeah.net/188.com）要求客户端在登录后发送 IMAP ID 命令，
     * 否则打开邮箱时会返回 "Unsafe Login"。
     * <p>
     * Angus Mail 的 IMAPStore 提供 id(Map) 方法；这里通过反射调用，避免绑定具体实现类。
     * 非网易邮箱直接跳过。
     */
    private void sendClientId(Store store, String host) {
        if (!isNetEaseHost(host)) {
            return;
        }
        try {
            Method idMethod = store.getClass().getMethod("id", Map.class);
            Map<String, String> params = new HashMap<>();
            params.put("name", "AndaRecruitAssistant");
            params.put("version", "1.0.0");
            params.put("vendor", "Anda");
            params.put("support-email", "hr@anda-smart.com");
            idMethod.invoke(store, params);
            log.debug("已发送 IMAP ID 客户端标识 host={}", host);
        } catch (NoSuchMethodException e) {
            log.warn("当前 IMAP 客户端不支持 ID 命令 host={}", host);
        } catch (Exception e) {
            log.warn("发送 IMAP ID 失败 host={}: {}", host, e.getMessage());
        }
    }

    private boolean isNetEaseHost(String host) {
        String h = host == null ? "" : host.toLowerCase(Locale.ROOT);
        return h.endsWith("163.com") || h.endsWith("126.com")
                || h.endsWith("yeah.net") || h.endsWith("188.com");
    }

    private static void closeQuietly(Store store) {
        try {
            if (store != null && store.isConnected()) {
                store.close();
            }
        } catch (Exception e) {
            log.debug("关闭 IMAP Store 失败: {}", e.getMessage());
        }
    }

    /** Store + Folder 的组合，close 时按"先 Folder 后 Store"顺序释放 */
    private static final class Connection implements AutoCloseable {

        private final Store store;
        private final Folder folder;

        private Connection(Store store, Folder folder) {
            this.store = store;
            this.folder = folder;
        }

        @Override
        public void close() {
            try {
                if (folder != null && folder.isOpen()) {
                    folder.close(false);
                }
            } catch (Exception e) {
                log.debug("关闭 IMAP Folder 失败: {}", e.getMessage());
            }
            closeQuietly(store);
        }
    }

    // ==================== 搜索 ====================

    private Message[] searchMessages(Folder folder, String keyword, String from,
                                     LocalDate start, LocalDate end) throws MessagingException {
        List<SearchTerm> terms = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            // 关键词同时匹配主题与正文，任意命中即可（IMAP 服务端 SEARCH）
            terms.add(new OrTerm(new SubjectTerm(kw), new BodyTerm(kw)));
        }
        if (from != null && !from.isBlank()) {
            terms.add(new FromStringTerm(from.trim()));
        }
        if (start != null) {
            terms.add(new ReceivedDateTerm(ComparisonTerm.GE, toStartOfDay(start)));
        }
        if (end != null) {
            terms.add(new ReceivedDateTerm(ComparisonTerm.LE, toEndOfDay(end)));
        }
        if (terms.isEmpty()) {
            return folder.getMessages();
        }
        SearchTerm combined = terms.size() == 1 ? terms.get(0) : new AndTerm(terms.toArray(new SearchTerm[0]));
        return folder.search(combined);
    }

    private Date toStartOfDay(LocalDate date) {
        return Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    private Date toEndOfDay(LocalDate date) {
        // 结束日期含当天：取次日 00:00 减 1ms
        return Date.from(date.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().minusMillis(1));
    }

    // ==================== 邮件解析 ====================

    private Message requireMessage(Folder folder, int messageNumber) throws MessagingException {
        int count = folder.getMessageCount();
        if (messageNumber < 1 || messageNumber > count) {
            throw new MessagingException("邮件序号超出范围：当前收件箱共 " + count + " 封，序号应为 1-" + count);
        }
        return folder.getMessage(messageNumber);
    }

    private MailSummary toSummary(Message message) throws MessagingException {
        return new MailSummary(
                message.getMessageNumber(),
                safeSubject(message),
                firstDisplayAddress(message.getFrom()),
                firstAddress(message.getFrom()),
                formatDate(message.getSentDate() != null ? message.getSentDate() : message.getReceivedDate()),
                message.isSet(Flags.Flag.SEEN),
                message.getSize());
    }

    private String safeSubject(Message message) {
        try {
            String subject = message.getSubject();
            return subject == null ? "" : subject;
        } catch (MessagingException e) {
            log.debug("读取邮件主题失败: {}", e.getMessage());
            return "";
        }
    }

    private String firstDisplayAddress(Address[] addresses) {
        if (addresses == null || addresses.length == 0) return "";
        Address first = addresses[0];
        if (first instanceof InternetAddress internetAddress) {
            String personal = internetAddress.getPersonal();
            if (personal != null && !personal.isBlank()) {
                return decodeText(personal) + " <" + internetAddress.getAddress() + ">";
            }
            return internetAddress.getAddress();
        }
        return first.toString();
    }

    private String firstAddress(Address[] addresses) {
        if (addresses == null || addresses.length == 0) return "";
        Address first = addresses[0];
        return first instanceof InternetAddress internetAddress ? internetAddress.getAddress() : first.toString();
    }

    /** 发件人显示名：有 personal 取 personal，否则退回邮件地址 */
    private String firstPersonal(Address[] addresses) {
        if (addresses == null || addresses.length == 0) return "";
        Address first = addresses[0];
        if (first instanceof InternetAddress internetAddress) {
            String personal = internetAddress.getPersonal();
            if (personal != null && !personal.isBlank()) {
                return decodeText(personal);
            }
            return internetAddress.getAddress();
        }
        return first.toString();
    }

    private String joinAddresses(Address[] addresses) {
        if (addresses == null || addresses.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (Address address : addresses) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(address instanceof InternetAddress internetAddress
                    ? internetAddress.getAddress() : address.toString());
        }
        return sb.toString();
    }

    /**
     * 递归提取正文文本：
     * 优先 text/plain；没有纯文本时取 text/html 并做简单去标签；跳过附件。
     */
    private String extractText(Part part) throws MessagingException, IOException {
        if (isAttachment(part)) {
            return "";
        }
        if (part.isMimeType("text/plain")) {
            Object content = part.getContent();
            return content == null ? "" : content.toString();
        }
        if (part.isMimeType("text/html")) {
            Object content = part.getContent();
            return content == null ? "" : htmlToText(content.toString());
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bodyPart = multipart.getBodyPart(i);
                String text = extractText(bodyPart);
                if (text != null && !text.isBlank()) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(text);
                }
            }
            return sb.toString();
        }
        if (part.isMimeType("message/rfc822")) {
            Object content = part.getContent();
            return content instanceof Part nested ? extractText(nested) : "";
        }
        return "";
    }

    /** 收集附件文件名（递归遍历 multipart） */
    private void collectAttachments(Part part, List<String> names) throws MessagingException, IOException {
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bodyPart = multipart.getBodyPart(i);
                String fileName = bodyPart.getFileName();
                if (fileName != null && !fileName.isBlank()) {
                    names.add(decodeText(fileName));
                } else {
                    collectAttachments(bodyPart, names);
                }
            }
        } else {
            String fileName = part.getFileName();
            if (fileName != null && !fileName.isBlank()) {
                names.add(decodeText(fileName));
            }
        }
    }

    private boolean isAttachment(Part part) throws MessagingException {
        return Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.getFileName() != null;
    }

    /** HTML 粗略转纯文本（去除 script/style/标签，保留段落换行） */
    private String htmlToText(String html) {
        if (html == null || html.isBlank()) return "";
        String text = html
                .replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p>", "\n")
                .replaceAll("(?i)</div>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
        return text.replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private String truncate(String text) {
        if (text == null) return "";
        if (text.length() <= MAX_BODY_CHARS) return text;
        return text.substring(0, MAX_BODY_CHARS) + "\n...（正文过长，已截断）";
    }

    /** 正文 → 单行摘要：压缩空白并截断到 snippet 列宽 */
    private String toSnippet(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() <= MAX_SNIPPET_CHARS
                ? normalized
                : normalized.substring(0, MAX_SNIPPET_CHARS);
    }

    private String decodeText(String text) {
        try {
            return MimeUtility.decodeText(text);
        } catch (UnsupportedEncodingException e) {
            return text;
        }
    }

    private String formatDate(Date date) {
        if (date == null) return "";
        return DATE_FORMATTER.format(date.toInstant().atZone(ZoneId.systemDefault()));
    }
}
