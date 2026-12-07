package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class CarrierAccountCards {
  private final Db db;
  private static final String COLUMNS = "i.id,c.iccid,c.imsi,c.msisdn,i.status,c.status card_status,"
      + "COALESCE(NULLIF(c.carrier_card_status,''),i.carrier_status,'') carrier_status,"
      + "i.carrier_product_id,p.name carrier_product_name,COALESCE(c.activate_time,i.activation_time) activation_time,i.created_at";
  public CarrierAccountCards(Db db) { this.db=db; }

  private String scope(Actor actor,long account,Map<String,String> filters,Map<String,Object> args) {
    actor.require("carrier-accounts","view");
    db.one("SELECT id FROM carrier_accounts WHERE id=:id",Map.of("id",account));
    args.put("account",account);
    String from="FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id LEFT JOIN carrier_products p ON p.id=i.carrier_product_id WHERE i.carrier_account_id=:account AND c.deleted_at IS NULL";
    String keyword=filters.get("keyword");
    if(keyword!=null&&!keyword.isBlank()) {
      if(keyword.length()>100) throw Api.bad("查询号码最多100个字符");
      from+=" AND (c.iccid LIKE :keyword OR c.imsi LIKE :keyword OR c.msisdn LIKE :keyword)";
      args.put("keyword","%"+keyword.trim()+"%");
    }
    for(String field:List.of("status","card_status")) {
      String value=filters.get(field);
      if(value!=null&&!value.isBlank()) {
        if(value.length()>50) throw Api.bad("状态参数过长");
        from+=" AND "+(field.equals("status")?"i.status":"c.status")+"=:"+field;
        args.put(field,value);
      }
    }
    return from;
  }

  public Object list(Actor actor,long account,int page,int size,Map<String,String> filters) {
    var args=new HashMap<String,Object>();
    return db.paginate(scope(actor,account,filters,args),COLUMNS,"i.id DESC",args,page,size);
  }

  public byte[] export(Actor actor,long account,Map<String,String> filters) {
    actor.require("carrier-accounts","export");
    var args=new HashMap<String,Object>();
    String from=scope(actor,account,filters,args);
    var rows=db.rows("SELECT "+COLUMNS+" "+from+" ORDER BY i.id DESC",args);
    var csv=new StringBuilder("\uFEFFICCID,IMSI,手机号码,库存状态,卡片业务状态,运营商状态,运营商套餐,运营商激活时间,入库记录时间\r\n");
    for(var row:rows) {
      var cells=new ArrayList<String>();
      for(String field:List.of("iccid","imsi","msisdn","status","card_status","carrier_status","carrier_product_name","activation_time","created_at")) {
        Object value=row.get(field);
        if (field.equals("status") && "在库".equals(value)) value="库存";
        if (field.equals("card_status") && value != null) value=cn.iot.platform.inventory.AdminCardList.STATUSES.getOrDefault(value.toString(),value.toString());
        var format=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        String text=value instanceof Timestamp timestamp ? timestamp.toLocalDateTime().format(format)
            : value instanceof java.time.LocalDateTime local ? local.format(format) : Objects.toString(value,"");
        if(!text.isEmpty()&&(List.of("iccid","imsi","msisdn").contains(field)||"=+-@".indexOf(text.charAt(0))>=0)) text="\t"+text;
        cells.add("\""+text.replace("\"","\"\"")+"\"");
      }
      csv.append(String.join(",",cells)).append("\r\n");
    }
    return csv.toString().getBytes(StandardCharsets.UTF_8);
  }
}
