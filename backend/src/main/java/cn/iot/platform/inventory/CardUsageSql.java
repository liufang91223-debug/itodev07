package cn.iot.platform.inventory;

/** Shared customer monthly capacity, including the delivered capacity and completed top-ups. */
final class CardUsageSql {
  private CardUsageSql() {}

  static final String TOPUP =
      "COALESCE((SELECT SUM(ti.capacity*ti.count) FROM topup_order_items ti JOIN topup_orders t ON"
          + " t.id=ti.topup_order_id WHERE (ti.card_id=c.id OR ti.iccid=c.iccid) AND"
          + " t.status='completed' AND DATE_FORMAT(t.completed_at,'%Y-%m')=:topupMonth),CASE WHEN"
          + " c.topup_month=:topupMonth THEN COALESCE(c.month_topup_mb,0) ELSE 0 END)";

  static final String PURCHASE_JOIN =
      " LEFT JOIN order_items purchased ON"
          + " purchased.id=(SELECT MIN(oi.id) FROM allocation_details d JOIN allocation_records"
          + " ar ON ar.id=d.allocation_id JOIN order_items oi ON oi.order_id=ar.order_id WHERE"
          + " d.iccid=c.iccid AND d.status='成功' AND"
          + " oi.base_product_id=COALESCE(sc.base_product_id,c.base_product_id)) ";

  static String total(String productAlias) {
    return "(COALESCE(purchased.capacity," + productAlias + ".package_capacity,c.package_capacity,0)*CASE"
        + " UPPER(TRIM(COALESCE(" + productAlias + ".capacity_unit,c.capacity_unit,'MB'))) WHEN 'GB' THEN 1024 WHEN 'TB'"
        + " THEN 1048576 WHEN 'KB' THEN 0.0009765625 ELSE 1 END + " + TOPUP + ")";
  }
}
