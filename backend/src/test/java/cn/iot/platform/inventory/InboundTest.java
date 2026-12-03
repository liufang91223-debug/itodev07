package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InboundTest {
  @Test void parsesExcelPastePreservesLeadingZerosAndRejectsLossyNumbers() {
    var rows = Inbound.parse("ICCID\tMSISDN\tIMSI\t开卡日期\n89860000000000000001\t1064000000001\t001234567890123\t2026-12-01\n89860000000000000002");
    assertEquals(2, rows.size());
    assertEquals("001234567890123", rows.getFirst().get("imsi"));
    assertEquals(2, Inbound.parse("89860000000000000001,89860000000000000002").size());
    assertEquals("001234567890123", Inbound.parse("\"ICCID\",\"MSISDN\",\"IMSI\"\n\"89860000000000000001\",\"1064000000001\",\"001234567890123\"").getFirst().get("imsi"));
    for (String bad : List.of("8.986E+19", "ICCID", "89860000000000000001\tbad", "89860000000000000001\t\t\t2026-02-30", ("89860000000000000001\n").repeat(501)))
      assertEquals(400, assertThrows(Api.Failure.class, () -> Inbound.parse(bad)).status);
  }
  @Test void supportsLegacyIdentifiersDelimitersAndReorderedHeaders() {
    assertEquals(3,Inbound.parse("1064000000001、1064000000002;1064000000003,").size());
    assertEquals(2,Inbound.parse("89860000000000000001\t89860000000000000002").size());
    assertEquals("001234567890123",Inbound.parse("001234567890123").getFirst().get("imsi"));
    assertEquals("1064000000001",Inbound.parse("卡号\n1064000000001").getFirst().get("msisdn"));
    var row=Inbound.parse("ICCID\tIMSI\t手机号\t开卡时间\n89860000000000000001\t001234567890123\t1064000000001\t2026-12-01 12:30:00").getFirst();
    assertEquals("1064000000001",row.get("msisdn"));
    assertEquals(java.time.LocalDateTime.of(2026,12,1,12,30),row.get("open_date"));
    for(String text:List.of("1064000000001\n001234567890123","ICCID\tICCID\n89860000000000000001\t89860000000000000002", "ICCID\tMSISDN\n\t1064000000001"))
      assertThrows(Api.Failure.class,()->Inbound.parse(text));
  }
  @Test void readsBothExcelFormatsAndRejectsLossyNumbersAndFormulas() throws Exception {
    for(var book:List.<org.apache.poi.ss.usermodel.Workbook>of(new org.apache.poi.hssf.usermodel.HSSFWorkbook(),new org.apache.poi.xssf.usermodel.XSSFWorkbook())) {
      try(book) {
        var sheet=book.createSheet(); var header=sheet.createRow(0);
        header.createCell(0).setCellValue("ICCID"); header.createCell(1).setCellValue("MSISDN"); header.createCell(2).setCellValue("IMSI"); header.createCell(3).setCellValue("开卡时间");
        var row=sheet.createRow(1); row.createCell(0).setCellValue("89860000000000000001"); row.createCell(1).setCellValue("1064000000001"); row.createCell(2).setCellValue("001234567890123");
        var date=row.createCell(3); date.setCellValue(java.time.LocalDateTime.of(2026,12,1,12,30));
        var style=book.createCellStyle(); style.setDataFormat(book.createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss")); date.setCellStyle(style);
        var out=new java.io.ByteArrayOutputStream(); book.write(out);
        assertEquals("001234567890123",Inbound.parse(CardInput.excel(new java.io.ByteArrayInputStream(out.toByteArray()))).getFirst().get("imsi"));
        assertEquals(java.time.LocalDateTime.of(2026,12,1,12,30),Inbound.parse(CardInput.excel(new java.io.ByteArrayInputStream(out.toByteArray()))).getFirst().get("open_date"));
        row.getCell(0).setCellValue(8.986e19); out.reset(); book.write(out);
        byte[] numeric=out.toByteArray(); assertThrows(Api.Failure.class,()->CardInput.excel(new java.io.ByteArrayInputStream(numeric)));
        row.getCell(0).setCellFormula("1+1"); out.reset(); book.write(out);
        byte[] formula=out.toByteArray(); assertThrows(Api.Failure.class,()->CardInput.excel(new java.io.ByteArrayInputStream(formula)));
      }
    }
  }
  @Test void clientsAndViewersCannotWriteOrReadWriteOptions() {
    var db = mock(Db.class);
    var service = new Inbound(db, mock(Audit.class));
    for (Actor actor : List.of(new Actor(1,"client","c","c","",Map.of()), new Actor(1,"admin","v","v","VIEWER",Map.of("/sim_card_inventories",Map.of("view",true))))) {
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.create(actor, Map.of())).status);
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.product(actor, Map.of())).status);
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.options(actor)).status);
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.excel(actor,null)).status);
    }
    verifyNoInteractions(db);
  }
}
