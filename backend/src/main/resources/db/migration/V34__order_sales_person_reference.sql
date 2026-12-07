-- Preserve legacy agent references without treating their IDs as business-person IDs.
ALTER TABLE purchase_orders
  DROP FOREIGN KEY fk_purchase_orders_sales_person_id,
  DROP INDEX ix_po_sales,
  CHANGE COLUMN sales_person_id legacy_sales_agent_id BIGINT NULL COMMENT '旧版责任销售关联的代理商编号',
  ADD COLUMN sales_person_id BIGINT NULL COMMENT '下单时客户关联的责任销售人员编号' AFTER legacy_sales_agent_id,
  ADD KEY ix_po_legacy_sales_agent (legacy_sales_agent_id),
  ADD CONSTRAINT fk_purchase_orders_legacy_sales_agent
    FOREIGN KEY (legacy_sales_agent_id) REFERENCES agents(id),
  ADD KEY ix_po_sales (sales_person_id),
  ADD CONSTRAINT fk_purchase_orders_business_sales_person
    FOREIGN KEY (sales_person_id) REFERENCES business_persons(id);
