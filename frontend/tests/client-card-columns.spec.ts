import { test, expect } from "@playwright/test";

test("客户端卡号展示指定字段及客户套餐数据，保留零值、单位和未知值", async ({
  page,
}) => {
  const card = {
    id: 1,
    agent_id: 1,
    status_changed_at: "2026-12-01T11:22:33",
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
          data: {
            user: { name: "测试客户", agent_level: 1, id: 1 },
            permissions: {},
          },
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
    } else if (new URL(route.request().url()).pathname.endsWith("/cards/1")) {
      await route.fulfill({
        json: {
          code: 0,
          data: {
            ...card,
            purchase_order: {
              order_no: "PO261204001",
              status: "已完成",
              unit_price: 1,
              quantity: 10,
            },
          },
        },
      });
    } else await route.fulfill({ json: { code: 0, data: [] } });
  });
  await page.goto("/client/cards");
  await expect(
    page.getByRole("button", { name: "批量修改备注" }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "修改备注", exact: true }),
  ).toHaveCount(0);
  const table = page.locator(".data-panel table");
  const headers = [
    "ICCID",
    "手机号码",
    "IMSI",
    "运营商",
    "当前持有单位",
    "套餐名称",
    "流量池",
    "套餐流量",
    "加油包",
    "SIM卡状态",
    "联网状态",
    "激活时间",
    "业务模式",
    "开通时间",
    "到期时间",
    "剩余周期",
    "本月已用流量",
    "当月剩余流量",
    "设备名称",
    "备注",
  ];
  await expect(table.locator("thead th")).toHaveText(["", ...headers]);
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
    "在用",
    "停机",
    "2026-12-01 11:22:33",
    "—",
    "2026-11-30 10:20:30",
    "—",
    "—",
    "—",
    "—",
    "—",
    "—",
  ]);
  await expect(rows.nth(1).locator("td").nth(8)).toHaveText("0.00 MB");
  await expect(rows.nth(1).locator("td").nth(9)).toHaveText("0.00 MB");
  await expect(rows.nth(1).locator("td").nth(12)).toHaveText("—");
  await expect(rows.first().locator(".status-badge")).toHaveText([
    "在用",
    "停机",
  ]);
  await expect(rows.first().locator(".holder-tag")).toHaveText(
    card.current_holder_name,
  );
  await expect(rows.nth(1).locator(".holder-tag")).toHaveCount(0);
  await table.getByRole("button", { name: card.iccid, exact: true }).click();
  const detail = page.locator(".client-card-detail");
  await expect(detail).toContainText("客户共享池");
  await expect(detail.locator(".holder-tag")).toHaveText(
    card.current_holder_name,
  );
  await expect(detail).toContainText("PO261204001");
  await expect(detail).not.toContainText("上游原始套餐");
  await detail.getByRole("button", { name: "返回卡片列表" }).click();
  await expect(table).toBeVisible();
  await page.screenshot({
    path: "test-artifacts/client-card-columns.png",
    fullPage: true,
  });
});

test("仅可测试卡显示右上角激活按钮且不会重复激活", async ({ page }) => {
  let active = false;
  let status = "库存";
  const card = {
    id: 31,
    agent_id: 7,
    current_holder_agent_id: 7,
    iccid: "89860000000000000031",
    status: "可测试",
    current_holder_name: "当前单位",
  };
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "fixture");
    sessionStorage.setItem("iot_area", "client");
  });
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: {
            user: { id: 7, name: "测试", agent_level: 1 },
            permissions: {},
          },
        },
      });
    if (path.endsWith("/activate")) {
      active = true;
      return route.fulfill({
        json: { code: 0, data: { id: 1, warnings: [] } },
      });
    }
    if (path.endsWith("/cards/31"))
      return route.fulfill({
        json: {
          code: 0,
          data: { ...card, status, manually_activated: active ? 1 : 0 },
        },
      });
    if (path.endsWith("/cards"))
      return route.fulfill({ json: { code: 0, items: [card], total: 1 } });
    return route.fulfill({
      json: {
        code: 0,
        data: { statuses: { pending: "待激活" }, carriers: [] },
      },
    });
  });
  await page.goto("/client/cards");
  await page.getByRole("button", { name: card.iccid }).click();
  const hero = page.locator(".detail-hero");
  await expect(hero).toContainText("库存");
  const activation = hero.getByRole("button", { name: "激活此卡片" });
  await expect(activation).toHaveCount(0);
  status = "可测试";
  await page.getByRole("button", { name: "刷新" }).click();
  await activation.click();
  await expect(page.getByRole("dialog")).toContainText(
    "立即激活平台内的客户卡",
  );
  await page.getByRole("button", { name: "确认激活" }).click();
  await expect(page.getByRole("button", { name: "激活此卡片" })).toHaveCount(0);
  await expect(page.getByRole("status")).toContainText("卡片已激活");
});

for (const level of [2, 3]) {
  test(`客户层级 ${level} 仅显示开放的菜单`, async ({ page }) => {
    await page.addInitScript(() => {
      sessionStorage.setItem("iot_token", "client-navigation-fixture");
      sessionStorage.setItem("iot_area", "client");
    });
    await page.route("**/api/v1/**", (route) => route.fulfill({
      json: {
        code: 0,
        items: [],
        total: 0,
        data: { user: { name: "测试客户", agent_level: level, id: 1 }, permissions: {} },
      },
    }));

    await page.goto("/client");
    await expect(page).toHaveURL(/\/client\/cards$/);
    const nav = page.getByRole("navigation", { name: "主导航" });
    const expected = level === 2 ? ["单位管理", "卡号管理"] : ["卡号管理"];
    await expect(nav.locator(".nav-group-toggle")).toHaveText(expected);
    await expect(nav.getByRole("link", { name: "工作台" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "批量修改卡片时间" })).toHaveCount(0);

    await page.goto("/client/products");
    await expect(page).toHaveURL(/\/client\/cards$/);
    await page.goto("/client/sub-units");
    await expect(page).toHaveURL(level === 2 ? /\/client\/sub-units$/ : /\/client\/cards$/);
  });
}
