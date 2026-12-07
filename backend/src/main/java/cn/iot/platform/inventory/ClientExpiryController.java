package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.time.*;
import java.util.*;
import java.io.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/client/expiry-management")
public class ClientExpiryController {
  private final Db db;
  public ClientExpiryController(Db db) { this.db = db; }

  // A timestamp exactly at the start of a month belongs to the previous month.
  private Map<String,Object> scope() {
    var actor = Actor.current(); actor.requireClient();
    var start = YearMonth.now(ZoneId.of("Asia/Shanghai")).atDay(1).atStartOfDay();
    var args = new HashMap<String,Object>();
    args.put("viewer", actor.id()); args.put("start", start);
    args.put("next", start.plusMonths(1)); args.put("second", start.plusMonths(2));
    args.put("end", start.plusMonths(3));
    return args;
  }
  private static final String FROM = " FROM cards c LEFT JOIN base_products b ON b.id=c.base_product_id"
      + " WHERE c.agent_id=:viewer AND c.deleted_at IS NULL AND c.status='active'"
      + " AND c.base_product_id NOT IN (SELECT id FROM base_products WHERE billing_mode='after_pay')"
      + " AND c.expire_time>:start AND c.expire_time<=:end";
  private static final String LEVEL = "CASE WHEN c.expire_time<=:next THEN 1 WHEN c.expire_time<=:second THEN 2 ELSE 3 END";
  private static final String PACKAGE = "COALESCE(NULLIF(c.package_name,''),b.name,'')";

  @GetMapping
  Object list(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size,
              @RequestParam(required=false) Integer remaining_months) {
    var args=scope(); String from=FROM;
    if (remaining_months != null) {
      if (remaining_months < 1 || remaining_months > 3) throw Api.bad("请选择1至3个月的到期档位");
      args.put("level", remaining_months); from += " AND (" + LEVEL + ")=:level";
    }
    return db.paginate(from,"c.id,c.iccid,c.msisdn,c.imsi,"+PACKAGE+" base_product_name,c.customer_activate_time,c.expire_time,"+LEVEL+" remaining_months", "c.expire_time ASC,c.id ASC",args,page,size);
  }

  @GetMapping("/summary")
  Object summary() {
    var args=scope();
    var groups=db.rows("SELECT "+PACKAGE+" base_product_name,"+LEVEL+" remaining_months,COUNT(*) count"+FROM+" GROUP BY "+PACKAGE+","+LEVEL+" ORDER BY remaining_months,base_product_name",args);
    long[] counts=new long[3];
    for (var row:groups) counts[((Number)row.get("remaining_months")).intValue()-1]+=((Number)row.get("count")).longValue();
    return Api.ok(Map.of("groups",groups,"levels",List.of(counts[0],counts[1],counts[2]),"total",counts[0]+counts[1]+counts[2]));
  }

  @GetMapping("/export")
  ResponseEntity<byte[]> export(@RequestParam(required=false) Integer remaining_months) throws IOException {
    var args=scope(); String from=FROM;
    if (remaining_months != null) {
      if (remaining_months < 1 || remaining_months > 3) throw Api.bad("请选择1至3个月的到期档位");
      args.put("level", remaining_months); from += " AND ("+LEVEL+")=:level";
    }
    var rows=db.rows("SELECT c.iccid,c.msisdn,c.imsi,"+PACKAGE+" base_product_name,c.customer_activate_time,c.expire_time,"+LEVEL+" remaining_months"+from+" ORDER BY c.expire_time,c.id",args);
    try (var book=new SXSSFWorkbook(100); var out=new ByteArrayOutputStream()) {
      var keys=List.of("iccid","msisdn","imsi","base_product_name","customer_activate_time","expire_time","remaining_months");
      var titles=List.of("ICCID","手机号码","IMSI","客户套餐","客户激活时间","套餐到期时间","到期档位");
      var export = new ExportSheet(book, "到期卡片", sheet -> {
        var header = sheet.createRow(0);
        for (int i = 0; i < titles.size(); i++) {
          header.createCell(i).setCellValue(titles.get(i));
          sheet.setColumnWidth(i, 22 * 256);
        }
      });
      for(int i=0;i<rows.size();i++) {
        var row=export.addRow();
        for(int j=0;j<keys.size();j++) {
          Object v=rows.get(i).get(keys.get(j));
          if(v!=null) row.createCell(j).setCellValue(j==6 ? List.of("本月到期","剩余1个月","剩余2个月").get(((Number)v).intValue()-1) : (j == 4 || j == 5 ? v.toString().replace('T', ' ') : v.toString()));
        }
      }
      book.write(out);
      return ResponseEntity.ok().header("Content-Disposition","attachment; filename=expiry-cards.xlsx")
          .header("Content-Type","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").body(out.toByteArray());
    }
  }
}
