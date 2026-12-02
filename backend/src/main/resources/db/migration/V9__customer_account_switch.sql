ALTER TABLE agents
    ADD COLUMN account_enabled TINYINT NOT NULL DEFAULT 0 COMMENT '客户登录账号开关：0关闭，1开启',
    ADD COLUMN login_session_version BIGINT NOT NULL DEFAULT 0 COMMENT '客户登录会话版本，关闭账号时递增以永久注销旧会话';

-- 保留已有账号的登录能力；冻结状态仍由原有 status 字段控制。
UPDATE agents SET account_enabled = 1
WHERE NULLIF(TRIM(login_account), '') IS NOT NULL
  AND NULLIF(TRIM(login_password), '') IS NOT NULL;
