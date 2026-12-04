CREATE TABLE client_activation_requests (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  card_id BIGINT NOT NULL,
  agent_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'pending',
  requested_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  handled_at DATETIME(6) NULL,
  handled_by BIGINT NULL,
  note VARCHAR(256) NULL,
  KEY ix_activation_request_status (status, requested_at),
  KEY ix_activation_request_card (card_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
