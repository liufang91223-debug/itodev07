-- Existing account-specific products become visible through their account binding.
INSERT INTO carrier_account_product_bindings (carrier_account_id,carrier_product_id,status)
SELECT p.carrier_account_id,p.id,p.status FROM carrier_products p
WHERE p.carrier_account_id IS NOT NULL AND NOT EXISTS (
  SELECT 1 FROM carrier_account_product_bindings b WHERE b.carrier_account_id=p.carrier_account_id AND b.carrier_product_id=p.id
);
UPDATE carrier_account_product_bindings b JOIN carrier_products p ON p.id=b.carrier_product_id
SET b.status=0 WHERE p.carrier_account_id=b.carrier_account_id AND p.status=0;
UPDATE carrier_products SET status=1 WHERE carrier_account_id IS NOT NULL;
UPDATE carrier_product_tiers t JOIN carrier_products p ON p.id=t.carrier_product_id
JOIN carrier_account_product_bindings b ON b.carrier_product_id=p.id AND b.carrier_account_id=p.carrier_account_id
SET t.binding_id=b.id,t.carrier_product_id=NULL WHERE t.binding_id IS NULL;

ALTER TABLE inventory_batches
  ADD COLUMN tier_period_count_snapshot BIGINT NULL,
  ADD COLUMN tier_price_snapshot DECIMAL(12,2) NULL,
  ADD COLUMN tier_overspeed_fee_snapshot DECIMAL(12,2) NULL,
  ADD COLUMN tier_overspeed_unit_snapshot VARCHAR(50) NULL,
  ADD COLUMN tier_function_fee_snapshot DECIMAL(12,2) NULL;
UPDATE inventory_batches i JOIN carrier_product_tiers t ON t.id=i.carrier_product_tier_id
SET i.tier_period_count_snapshot=t.period_count,
    i.tier_price_snapshot=t.price,
    i.tier_overspeed_fee_snapshot=t.overspeed_fee,
    i.tier_overspeed_unit_snapshot=t.overspeed_unit,
    i.tier_function_fee_snapshot=t.function_fee;

ALTER TABLE sim_card_inventories
  ADD COLUMN tier_period_count_snapshot BIGINT NULL,
  ADD COLUMN tier_price_snapshot DECIMAL(12,2) NULL,
  ADD COLUMN tier_overspeed_fee_snapshot DECIMAL(12,2) NULL,
  ADD COLUMN tier_overspeed_unit_snapshot VARCHAR(50) NULL,
  ADD COLUMN tier_function_fee_snapshot DECIMAL(12,2) NULL;
UPDATE sim_card_inventories i JOIN carrier_product_tiers t ON t.id=i.carrier_product_tier_id
SET i.tier_period_count_snapshot=t.period_count,
    i.tier_price_snapshot=t.price,
    i.tier_overspeed_fee_snapshot=t.overspeed_fee,
    i.tier_overspeed_unit_snapshot=t.overspeed_unit,
    i.tier_function_fee_snapshot=t.function_fee;
