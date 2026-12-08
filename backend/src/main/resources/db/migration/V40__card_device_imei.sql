ALTER TABLE cards
  ADD COLUMN device_imei VARCHAR(40) NULL COMMENT '上游最近一次有效的设备IMEI号';
