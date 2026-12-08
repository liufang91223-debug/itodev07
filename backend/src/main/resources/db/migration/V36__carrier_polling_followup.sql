ALTER TABLE cards
  ADD COLUMN carrier_status_missing_hits INT NOT NULL DEFAULT 0,
  ADD COLUMN carrier_group_checked_at DATETIME(6) NULL;

CREATE TABLE card_cancel_requests (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  card_id BIGINT NOT NULL,
  precancel_started_at DATETIME(6) NOT NULL,
  status VARCHAR(12) NOT NULL DEFAULT 'pending',
  processed_by BIGINT NULL,
  processed_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE KEY uq_cancel_episode (card_id,precancel_started_at),
  KEY idx_cancel_status (status,id)
);

CREATE TABLE admin_notification_reads (
  notification_id BIGINT NOT NULL,
  admin_id BIGINT NOT NULL,
  PRIMARY KEY (notification_id,admin_id)
);
