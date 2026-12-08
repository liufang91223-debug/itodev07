ALTER TABLE cards
  ADD COLUMN expire_time_manual BOOLEAN NOT NULL DEFAULT FALSE COMMENT '预付费周期结束时间由人工维护';
