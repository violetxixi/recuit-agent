-- ============================================================================
-- V10: 招聘 JD 管理 + 简历解析 + 简历-岗位匹配
-- 1) job_description：用户上传/录入的招聘 JD
-- 2) resume：上传的简历文件与规则解析后的结构化字段
-- 3) match_result：简历与 JD 的匹配结果（resume_id + jd_id 唯一，重复匹配即覆盖）
-- 4) match_weight：每个用户可自定义的五维权重
-- 所有表均以 user_id 作为数据隔离维度，ROOT 也不可跨用户访问
-- ============================================================================

CREATE TABLE IF NOT EXISTS job_description (
  id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id          BIGINT       NOT NULL COMMENT '创建人（数据隔离维度）',
  title            VARCHAR(128) NOT NULL COMMENT '岗位名称',
  department       VARCHAR(128) NULL COMMENT '所属部门',
  salary_range     VARCHAR(64)  NULL COMMENT '薪资范围，如 20-30K',
  responsibilities TEXT         NULL COMMENT '岗位职责',
  requirements     TEXT         NULL COMMENT '任职要求',
  keywords         VARCHAR(1000) NULL COMMENT '技能/关键词（逗号分隔，供搜索）',
  raw_content      LONGTEXT     NULL COMMENT '原始 JD 全文（文件上传或粘贴的原始内容）',
  source_type      VARCHAR(16)  NOT NULL DEFAULT 'TEXT' COMMENT '录入方式：TEXT/FILE',
  create_time      DATETIME     NOT NULL,
  update_time      DATETIME     NOT NULL,
  PRIMARY KEY (id),
  KEY idx_jd_owner (user_id, update_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '招聘岗位 JD';

CREATE TABLE IF NOT EXISTS resume (
  id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id          BIGINT       NOT NULL COMMENT '上传人（数据隔离维度）',
  file_name        VARCHAR(255) NOT NULL COMMENT '原始文件名',
  file_path        VARCHAR(512) NULL COMMENT '落盘相对路径（uploads/resume/...）',
  file_type        VARCHAR(16)  NULL COMMENT '扩展名：pdf/doc/docx/jpg/jpeg/png',
  file_size        BIGINT       NOT NULL DEFAULT 0 COMMENT '文件大小（字节）',
  parse_status     VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PARSING/SUCCESS/FAILED',
  parse_error      VARCHAR(512) NULL COMMENT '解析失败原因',
  raw_text         LONGTEXT     NULL COMMENT '抽取/识别出的简历全文',
  name             VARCHAR(64)  NULL COMMENT '姓名',
  phone            VARCHAR(32)  NULL COMMENT '手机号',
  email            VARCHAR(128) NULL COMMENT '邮箱',
  work_years       DECIMAL(4,1) NULL COMMENT '工作年限（年）',
  education        VARCHAR(32)  NULL COMMENT '最高学历：博士/硕士/本科/大专/高中等',
  school           VARCHAR(128) NULL COMMENT '毕业院校',
  major            VARCHAR(128) NULL COMMENT '专业',
  work_experience  TEXT         NULL COMMENT '工作经历原文',
  skills           VARCHAR(1000) NULL COMMENT '技能标签（逗号分隔）',
  create_time      DATETIME     NOT NULL,
  update_time      DATETIME     NOT NULL,
  PRIMARY KEY (id),
  KEY idx_resume_owner (user_id, create_time),
  KEY idx_resume_name (user_id, name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '候选人简历与解析结果';

CREATE TABLE IF NOT EXISTS match_result (
  id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id           BIGINT       NOT NULL COMMENT '所属用户（数据隔离维度）',
  resume_id         BIGINT       NOT NULL COMMENT '简历 id',
  jd_id             BIGINT       NOT NULL COMMENT '岗位 JD id',
  total_score       DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT '加权总分 0-100',
  education_score   DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT '学历匹配度',
  experience_score  DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT '工作经验匹配度',
  skill_score       DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT '核心技能匹配度',
  duty_score        DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT '岗位职责契合度',
  requirement_score DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT '任职要求满足度',
  matched_points    TEXT         NULL COMMENT '匹配点（每行一条）',
  unmatched_points  TEXT         NULL COMMENT '不匹配点（每行一条）',
  summary           TEXT         NULL COMMENT '匹配度说明',
  create_time       DATETIME     NOT NULL,
  update_time       DATETIME     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_match_resume_jd (resume_id, jd_id),
  KEY idx_match_owner (user_id, jd_id, total_score)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '简历-岗位匹配结果';

CREATE TABLE IF NOT EXISTS match_weight (
  id                 BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id            BIGINT   NOT NULL COMMENT '所属用户（每人一份配置）',
  education_weight   INT      NOT NULL DEFAULT 15 COMMENT '学历权重',
  experience_weight  INT      NOT NULL DEFAULT 20 COMMENT '工作经验权重',
  skill_weight       INT      NOT NULL DEFAULT 35 COMMENT '核心技能权重',
  duty_weight        INT      NOT NULL DEFAULT 15 COMMENT '岗位职责权重',
  requirement_weight INT      NOT NULL DEFAULT 15 COMMENT '任职要求权重',
  create_time        DATETIME NOT NULL,
  update_time        DATETIME NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_weight_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户自定义匹配权重';
