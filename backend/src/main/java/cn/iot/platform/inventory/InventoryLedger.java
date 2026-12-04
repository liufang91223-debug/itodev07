package cn.iot.platform.inventory;

/** Shared definitions for current platform stock and its receipt/delivery history. */
final class InventoryLedger {
  private InventoryLedger() {}

  static final String AVAILABLE =
      "i.status='在库' AND c.agent_id IS NULL AND c.current_holder_agent_id IS NULL AND NOT EXISTS"
          + " (SELECT 1 FROM agent_sim_cards owned WHERE owned.sim_inventory_id=i.id) AND NOT"
          + " EXISTS (SELECT 1 FROM allocation_details shipped WHERE shipped.sim_inventory_id=i.id"
          + " AND shipped.status='成功')";

  static final String DELIVERY_JOINS =
      " LEFT JOIN allocation_details shipped ON shipped.id=(SELECT MAX(d.id) FROM"
          + " allocation_details d WHERE d.sim_inventory_id=i.id AND d.status='成功') LEFT JOIN"
          + " allocation_records shipment ON shipment.id=shipped.allocation_id LEFT JOIN"
          + " purchase_orders delivery_order ON delivery_order.id=shipment.order_id LEFT JOIN"
          + " agents recipient ON recipient.id=shipped.agent_id ";

  static final String DELIVERY_COLUMNS =
      "shipment.batch_no outbound_batch_no,delivery_order.order_no,recipient.name"
          + " customer_name,shipment.created_at"
          + " outbound_time,shipment.delivery_method,shipment.express_company,shipment.tracking_no";

  static final String BATCH_COUNTS =
      "(SELECT COUNT(*) FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id WHERE"
          + " i.batch_id=b.id AND c.deleted_at IS NULL AND "
          + AVAILABLE
          + ") in_stock_count,(SELECT COUNT(*) FROM sim_card_inventories i WHERE i.batch_id=b.id"
          + " AND EXISTS (SELECT 1 FROM allocation_details d WHERE d.sim_inventory_id=i.id AND"
          + " d.status='成功')) outbound_count";
}
