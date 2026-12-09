CREATE TABLE yiran_cm_lifecycle_notifications (
  app_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  transaction_id VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  iccid VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  from_status CHAR(2) NOT NULL,
  to_status CHAR(2) NOT NULL,
  event_time DATETIME(6) NULL,
  received_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  account_id BIGINT NULL,
  processing_status VARCHAR(24) NOT NULL DEFAULT 'pending',
  payload JSON NOT NULL,
  PRIMARY KEY (app_id, transaction_id),
  KEY idx_yiran_lifecycle_card (iccid, received_at)
) ENGINE=InnoDB;

ALTER TABLE cards ADD COLUMN yiran_cm_callback_applied_at DATETIME(6) NULL;
