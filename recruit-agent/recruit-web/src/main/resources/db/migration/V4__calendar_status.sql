-- =====================================================================
-- P1 补全：日历双向同步状态
-- =====================================================================
ALTER TABLE t_recruit_invitation
  ADD COLUMN calendar_status VARCHAR(32) NULL COMMENT '外部日历状态：ACTIVE/CANCELLED/DELETED' AFTER calendar_sync_time;
