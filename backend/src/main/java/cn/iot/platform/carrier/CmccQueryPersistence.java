package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** No database transaction is held while waiting for an external carrier request. */
@Service
public class CmccQueryPersistence {
  private final Db db;
  private final Audit audit;
  public CmccQueryPersistence(Db db, Audit audit) { this.db = db; this.audit = audit; }
  @Transactional
  public boolean apply(Actor actor, long id, String iccid, String query,
                       Map<String, Object> reading, boolean syncRequested) {
    boolean synced = syncRequested && !reading.isEmpty() && sync(id, iccid, reading,query.equals("fill_info"));
    if (synced) {
      var fields = new ArrayList<String>();
      if (reading.get("carrier_card_status") != null) fields.add("i.carrier_status=c.carrier_card_status");
      if (reading.get("activate_time") != null) fields.add("i.activation_time=c.activate_time");
      fields.add("i.data_update_time=NOW(6)"); fields.add("i.updated_at=NOW(6)");
      db.update("UPDATE sim_card_inventories i JOIN cards c ON c.id=i.card_id SET " + String.join(",", fields)
          + " WHERE i.carrier_account_id=:account AND c.iccid=:iccid AND c.deleted_at IS NULL", Map.of("account", id, "iccid", iccid));
    }
    audit.record(actor, "cmcc_query_" + query, "carrier_accounts", id);
    return synced;
  }

  private boolean sync(long account, String iccid, Map<String, Object> reading,boolean fillOnly) {
    // Only write cards that belong to this account; never infer ownership from ICCID alone.
    var data = new LinkedHashMap<String, Object>();
    for (String field : List.of("msisdn", "imsi", "device_imei", "open_date", "activate_time", "group_name", "apn_info", "pcc_code", "communication_status", "carrier_frozen_status", "carrier_frozen_reason", "carrier_frozen_at", "carrier_package_code", "carrier_package_name", "carrier_expire_time"))
      if (reading.get(field) != null) data.put(field, reading.get(field));
    if (reading.containsKey("carrier_card_status")) data.put("carrier_card_status", reading.get("carrier_card_status"));
    if (reading.get("carrier_status_changed_at") != null) data.put("carrier_status_changed_at", reading.get("carrier_status_changed_at"));
    if (reading.containsKey("flow_used")) {
      data.put("flow_used", reading.get("flow_used"));
      data.put("customer_flow_used", reading.get("flow_used"));
    }
    if (data.isEmpty()) return false;
    var args = new HashMap<String, Object>(data);
    args.put("account", account); args.put("iccid", iccid);
    String frozen="";
    if(data.containsKey("carrier_card_status") && !Objects.toString(data.get("carrier_card_status"),"").isBlank())frozen+=",c.carrier_status_missing_hits=0";
    if(data.containsKey("carrier_frozen_status"))frozen+=",c.carrier_frozen_checked_at=NOW(6)"+(data.get("carrier_frozen_status").equals("0")?",c.carrier_frozen_at=NULL":data.containsKey("carrier_frozen_at")?"":",c.carrier_frozen_at=COALESCE(c.carrier_frozen_at,NOW(6))");
    return db.update("UPDATE cards c SET " + String.join(",", data.keySet().stream().map(k -> "c." + k + "="+(fillOnly?(Set.of("open_date","activate_time","carrier_expire_time").contains(k)?"COALESCE(c."+k+",:"+k+")":"COALESCE(NULLIF(c."+k+",''),:"+k+")"):":"+k)).toList())
        + frozen + ",c.updated_at=NOW(6) WHERE c.iccid=:iccid AND c.deleted_at IS NULL"
        + " AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account)", args) > 0;
  }

}
