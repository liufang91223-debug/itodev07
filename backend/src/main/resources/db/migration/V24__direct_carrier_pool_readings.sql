ALTER TABLE carrier_traffic_pools
  MODIFY capacity DECIMAL(12,2) NULL COMMENT '运营商额度或人工维护额度；未提供时为空',
  ADD remote_remaining_mb DECIMAL(20,2) NULL COMMENT '运营商返回的剩余量MB',
  ADD remote_monthly_usage_mb DECIMAL(20,2) NULL COMMENT '运营商返回的当月累计量MB',
  ADD remote_tariff_name VARCHAR(200) NULL,
  ADD remote_protocol VARCHAR(32) NULL,
  ADD remote_sync_state VARCHAR(16) NULL COMMENT 'complete/missing/partial',
  ADD remote_sync_error VARCHAR(1000) NULL,
  ADD remote_attempted_at DATETIME(6) NULL COMMENT '最近一次读数同步时间（含缺数及部分失败）';
