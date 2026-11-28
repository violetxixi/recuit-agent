-- ============================================================================
-- V2: 静态种子数据（幂等：按唯一键查重，已存在则跳过）
-- 注：root 用户和内置模型不在此脚本——它们需要 PasswordEncoder / AesEncryptor 加密，
--     由 UserInitializer / LlmModelInitializer 在应用启动时（Spring 容器就绪后）注入。
-- ============================================================================

-- 预置 4 条模型分类（按 name 唯一键防重复）
INSERT INTO sys_category (id, name, sort, description) VALUES
  (1, '聊天',     1, '对话交互场景'),
  (2, '代码生成', 2, '代码编写、补全、审查'),
  (3, '嵌入向量', 3, '文本向量化、语义检索'),
  (4, '图像生成', 4, 'AI 绘图、图像编辑')
ON DUPLICATE KEY UPDATE name = VALUES(name);
