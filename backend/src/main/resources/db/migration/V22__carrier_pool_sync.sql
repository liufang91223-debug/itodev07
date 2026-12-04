ALTER TABLE carrier_traffic_pools
  ADD COLUMN remote_usage_mb DECIMAL(20,2) NULL COMMENT '上游返回的池用量MB，与本地卡片汇总分离',
  ADD COLUMN remote_card_count INT NULL COMMENT '上游返回的入池卡数',
  ADD COLUMN remote_pool_type VARCHAR(100) NULL COMMENT '上游流量池类型',
  ADD COLUMN remote_unlimited SMALLINT NULL COMMENT '上游额度是否无限制',
  ADD COLUMN remote_external_category VARCHAR(64) NULL COMMENT '最近同步的账户外部分类',
  ADD COLUMN remote_synced_at DATETIME(6) NULL COMMENT '最近成功同步时间',
  ADD KEY idx_ctp_account_code (carrier_account_id,pool_code);
