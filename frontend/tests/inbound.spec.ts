import { test, expect } from "@playwright/test";

test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "inbound-test");
    sessionStorage.setItem("iot_area", "admin");
  });
});

test("采购订单选择客户创建手工记录，禁止通用编辑与删除", async ({ page }) => {
  const agents = Array.from({ length: 26 }, (_, i) => ({
    id: i + 1,
    name: `测试客户${i + 1}`,
  }));
  let saved: Record<string, any> | null = null;
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = { user: { role_code: "SUPER_ADMIN" }, permissions: {} };
    else if (path.endsWith("/orders/form-options")) data = { agents };
    else if (path.endsWith("/orders") && req.method() === "POST") {
      saved = req.postDataJSON();
      data = { id: 1, order_no: "ADMIN-TEST" };
    } else if (path.endsWith("/orders")) {
      await route.fulfill({
        json: {
          code: 0,
          items: saved
            ? [{ ...saved, id: 1, order_no: "ADMIN-TEST", status: "待审核" }]
            : [],
          total: saved ? 1 : 0,
        },
      });
      return;
    } else {
      await route.fulfill({ status: 404, json: { code: 2001, message: path } });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/orders");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "新增采购订单" });
  await expect(dialog).toContainText("未支付先下单");
  const customer = dialog.getByRole("combobox", { name: /^客户/ });
  await expect(customer.locator("option")).toHaveCount(27);
  await customer.selectOption({ label: "测试客户26" });
  await dialog.getByLabel(/^总张数/).fill("2");
  await dialog.getByLabel(/^总金额/).fill("12.34");
  await dialog
    .getByLabel("是否已支付 *", { exact: true })
    .selectOption("unpaid");
  await dialog.getByRole("button", { name: "确认保存" }).click();
  await expect(dialog).not.toBeVisible();
  expect(saved).toMatchObject({
    agent_id: 26,
    total_quantity: 2,
    total_amount: 12.34,
    payment_status: "unpaid",
    delivery_method: "自提",
  });
  for (const key of ["status", "reserved_amount", "auto_deduct"])
    expect(saved).not.toHaveProperty(key);
  await expect(page.locator("tbody:visible").first()).toContainText(
    "ADMIN-TEST",
  );
  await expect(
    page
      .locator("tbody:visible")
      .first()
      .getByRole("button", { name: "编辑", exact: true }),
  ).toHaveCount(0);
  await expect(
    page
      .locator("tbody:visible")
      .first()
      .getByRole("button", { name: "删除", exact: true }),
  ).toHaveCount(0);
});

test("按供应商账户套餐入库、查看批次，并预览和写入运营商详情", async ({
  page,
}) => {
  let stockReads = 0;
  const writes: Record<string, any>[] = [],
    queries: Record<string, any>[] = [];
  const row = {
    id: 1,
    iccid: "89860000000000000001",
    supplier_name: "移动供应商",
    carrier_account_name: "移动查询账户",
    carrier_account_id: 2,
    carrier_type: "移动",
    status: "在库",
    batch_no: "RK-TEST",
    product_name: "移动流量套餐",
    card_material: "工业级贴片卡",
    card_size: "5mm*6mm",
    apn_params: "CMIOT",
    cycle_quantity: 3,
    test_enabled: 1,
    test_days: 3,
    test_traffic: 6,
    overspeed_stop: 1,
  };
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      url = new URL(req.url()),
      path = url.pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = { user: { role_code: "SUPER_ADMIN" }, permissions: {} };
    else if (path.endsWith("/sim-card-inventories/form-options"))
      data = {
        materials: ["普通插拔卡", "工业级贴片卡"],
        material_sizes: {
          普通插拔卡: ["标准卡", "二切卡", "三切卡"],
          工业级贴片卡: ["5mm*6mm", "2mm*2mm"],
        },
        tiers: [
          {
            id: 4,
            carrier_product_id: 3,
            carrier_account_id: 2,
            period_count: 3,
            price: 18.5,
          },
          {
            id: 9,
            carrier_product_id: 7,
            carrier_account_id: 8,
            period_count: 1,
            price: 2,
          },
        ],
        suppliers: [
          { id: 1, name: "移动供应商" },
          { id: 9, name: "其他供应商" },
        ],
        accounts: [
          { id: 2, name: "移动查询账户", supplier_id: 1, carrier_type: "移动" },
          { id: 8, name: "其他账户", supplier_id: 9, carrier_type: "电信" },
        ],
        products: [
          {
            id: 3,
            name: "移动流量套餐",
            carrier_account_id: 2,
            billing_mode: "预付",
            service_cycle_type: "自然月",
            service_cycle_value: 1,
            flow_attribute: "定向流量",
          },
          {
            id: 7,
            name: "其他套餐",
            carrier_account_id: 8,
            billing_mode: "后付",
          },
        ],
      };
    else if (path.endsWith("/sim-card-inventories/inbound")) {
      const body = req.postDataJSON();
      if (body.validate_only)
        data = {
          total: 2,
          success: 1,
          duplicates: 1,
          validate_only: true,
          duplicate_iccids: [row.iccid],
        };
      else {
        writes.push(body);
        data = { success: 1, duplicates: 1, batch_id: 4, batch_no: "RK-TEST" };
      }
    } else if (path.endsWith("/sim-card-inventories/parse-excel")) {
      expect(req.headers()["content-type"]).toContain("multipart/form-data");
      data = {
        card_text:
          "ICCID\tMSISDN\tIMSI\n89860000000000000001\t1064000000001\t001234567890123\n89860000000000000001\t1064000000001\t001234567890123",
        total: 2,
      };
    } else if (path.endsWith("/sim-card-inventories/1")) {
      data = row;
    } else if (path.endsWith("/queries/modes"))
      data = ["info", "status", "usage", "details"];
    else if (path.endsWith("/queries/catalog")) data = [];
    else if (path.endsWith("/queries/jobs")) {
      if (req.method() === "POST") {
        queries.push(req.postDataJSON());
        data = { id: queries.length };
      } else
        data = queries.map((body, i) => ({
          id: i + 1,
          mode: body.query,
          state: "partial",
          total_count: 1,
          processed_count: 1,
        }));
    } else if (/\/queries\/jobs\/\d+$/.test(path)) {
      const id = Number(path.split("/").at(-1)),
        body = queries[id - 1];
      data = {
        id,
        state: "partial",
        total_count: 1,
        items: [
          {
            id,
            iccid: row.iccid,
            state: "partial",
            attempts: 1,
            synced: body.sync ? 1 : 0,
            reading_json: JSON.stringify({
              imsi: "001234567890123",
              carrier_card_status: "已激活",
              flow_used: "12.34",
            }),
            errors_json: JSON.stringify({ basic: "基本信息查询失败" }),
          },
        ],
      };
    } else if (path.endsWith("/sim-card-inventories")) {
      stockReads++;
      await route.fulfill({ json: { code: 0, items: [row], total: 1 } });
      return;
    } else if (path.endsWith("/inventory-batches")) {
      await route.fulfill({
        json: {
          code: 0,
          items: [
            {
              id: 4,
              batch_no: "RK-TEST",
              success_count: 1,
              total_card_price: 1.23,
              status: "成功",
            },
          ],
          total: 1,
        },
      });
      return;
    } else {
      await route.fulfill({ status: 404, json: { code: 2001, message: path } });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/sim-card-inventories");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "批量入库", exact: true });
  const material = dialog.getByLabel(/^卡片材质/),
    size = dialog.getByLabel(/^卡片尺寸/);
  await expect(size).toBeDisabled();
  await material.selectOption("普通插拔卡");
  await size.selectOption("标准卡");
  await material.selectOption("工业级贴片卡");
  await expect(size).toHaveValue("");
  await expect(size.locator("option")).toHaveCount(3);
  await size.selectOption("5mm*6mm");
  const supplier = dialog.getByRole("combobox", { name: /^供应商/ });
  const account = dialog.getByRole("combobox", { name: /^运营商账户/ });
  const product = dialog.getByRole("combobox", { name: /^运营商套餐/ });
  await expect(account).toBeDisabled();
  await supplier.selectOption({ label: "移动供应商" });
  await expect(account.locator("option")).toHaveCount(2);
  await account.selectOption({ label: "移动查询账户 · 移动" });
  await expect(product.locator("option")).toHaveCount(2);
  await product.selectOption({ label: "移动流量套餐 · 预付" });
  await expect(dialog.getByLabel("计费模式", { exact: true })).toHaveValue(
    "预付",
  );
  await expect(dialog.getByLabel("流量属性", { exact: true })).toHaveValue(
    "定向流量",
  );
  const tier = dialog.getByRole("combobox", {
    name: "运营商资费",
    exact: true,
  });
  await expect(tier.locator("option")).toHaveCount(2);
  await tier.selectOption("4");
  await dialog.getByLabel("周期数量", { exact: true }).fill("3");
  await dialog.getByLabel("APN参数", { exact: true }).fill("CMIOT");
  await dialog.getByLabel("其他服务", { exact: true }).fill("短信");
  await dialog.getByRole("switch", { name: /超套停/ }).check();
  await dialog.getByLabel("运营商沉默期（月）", { exact: true }).fill("6");
  await expect(dialog.getByLabel(/^测试月份/)).toHaveCount(0);
  await dialog.getByRole("switch", { name: /测试功能/ }).check();
  await expect(dialog.getByLabel(/^测试月份/)).toHaveValue("3");
  await expect(dialog.getByLabel(/^测试流量/)).toHaveValue("6");
  await dialog.getByLabel("卡板单价（元/张）").fill("1.23");
  await dialog.getByLabel(/^卡板总金额/).fill("5.67");
  await dialog.locator('input[type="file"]').setInputFiles({
    name: "cards.csv",
    mimeType: "text/csv",
    buffer: Buffer.from(
      "ICCID,MSISDN,IMSI\n89860000000000000001,1064000000001,001234567890123\n89860000000000000001,1064000000001,001234567890123",
    ),
  });
  await dialog.locator('input[type="file"]').setInputFiles({
    name: "cards.xlsx",
    mimeType:
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    buffer: Buffer.from(
      "Excel transport tested with real XLS/XLSX fixtures in backend",
    ),
  });
  await dialog.getByRole("button", { name: "仅校验", exact: true }).click();
  await expect(dialog.getByRole("status")).toContainText(
    "可入库 1 张，重复跳过 1 张",
  );
  expect(writes).toHaveLength(0);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(
    await dialog.evaluate((el) => el.scrollWidth <= el.clientWidth + 2),
  ).toBe(true);
  await page.screenshot({ path: "test-artifacts/iot-inbound-mobile.png" });
  await page.setViewportSize({ width: 1440, height: 1000 });
  await dialog
    .locator(".modal-body")
    .evaluate((el) => (el.parentElement!.scrollTop = 0));
  await page.screenshot({ path: "test-artifacts/iot-inbound-expanded.png" });
  await dialog.getByRole("button", { name: "确认入库", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(writes[0]).toMatchObject({
    supplier_id: 1,
    carrier_account_id: 2,
    carrier_product_id: 3,
    card_price: 1.23,
    total_card_price: 5.67,
    card_material: "工业级贴片卡",
    card_size: "5mm*6mm",
    carrier_product_tier_id: 4,
    cycle_quantity: 3,
    apn_params: "CMIOT",
    other_services: "短信",
    silence_period: 6,
    overspeed_stop: true,
    test_enabled: true,
    test_days: 3,
    test_traffic: 6,
  });
  expect(writes[0].card_text).toContain("001234567890123");
  await expect(page.getByRole("status")).toContainText(
    "入库成功 1 张，重复跳过 1 张",
  );
  await page.getByRole("button", { name: "入库详情", exact: true }).click();
  const inboundDetail = page.getByRole("dialog", {
    name: "库存卡入库详情",
    exact: true,
  });
  await expect(inboundDetail).toContainText("工业级贴片卡");
  await expect(inboundDetail).toContainText("CMIOT");
  await inboundDetail.getByRole("button", { name: "关闭弹窗" }).click();
  await page.getByRole("button", { name: "查看入库批次", exact: true }).click();
  await page
    .getByRole("dialog", { name: "入库批次", exact: true })
    .getByRole("button", { name: "RK-TEST", exact: true })
    .click();
  await expect(page).toHaveURL(/batch_id=4/);
  await expect(page).toHaveURL(/scope=history/);
  await expect(
    page.getByRole("button", { name: "运营商详情", exact: true }),
  ).toHaveCount(0);
  await page.getByRole("link", { name: "当前库存", exact: true }).click();
  await page.getByRole("button", { name: "运营商详情", exact: true }).click();
  const details = page.getByRole("dialog", {
    name: "接口调试与任务 · 移动查询账户",
    exact: true,
  });
  await details.getByLabel("查询内容").selectOption("details");
  const readsBefore = stockReads;
  await details
    .getByRole("button", { name: "提交后台查询任务", exact: true })
    .click();
  await expect(details).toContainText("001234567890123");
  await expect(details).toContainText("基本信息查询失败");
  expect(queries[0]).toMatchObject({
    query: "details",
    iccids: [row.iccid],
    sync: false,
  });
  await details.getByLabel("将成功结果写入本地").check();
  await details
    .getByRole("button", { name: "提交后台查询任务", exact: true })
    .click();
  await expect(details).toContainText("已写入成功结果");
  await expect.poll(() => stockReads).toBeGreaterThan(readsBefore);
  expect(queries).toHaveLength(2);
  expect(queries[1]).toMatchObject({
    query: "details",
    iccids: [row.iccid],
    sync: true,
  });
  expect(queries[0].request_key).not.toBe(queries[1].request_key);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
});

test("只读库存权限没有入库和运营商调用入口", async ({ page }) => {
  const calls: string[] = [];
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    calls.push(path);
    if (path.endsWith("/auth/me"))
      await route.fulfill({
        json: {
          code: 0,
          data: {
            user: { role_code: "VIEWER" },
            permissions: { "/sim_card_inventories": { view: true } },
          },
        },
      });
    else
      await route.fulfill({
        json: {
          code: 0,
          items: [
            { id: 1, iccid: "89860000000000000001", carrier_type: "移动" },
          ],
          total: 1,
        },
      });
  });
  await page.goto("/admin/sim-card-inventories");
  await expect(page.locator("tbody:visible").first()).toContainText(
    "89860000000000000001",
  );
  await expect(
    page.getByRole("button", { name: "新增", exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "运营商详情", exact: true }),
  ).toHaveCount(0);
  expect(
    calls.every(
      (path) =>
        path.endsWith("/auth/me") || path.endsWith("/sim-card-inventories"),
    ),
  ).toBe(true);
});
