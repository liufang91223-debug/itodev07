package cn.iot.platform.orders;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.Api;
import java.io.*;
import java.util.*;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class OrderIccidImportTest {
  static final String ICCID = "898608A51026C0030000";

  static MockMultipartFile file(Workbook book, String name) throws IOException {
    try (book;
        var out = new ByteArrayOutputStream()) {
      book.write(out);
      return new MockMultipartFile("file", name, "application/octet-stream", out.toByteArray());
    }
  }

  @Test
  void onlyRecognizesNamedColumnAndRejectsDangerousRowsWithoutLosingOthers() throws Exception {
    for (boolean xls : List.of(false, true)) {
      Workbook book = xls ? new HSSFWorkbook() : new XSSFWorkbook();
      var s = book.createSheet();
      var header = s.createRow(2);
      header.createCell(0).setCellValue("手机号");
      header.createCell(2).setCellValue(" ICCID ");
      s.createRow(3).createCell(2).setCellValue(ICCID);
      s.getRow(3).createCell(0).setCellFormula("1+2"); // ignored non-ICCID column
      s.createRow(4).createCell(2).setCellValue(89860893162690510000d);
      s.createRow(5).createCell(2).setCellFormula("1+2");
      s.createRow(6).createCell(0).setCellValue("1442000000001"); // not an ICCID fallback
      s.createRow(7).createCell(2).setCellValue("89860893162690510001");
      var input = OrderIccidImport.parse(file(book, xls ? "cards.xls" : "cards.xlsx"));
      assertEquals(5, input.rows().size());
      assertEquals(4, input.rows().getFirst().row());
      assertEquals(ICCID, input.rows().getFirst().iccid());
      assertEquals("", input.rows().getFirst().error());
      assertTrue(input.rows().get(1).error().contains("精度"));
      assertTrue(input.rows().get(2).error().contains("公式"));
      assertEquals("ICCID为空", input.rows().get(3).error());
      assertEquals("", input.rows().getLast().error());
      assertEquals(64, input.digest().length());
    }
  }

  @Test
  void requiresOneUnambiguousHeaderAndRejectsBrokenFiles() throws Exception {
    var missing = new XSSFWorkbook();
    missing.createSheet().createRow(0).createCell(0).setCellValue("卡号");
    assertThrows(Api.Failure.class, () -> OrderIccidImport.parse(file(missing, "a.xlsx")));
    var duplicate = new XSSFWorkbook();
    var h = duplicate.createSheet().createRow(0);
    h.createCell(0).setCellValue("ICCID");
    h.createCell(1).setCellValue("iccid");
    assertThrows(Api.Failure.class, () -> OrderIccidImport.parse(file(duplicate, "a.xlsx")));
    assertThrows(
        Api.Failure.class,
        () ->
            OrderIccidImport.parse(
                new MockMultipartFile("file", "a.xlsx", "", new byte[] {1, 2, 3})));
    assertThrows(
        Api.Failure.class,
        () -> OrderIccidImport.parse(new MockMultipartFile("file", "a.csv", "", new byte[] {1})));
  }

  static Map<String, Object> stock(long id, String iccid) {
    var c =
        new HashMap<String, Object>(
            Map.of(
                "id",
                id,
                "iccid",
                iccid,
                "inventory_status",
                "在库",
                "card_status",
                "inventory",
                "assigned",
                0,
                "supplier_id",
                1,
                "carrier_account_id",
                2,
                "carrier_product_id",
                3,
                "card_material",
                "普通插拔卡",
                "card_size",
                "标准卡"));
    return c;
  }

  @Test
  void checksDuplicatesOwnershipConfigurationCapacityAndReturnsSafeTextErrorWorkbook()
      throws Exception {
    var config =
        Map.<String, Object>of(
            "supplier_id", 1L, "carrier_account_id", 2L, "carrier_product_id", 3L);
    var a = stock(1, ICCID);
    var b = stock(2, "89860893162690510001");
    var wrong = stock(3, "89860893162690510002");
    wrong.put("supplier_id", 4);
    var owned = stock(4, "89860893162690510003");
    owned.put("agent_id", 9);
    var input =
        new OrderIccidImport.Input(
            List.of(
                new OrderIccidImport.Entry(2, ICCID, ""),
                new OrderIccidImport.Entry(3, ICCID, ""),
                new OrderIccidImport.Entry(4, b.get("iccid").toString(), ""),
                new OrderIccidImport.Entry(5, wrong.get("iccid").toString(), ""),
                new OrderIccidImport.Entry(6, owned.get("iccid").toString(), ""),
                new OrderIccidImport.Entry(7, "89860893162690510009", ""),
                new OrderIccidImport.Entry(8, "=HYPERLINK(\"x\")", "ICCID格式错误")),
            "digest");
    var checked =
        OrderIccidImport.check(input, List.of(a, b, wrong, owned), config, "普通插拔卡 标准卡", 1);
    assertEquals(Set.of(1L), checked.ids());
    assertEquals(6, checked.report().get("failed_count"));
    var f = (Map<?, ?>) checked.report().get("error_file");
    try (var book =
        WorkbookFactory.create(
            new ByteArrayInputStream(Base64.getDecoder().decode(f.get("base64").toString())))) {
      var s = book.getSheetAt(0);
      assertEquals(6, s.getLastRowNum());
      assertEquals("文件内ICCID重复", s.getRow(1).getCell(2).getStringCellValue());
      assertEquals("超出本项目剩余可交付数量", s.getRow(2).getCell(2).getStringCellValue());
      assertTrue(s.getRow(3).getCell(2).getStringCellValue().contains("供应商"));
      assertTrue(s.getRow(4).getCell(2).getStringCellValue().contains("归属客户"));
      assertEquals(CellType.STRING, s.getRow(6).getCell(1).getCellType());
      assertTrue(s.getRow(6).getCell(1).getStringCellValue().startsWith("=HYPERLINK"));
      assertEquals(8, s.getRow(6).getCell(0).getNumericCellValue());
    }
  }

  @Test
  void capsAllocationAtExistingBatchLimitButReportsEverySkippedRow() {
    var rows = new ArrayList<OrderIccidImport.Entry>();
    var stock = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < 1002; i++) {
      String v = "8986" + String.format("%016d", i);
      rows.add(new OrderIccidImport.Entry(i + 2, v, ""));
      stock.add(stock(i + 1, v));
    }
    var checked =
        OrderIccidImport.check(
            new OrderIccidImport.Input(rows, "digest"),
            stock,
            Map.of("supplier_id", 1, "carrier_account_id", 2, "carrier_product_id", 3),
            "普通插拔卡 标准卡",
            2000);
    assertEquals(1000, checked.ids().size());
    assertEquals(2, checked.report().get("failed_count"));
    assertTrue(checked.report().get("errors").toString().contains("1000"));
  }
}
