import { test, expect } from "@playwright/test";

test("客户端卡号展示指定字段及客户套餐数据，保留零值、单位和未知值", async ({
  page,
}) => {
  const card = {
    id: 1,
    iccid: "89860893162690510000",
    msisdn: "1064823456789",
    imsi: "460130478058669",
    carrier: "中国移动",
    agent_name: "原始所属单位",
    current_holder_name: "当前持有客户",
    customer_package_name: "客户30M套餐",
    customer_pool_name: "客户共享池",
    carrier_package_name: "上游原始套餐",
    group_name: "上游运营商池",
    customer_package_capacity: "2.50",
    customer_capacity_unit: "GB",
    current_topup: "128.25",
    customer_open_card_date: "2026-11-30T10:20:30",
    status: "active",
    online_status: "停机",
    activation_time: "2026-12-01T11:22:33",
    activate_time: "2026-01-01T00:00:00",
  };
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "client-card-columns-fixture");
    sessionStorage.setItem("iot_area", "client");
  });
  await page.route("**/api/v1/**", async (route) => {
    if (new URL(route.request().url()).pathname.endsWith("/auth/me")) {
      await route.fulfill({
        json: {
          code: 0,
          data: { user: { name: "测试客户", agent_level: 1 }, permissions: {} },
        },
      });
    } else if (new URL(route.request().url()).pathname.endsWith("/cards")) {
      const empty = {
        id: 2,
        iccid: "89860893162690510001",
        current_topup: 0,
        customer_package_capacity: 0,
        customer_capacity_unit: "MB",
      };
      await route.fulfill({
        json: { code: 0, items: [card, empty], total: 2 },
      });
    } else await route.fulfill({ json: { code: 0, data: [] } });
  });
  await page.goto("/client/cards");
  const table = page.locator(".data-panel table");
  const headers = [
    "ICCID",
    "MSISDN",
    "IMSI",
    "运营商",
    "当前持有单位",
    "客户套餐",
    "客户流量池",
    "套餐流量",
    "加油包",
    "客户开卡时间",
    "SIM卡状态",
    "联网状态",
    "激活时间",
    "业务模式",
    "套餐到期时间",
    "剩余周期",
    "客户已用数据",
    "当月剩余流量",
    "设备名称",
    "备注",
  ];
  await expect(table.locator("thead th")).toHaveText(["", ...headers, "操作"]);
  const rows = table.locator("tbody tr");
  await expect(rows.first().locator("td")).toHaveText([
    "",
    card.iccid,
    card.msisdn,
    card.imsi,
    card.carrier,
    card.current_holder_name,
    card.customer_package_name,
    card.customer_pool_name,
    "2.50 GB",
    "128.25 MB",
    "2026-11-30 10:20:30",
    "在用",
    "停机",
    "2026-12-01 11:22:33",
    "—",
    "—",
    "—",
    "—",
    "—",
    "—",
    "—",
    "修改备注",
  ]);
  await expect(rows.nth(1).locator("td").nth(8)).toHaveText("0.00 MB");
  await expect(rows.nth(1).locator("td").nth(9)).toHaveText("0.00 MB");
  await expect(rows.nth(1).locator("td").nth(13)).toHaveText("—");
  await expect(rows.first().locator(".status-badge")).toHaveText([
    "在用",
    "停机",
  ]);
  await table.getByRole("button", { name: card.iccid, exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.locator("dt")).toHaveText(headers);
  await expect(dialog).toContainText("客户共享池");
  await expect(dialog).not.toContainText("上游原始套餐");
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
  await page.screenshot({
    path: "test-artifacts/client-card-columns.png",
    fullPage: true,
  });
});
