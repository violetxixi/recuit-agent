-- 聊天附件：上传后抽取文本，随聊天消息注入模型上下文
CREATE TABLE IF NOT EXISTS chat_attachment (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    user_id      BIGINT       NOT NULL,
    file_name    VARCHAR(255) NOT NULL,
    file_type    VARCHAR(32)  NOT NULL,
    file_size    BIGINT       NOT NULL DEFAULT 0,
    content_text MEDIUMTEXT   NOT NULL,
    create_time  DATETIME     NOT NULL,
    PRIMARY KEY (id),
    KEY idx_chat_attachment_user (user_id, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '聊天附件';
