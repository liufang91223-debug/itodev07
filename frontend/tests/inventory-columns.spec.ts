import { test, expect } from "@playwright/test";

test("库存列表展示完整入库和运营商字段，手机号与 IMSI 分开，空值保留未知", async ({
  page,
}) => {
  const stock = {
    id: 1,
    iccid: "89860893162690510000",
    msisdn: "1064823456789",
    imsi: "460130478058669",
    supplier_name: "测试供应商",
    carrier_type: "移动",
    current_holder_name: "平台库存",
    carrier_account_name: "测试移动账户",
    vpdn_group_id: "VPDN-002",
    billing_mode: "预付",
    product_name: "包年30M",
    apn_params: "CMIOT, dedicated-apn",
    carrier_status: "已激活",
    card_material: "普通插拔卡",
    card_size: "三切卡",
    overspeed_stop: 1,
    inbound_time: "2026-11-30T10:20:30",
    test_months: 3,
    silence_period: 6,
    activation_time: "2026-12-01T11:22:33",
    data_update_time: "2026-12-03T15:30:45",
    status: "在库",
  };
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "inventory-columns-fixture");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me")) {
      await route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    } else if (path.endsWith("/sim-card-inventories")) {
      await route.fulfill({
        json: {
          code: 0,
          total: 3,
          items: [
            stock,
            {
              id: 2,
              iccid: "89860893162690510001",
              overspeed_stop: 0,
              test_months: 0,
              silence_period: 0,
            },
            { id: 3, iccid: "89860893162690510002" },
          ],
        },
      });
    } else await route.fulfill({ json: { code: 0, data: [] } });
  });
  await page.goto("/admin/sim-card-inventories");
  const table = page.locator(".data-panel table");
  await expect(table).toBeVisible();
  const headers = await table.locator("thead th").allTextContents();
  expect(headers).toContain("当前持有单位");
  await expect(
    table.locator("tbody tr").first().locator(".holder-tag"),
  ).toHaveText("平台库存");
  const required = [
    "ICCID",
    "手机号码",
    "IMSI",
    "供应商",
    "运营商种类",
    "运营商账户",
    "VPDN分组ID",
    "计费模式",
    "运营商套餐",
    "APN参数",
    "运营商状态",
    "卡片材质",
    "卡片尺寸",
    "超套停",
    "入库时间",
    "运营商测试期",
    "运营商沉默期",
    "运营商激活时间",
    "数据更新时间",
  ];
  expect(headers.map((text) => text.trim()).slice(1, 20)).toEqual(required);
  const cells = table.locator("tbody tr").first().locator("td");
  await expect(table.getByText("库存", { exact: true }).first()).toHaveClass(/positive/);
  await expect(table.getByText("在库", { exact: true })).toHaveCount(0);
  const values = [
    stock.iccid,
    stock.msisdn,
    stock.imsi,
    "测试供应商",
    "移动",
    "测试移动账户",
    "VPDN-002",
    "预付",
    "包年30M",
    "CMIOT, dedicated-apn",
    "已激活",
    "普通插拔卡",
    "三切卡",
    "已开启",
    "2026-11-30 10:20:30",
    "3个月",
    "6个月",
    "2026-12-01 11:22:33",
    "2026-12-03 15:30:45",
  ];
  for (let index = 0; index < values.length; index++)
    await expect(cells.nth(index + 1)).toHaveText(values[index]!);
  await expect(cells.nth(11).locator(".status-badge")).toHaveClass(/positive/);
  await expect(cells.nth(14).locator(".status-badge")).toHaveClass(/positive/);
  const zero = table.locator("tbody tr").nth(1).locator("td");
  await expect(zero.nth(14)).toHaveText("已关闭");
  await expect(zero.nth(16)).toHaveText("0个月");
  await expect(zero.nth(17)).toHaveText("0个月");
  const unknown = table.locator("tbody tr").nth(2).locator("td");
  for (const index of [2, 3, 7, 10, 11, 14, 16, 17, 18, 19])
    await expect(unknown.nth(index)).toHaveText("—");
  await expect(
    table.getByRole("columnheader", { name: "库存状态", exact: true }),
  ).toBeAttached();
  const wrap = page.locator(".data-panel .table-wrap");
  expect(await wrap.evaluate((el) => el.scrollWidth > el.clientWidth)).toBe(
    true,
  );
  await wrap.evaluate((el) => {
    el.scrollLeft = el.scrollWidth;
  });
  await expect(
    table.getByRole("button", { name: "入库详情" }).first(),
  ).toBeVisible();
});

test("当前库存与收发历史切换，并按批次保留已交付记录", async ({ page }) => {
  const queries: URL[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "inventory-history-fixture");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname.endsWith("/auth/me")) {
      return route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    }
    if (url.pathname.endsWith("/sim-card-inventories")) {
      queries.push(url);
      const history = url.searchParams.get("scope") === "history";
      return route.fulfill({
        json: {
          code: 0,
          total: history ? 1 : 0,
          items: history
            ? [
                {
                  id: 7,
                  iccid: "89860000000000000007",
                  status: "已分配",
                  outbound_batch_no: "ALLOC-59-HISTORY",
                  order_no: "ORDER-59",
                  customer_name: "历史收货客户",
                  outbound_time: "2026-12-03T18:27:19",
                  delivery_method: "自提",
                },
              ]
            : [],
        },
      });
    }
    return route.fulfill({ json: { code: 0, data: [] } });
  });
  await page.goto("/admin/sim-card-inventories?batch_id=114");
  await expect
    .poll(() => queries.at(-1)?.searchParams.get("scope"))
    .toBe("stock");
  const table = page.locator(".data-panel table");
  await expect(table.getByText("89860000000000000007")).toHaveCount(0);
  await page.getByRole("link", { name: "收发历史", exact: true }).click();
  await expect
    .poll(() => queries.at(-1)?.searchParams.get("scope"))
    .toBe("history");
  expect(queries.at(-1)?.searchParams.get("batch_id")).toBe("114");
  await expect(table.getByText("89860000000000000007")).toBeAttached();
  await expect(table.getByText("已分配", { exact: true })).toBeAttached();
  await expect(table.getByText("已分配", { exact: true })).toHaveClass(/negative/);
  await expect(table.getByText("ORDER-59", { exact: true })).toBeAttached();
  await expect(table.getByText("历史收货客户", { exact: true })).toBeAttached();
  await expect(table.getByRole("checkbox")).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: /手动获取供应商信息/ }),
  ).toHaveCount(0);
  await page.getByRole("link", { name: "清除批次筛选", exact: true }).click();
  await expect
    .poll(() => queries.at(-1)?.searchParams.get("batch_id"))
    .toBeNull();
  expect(queries.at(-1)?.searchParams.get("scope")).toBe("history");
  await page.getByRole("link", { name: "当前库存", exact: true }).click();
  await expect
    .poll(() => queries.at(-1)?.searchParams.get("scope"))
    .toBe("stock");
  await expect(table.getByText("ORDER-59", { exact: true })).toHaveCount(0);
});
