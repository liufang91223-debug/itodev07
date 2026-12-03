ALTER TABLE purchase_orders
  ADD COLUMN logistics_remarks VARCHAR(500) NULL COMMENT '订单默认物流备注（与订单备注分别维护）';
