-- Explicit ownership of settlement and per-shipment logistics; no inferred wallet locks.
ALTER TABLE purchase_orders
  ADD COLUMN settlement_status VARCHAR(32) NOT NULL DEFAULT 'unconfirmed' COMMENT '订单资金状态',
  ADD COLUMN settled_amount DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '已结算金额',
  ADD COLUMN settled_at DATETIME(6) NULL,
  ADD COLUMN receiver_name VARCHAR(100) NULL,
  ADD COLUMN receiver_phone VARCHAR(20) NULL,
  ADD COLUMN delivery_address VARCHAR(700) NULL,
  ADD COLUMN postpaid_card_reserved DECIMAL(12,2) NOT NULL DEFAULT 0;
UPDATE purchase_orders o SET settlement_status = CASE
  WHEN EXISTS(SELECT 1 FROM order_items i WHERE i.order_id=o.id AND i.billing_mode='after_pay') THEN 'postpaid_pending'
  ELSE 'reserved' END
WHERE o.checkout_request_hash IS NOT NULL AND o.reserved_amount IS NOT NULL
  AND o.status IN ('待审核','处理中','待划拨');
ALTER TABLE order_items ADD COLUMN agent_product_id BIGINT NULL;
ALTER TABLE allocation_records
  ADD COLUMN order_item_id BIGINT NULL,
  ADD COLUMN idempotency_key VARCHAR(64) NULL,
  ADD COLUMN request_hash VARCHAR(64) NULL,
  ADD COLUMN delivery_method VARCHAR(20) NULL,
  ADD COLUMN express_company VARCHAR(100) NULL,
  ADD COLUMN tracking_no VARCHAR(100) NULL,
  ADD COLUMN receiver_name VARCHAR(100) NULL,
  ADD COLUMN receiver_phone VARCHAR(20) NULL,
  ADD COLUMN delivery_address VARCHAR(700) NULL,
  ADD UNIQUE KEY uq_delivery_request(order_id,idempotency_key);
