ALTER TABLE purchase_orders MODIFY COLUMN payment_status VARCHAR(16) NULL DEFAULT 'unpaid';
ALTER TABLE purchase_payment_installments ADD COLUMN previous_status VARCHAR(16) NULL;
ALTER TABLE recharge_orders ADD COLUMN purchase_order_id BIGINT NULL,
 ADD KEY ix_recharge_purchase_order (purchase_order_id),
 ADD CONSTRAINT fk_recharge_purchase_order FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders(id);
CREATE TABLE purchase_payment_refunds (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 order_id BIGINT NOT NULL,
 amount DECIMAL(12,2) NOT NULL,
 reason VARCHAR(100) NOT NULL,
 actor_id BIGINT NOT NULL,
 actor_name VARCHAR(200) NOT NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 KEY ix_refund_order (order_id,id),
 CONSTRAINT fk_refund_order FOREIGN KEY (order_id) REFERENCES purchase_orders(id),
 CONSTRAINT ck_refund_amount CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
-- The former system only tracked whole-order confirmation, not actual installments.
INSERT INTO purchase_payment_installments
 (order_id,amount,status,note,submitted_by,submitted_by_type,submitted_by_name,confirmed_by_name,confirmed_at)
 SELECT id,total_amount,'confirmed','历史已支付状态迁移，金额按订单总额记入',0,'migration','历史迁移',payment_confirmed_by,payment_confirmed_at
 FROM purchase_orders WHERE payment_status='paid' AND total_amount>0;
