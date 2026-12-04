-- Purchase-order payment submissions are separate from receipt/bill confirmations.
CREATE TABLE purchase_payment_installments (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  amount DECIMAL(12,2) NOT NULL,
  status VARCHAR(16) NOT NULL,
  request_key VARCHAR(64) NULL,
  note VARCHAR(500) NULL,
  submitted_by BIGINT NOT NULL,
  submitted_by_type VARCHAR(20) NOT NULL,
  submitted_by_name VARCHAR(200) NOT NULL,
  confirmed_by BIGINT NULL,
  confirmed_by_name VARCHAR(200) NULL,
  confirmed_at DATETIME(6) NULL,
  rejection_reason VARCHAR(500) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE KEY uq_purchase_payment_request (order_id, request_key),
  KEY ix_purchase_payment_status (order_id, status, id),
  CONSTRAINT fk_purchase_payment_order FOREIGN KEY (order_id) REFERENCES purchase_orders(id),
  CONSTRAINT ck_purchase_payment_amount CHECK (amount > 0),
  CONSTRAINT ck_purchase_payment_status CHECK (status IN ('pending', 'confirmed', 'rejected'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

ALTER TABLE purchase_orders
  ADD COLUMN payment_due_date DATE NULL,
  ADD COLUMN payment_deferred_days INT NULL;
