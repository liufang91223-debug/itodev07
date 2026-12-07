package cn.iot.platform.billing;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;

@Service
public class BillDetails {
  private final Db db;
  private final ClientPolicy policy;
  public BillDetails(Db db,ClientPolicy policy){this.db=db;this.policy=policy;}
  public Map<String,Object> bill(Actor actor,long id) {
    if(actor.admin())actor.require("monthly-bills","view");else policy.requireFinance(actor);
    var args=new HashMap<String,Object>();args.put("id",id);
    String own="";if(!actor.admin()){own=" AND b.agent_id=:viewer";args.put("viewer",actor.id());}
    return db.one("SELECT b.*,a.name agent_name FROM monthly_bills b JOIN agents a ON a.id=b.agent_id WHERE b.id=:id"+own,args);
  }
  private static final String FROM="FROM monthly_bill_details d LEFT JOIN cards c ON c.id=d.card_id LEFT JOIN base_products p ON p.id=c.base_product_id LEFT JOIN agent_traffic_pools pool ON pool.id=c.agent_pool_id WHERE d.bill_id=:bill";
  private static final String COLUMNS="d.id,d.card_id,c.iccid,d.msisdn,d.order_no,d.order_item_id,p.name package_name,pool.pool_name,d.package_fee,d.function_fee,d.excess_fee,d.suspend_fee,d.flow_used_mb,d.package_capacity_mb,d.excess_flow_mb,d.package_unit_price,d.function_unit_price,d.excess_unit_price,d.bill_status,d.created_at";
  private String from(long id,String keyword,Map<String,Object> args) {
    args.put("bill",id);
    return FROM+new ListFilters(Map.of("keyword",keyword==null?"":keyword),args).like("keyword","CONCAT_WS(' ',c.iccid,d.msisdn,d.order_no)");
  }
  public Map<String,Object> details(Actor actor,long id,int page,int size,String keyword) {
    var bill=bill(actor,id);var args=new HashMap<String,Object>();
    var result=new LinkedHashMap<>(db.paginate(from(id,keyword,args),COLUMNS,"d.id",args,page,size));result.put("bill",bill);
    result.put("pool_summaries",db.rows("SELECT pool.id,pool.pool_name,COUNT(*) card_count,SUM(d.package_capacity_mb) capacity_mb,SUM(d.flow_used_mb) used_mb,SUM(d.excess_fee) excess_fee FROM monthly_bill_details d JOIN cards c ON c.id=d.card_id JOIN agent_traffic_pools pool ON pool.id=c.agent_pool_id WHERE d.bill_id=:bill GROUP BY pool.id,pool.pool_name ORDER BY pool.id",Map.of("bill",id)));
    return result;
  }
  public static final String[][] FIELDS={{"iccid","ICCID"},{"msisdn","手机号码"},{"order_no","订单号"},{"package_name","业务套餐"},{"pool_name","客户流量池"},{"package_capacity_mb","套餐容量(MB)"},{"flow_used_mb","已用流量(MB)"},{"excess_flow_mb","超额流量(MB)"},{"package_fee","套餐费"},{"function_fee","功能费"},{"excess_fee","超额费"},{"suspend_fee","停机保号费"},{"bill_status","出账状态"}};
  public byte[] excel(Actor actor,long id,String keyword) {
    var bill=bill(actor,id);if(actor.admin())actor.require("monthly-bills","export");
    var args=new HashMap<String,Object>();String from=from(id,keyword,args);
    var details=db.rows("SELECT "+COLUMNS+" "+from+" ORDER BY d.id",args);
    try(var book=new SXSSFWorkbook(100);var out=new ByteArrayOutputStream()) {
      var summary=book.createSheet("账单汇总");int i=0;
      for(var f:new String[][]{{"id","账单ID"},{"agent_name","客户"},{"bill_month","月份"},{"bill_type","类型"},{"bill_status","出账状态"},{"payment_status","支付状态"},{"total_amount","账单金额"},{"postpaid_card_fee","卡板费"},{"payment_note","付款登记备注"}}) {var r=summary.createRow(i++);r.createCell(0).setCellValue(f[1]);r.createCell(1).setCellValue(Objects.toString(bill.get(f[0]),""));}
      summary.setColumnWidth(0,24*256);summary.setColumnWidth(1,40*256);
      var export = new ExportSheet(book, "卡片详单", sheet -> {
        var header = sheet.createRow(0);
        for (int c = 0; c < FIELDS.length; c++) {
          header.createCell(c).setCellValue(FIELDS[c][1]);
          sheet.setColumnWidth(c, (c < 3 ? 26 : 20) * 256);
        }
        sheet.createFreezePane(0, 1);
      });
      for(var detail:details){var row=export.addRow();for(int c=0;c<FIELDS.length;c++){var cell=row.createCell(c);var v=detail.get(FIELDS[c][0]);if(v instanceof Number n)cell.setCellValue(n.doubleValue());else cell.setCellValue(Objects.toString(v,""));}}
      book.write(out);return out.toByteArray();
    }catch(java.io.IOException e){throw new IllegalStateException("无法生成账单Excel",e);}
  }
}

@RestController
class BillDetailsController {
  private final BillDetails service;
  BillDetailsController(BillDetails service){this.service=service;}
  @GetMapping({"/api/v1/admin/monthly-bills/{id}/details","/api/v1/client/monthly-bills/{id}/details"})
  Object details(@PathVariable long id,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int size,@RequestParam(required=false)String keyword){return service.details(Actor.current(),id,page,size,keyword);}
  @GetMapping({"/api/v1/admin/monthly-bills/{id}/excel","/api/v1/client/monthly-bills/{id}/excel"})
  ResponseEntity<byte[]> excel(@PathVariable long id,@RequestParam(required=false)String keyword){return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"bill-"+id+".xlsx\"").contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(service.excel(Actor.current(),id,keyword));}
}
