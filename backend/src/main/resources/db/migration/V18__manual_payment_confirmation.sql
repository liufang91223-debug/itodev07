-- Payment confirmation is independent from order progress; no new wallet locks or deductions.
ALTER TABLE purchase_orders
 ADD COLUMN payment_status VARCHAR(16) NOT NULL DEFAULT 'unpaid',
 ADD COLUMN payment_note VARCHAR(500) NULL,
 ADD COLUMN payment_confirmed_by VARCHAR(200) NULL,
 ADD COLUMN payment_confirmed_at DATETIME(6) NULL;
ALTER TABLE recharge_orders
 ADD COLUMN payment_status VARCHAR(16) NOT NULL DEFAULT 'unpaid',
 ADD COLUMN payment_note VARCHAR(500) NULL,
 ADD COLUMN payment_confirmed_by VARCHAR(200) NULL,
 ADD COLUMN payment_confirmed_at DATETIME(6) NULL;
ALTER TABLE monthly_bills
 ADD COLUMN payment_note VARCHAR(500) NULL,
 ADD COLUMN payment_confirmed_by VARCHAR(200) NULL,
 ADD COLUMN payment_confirmed_at DATETIME(6) NULL;
CREATE TABLE payment_confirmations (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 target_type VARCHAR(40) NOT NULL,
 target_id BIGINT NOT NULL,
 amount DECIMAL(12,2) NOT NULL,
 payment_status VARCHAR(16) NOT NULL,
 payment_note VARCHAR(500) NULL,
 actor_id BIGINT NOT NULL,
 actor_type VARCHAR(20) NOT NULL,
 actor_name VARCHAR(200) NOT NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 KEY idx_payment_target (target_type,target_id,id)
);
CREATE TABLE credit_repayments (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 agent_id BIGINT NOT NULL,
 amount DECIMAL(12,2) NOT NULL,
 request_key VARCHAR(64) NULL,
 request_status VARCHAR(16) NOT NULL,
 request_note VARCHAR(500) NULL,
 payment_status VARCHAR(16) NOT NULL DEFAULT 'unpaid',
 payment_note VARCHAR(500) NULL,
 payment_confirmed_by VARCHAR(200) NULL,
 payment_confirmed_at DATETIME(6) NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE KEY uq_repayment_request (agent_id,request_key)
);
-- Preserve actual historical settlement, without inferring payment from an order's delivery status.
UPDATE purchase_orders p SET payment_status='paid',payment_note='历史系统结算',payment_confirmed_at=p.settled_at
 WHERE p.settlement_status='settled' OR EXISTS
 (SELECT 1 FROM monthly_bills b WHERE b.purchase_order_id=p.id AND b.bill_type='prepaid' AND b.payment_status='已支付');
UPDATE recharge_orders SET payment_status='paid',payment_note='历史充值审批入账',payment_confirmed_at=approved_at WHERE status='approved';
-- Snapshot every identifiable old order reservation before retiring it. Unknown or inconsistent
-- aggregate locks are retained for reconciliation, and never block further order processing.
CREATE TABLE legacy_payment_reservations (
 order_id BIGINT NOT NULL PRIMARY KEY,
 agent_id BIGINT NOT NULL,
 reserved_amount DECIMAL(12,2) NULL,
 postpaid_card_reserved DECIMAL(12,2) NOT NULL,
 wallet_frozen_before DECIMAL(12,2) NULL,
 released_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
INSERT INTO legacy_payment_reservations (order_id,agent_id,reserved_amount,postpaid_card_reserved,wallet_frozen_before)
 SELECT p.id,p.agent_id,p.reserved_amount,p.postpaid_card_reserved,w.frozen_amount FROM purchase_orders p
 LEFT JOIN wallets w ON w.agent_id=p.agent_id
 WHERE p.reserved_amount IS NULL OR p.reserved_amount>0 OR p.postpaid_card_reserved>0;
UPDATE legacy_payment_reservations l JOIN (
 SELECT agent_id,SUM(COALESCE(reserved_amount,0)+postpaid_card_reserved) owned,MAX(wallet_frozen_before) frozen
 FROM (SELECT * FROM legacy_payment_reservations) snapshot GROUP BY agent_id
) sums ON sums.agent_id=l.agent_id
 SET l.released_amount=COALESCE(l.reserved_amount,0)+l.postpaid_card_reserved
 WHERE sums.owned<=sums.frozen;
INSERT INTO wallet_logs (wallet_id,amount,balance_before,balance_after,log_type,ref_id,remark)
 SELECT w.id,l.released_amount,w.balance,w.balance,'order_unlock',l.order_id,'切换人工支付确认，释放历史订单冻结（保留迁移快照）'
 FROM legacy_payment_reservations l JOIN wallets w ON w.agent_id=l.agent_id WHERE l.released_amount>0;
UPDATE wallets w JOIN (
 SELECT agent_id,SUM(released_amount) released FROM legacy_payment_reservations GROUP BY agent_id
) l ON l.agent_id=w.agent_id SET w.frozen_amount=w.frozen_amount-l.released,w.updated_at=NOW(6) WHERE l.released>0;
UPDATE purchase_orders SET reserved_amount=0,postpaid_card_reserved=0,auto_deduct=0,
 settlement_status=CASE WHEN settlement_status IN ('unconfirmed','released','settled','postpaid_card_settled') THEN settlement_status ELSE 'manual' END;
UPDATE monthly_bills SET auto_deduct=0;
