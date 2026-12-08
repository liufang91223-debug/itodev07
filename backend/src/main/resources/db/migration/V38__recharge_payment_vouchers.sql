ALTER TABLE recharge_orders
  ADD COLUMN registration_note VARCHAR(500) NULL COMMENT '客户登记付款备注';

CREATE TABLE recharge_payment_vouchers (
  recharge_order_id BIGINT NOT NULL,
  file_name VARCHAR(255) NOT NULL,
  content_type VARCHAR(40) NOT NULL,
  file_content MEDIUMBLOB NOT NULL,
  PRIMARY KEY (recharge_order_id),
  CONSTRAINT fk_recharge_payment_voucher_order
    FOREIGN KEY (recharge_order_id) REFERENCES recharge_orders (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
