-- NULL means an imported order has not yet had its own reservation reconciled.
-- Never infer an order's reservation from the customer's aggregate frozen balance.
ALTER TABLE purchase_orders ADD COLUMN reserved_amount DECIMAL(12,2) NULL;
ALTER TABLE purchase_orders ADD COLUMN checkout_request_hash VARCHAR(64) NULL;
