import { test, expect, type Page } from "@playwright/test";

async function session(page: Page, permissions: Record<string, unknown>) {
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "pool-test-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/admin/auth/me", (route) =>
    route.fulfill({
      json: {
        code: 0,
        data: {
          user: { name: "流量池查看员", role_code: "OPERATOR" },
          permissions,
        },
      },
    }),
  );
}

const suppliers = [
  { id: 26, name: "已维护供应商" },
  { id: 27, name: "另一供应商" },
];
const accounts = [
  { id: 126, name: "移动查询账户", supplier_id: 26 },
  { id: 127, name: "联通查询账户", supplier_id: 27 },
];
const pools = Array.from({ length: 26 }, (_, index) => ({
  id: index + 1,
  name: `移动流量池${index + 1}`,
  pool_code: `CMCC-${index + 1}`,
  supplier_id: 26,
  supplier_name: suppliers[0]!.name,
  carrier_account_id: 126,
  carrier_account_name: accounts[0]!.name,
  capacity: 1024,
  oversell_ratio_book: 1.2,
  oversell_ratio_pool: 1,
  status: index === 0 ? "已停用" : "正常",
  monthly_limit: 1,
  billing_mode: "预付",
  billing_rule: "自然月",
  card_count: 21,
  operator_usage: 15,
  customer_usage: 12.66,
}));

test("按名称筛选、分页查看详情和池内卡片，导出当前全部筛选结果", async ({
  page,
}) => {
  const queries: URL[] = [],
    exports: URL[] = [];
  let writes = 0;
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      url = new URL(req.url()),
      path = url.pathname;
    if (req.method() !== "GET") writes++;
    if (path.endsWith("/carrier-traffic-pools/filter-options"))
      return route.fulfill({
        json: { code: 0, data: { suppliers, accounts } },
      });
    if (path.endsWith("/carrier-traffic-pools/export-data")) {
      exports.push(url);
      return route.fulfill({
        json: { code: 0, data: [{ name: "移动流量池26" }] },
      });
    }
    if (/\/carrier-traffic-pools\/\d+\/cards$/.test(path)) {
      queries.push(url);
      const records = Array.from({ length: 21 }, (_, index) => ({
        id: index + 1,
        iccid: `89860000000000000${String(index).padStart(3, "0")}`,
        msisdn: `10640${index}`,
        flow_used: 15,
        customer_flow_used: 12.66,
        status: "active",
      }));
      const filtered = records.filter(
        (r) =>
          !url.searchParams.get("keyword") ||
          r.iccid.includes(url.searchParams.get("keyword")!) ||
          r.msisdn.includes(url.searchParams.get("keyword")!),
      );
      const offset = (Number(url.searchParams.get("page")) - 1) * 20;
      return route.fulfill({
        json: {
          code: 0,
          items: filtered.slice(offset, offset + 20),
          total: filtered.length,
        },
      });
    }
    if (/\/carrier-traffic-pools\/\d+$/.test(path))
      return route.fulfill({
        json: {
          code: 0,
          data: pools.find((p) => p.id === Number(path.split("/").at(-1))),
        },
      });
    if (path.endsWith("/carrier-traffic-pools")) {
      queries.push(url);
      const q = url.searchParams;
      const filtered = pools.filter(
        (p) =>
          (!q.get("keyword") ||
            `${p.name} ${p.pool_code}`.includes(q.get("keyword")!)) &&
          (!q.get("status") || p.status === q.get("status")) &&
          (!q.get("supplier_id") ||
            p.supplier_id === Number(q.get("supplier_id"))) &&
          (!q.get("carrier_account_id") ||
            p.carrier_account_id === Number(q.get("carrier_account_id"))),
      );
      const size = Number(q.get("size")),
        offset = (Number(q.get("page")) - 1) * size;
      return route.fulfill({
        json: {
          code: 0,
          items: filtered.slice(offset, offset + size),
          total: filtered.length,
        },
      });
    }
    return route.fulfill({
      status: 403,
      json: { code: 1003, message: "无其他模块权限" },
    });
  });
  await session(page, {
    "/carrier_traffic_pools": { view: true, export: true },
  });
  await page.goto("/admin/carrier-traffic-pools");
  await expect(
    page.getByRole("link", { name: "运营商流量池", exact: true }),
  ).toBeVisible();
  await expect(
    page
      .getByRole("combobox", { name: "供应商", exact: true })
      .locator("option"),
  ).toHaveCount(3);
  const table = page.getByRole("table", { name: "运营商流量池列表" });
  await expect(table.locator("tbody tr")).toHaveCount(20);
  await expect(table.locator(".status-badge").first()).toHaveText("已停用");
  await expect(table.locator(".status-badge").first()).toHaveClass(/negative/);
  await expect(table).toContainText("移动查询账户");
  await page.getByRole("button", { name: "下一页", exact: true }).click();
  await expect(table.locator("tbody tr")).toHaveCount(6);
  await expect(
    page.locator(".page-heading").getByRole("button", { name: "列设置" }),
  ).toBeVisible();
  await expect(
    page.locator(".data-panel > .column-table-tools-host"),
  ).toHaveCount(0);
  await table
    .getByRole("button", { name: "移动流量池26", exact: true })
    .click();
  const dialog = page.getByRole("dialog", { name: "运营商流量池详情" });
  await expect(dialog).toContainText("已维护供应商");
  await expect(dialog).toContainText("自然月");
  await expect(dialog.locator(".detail-grid .status-badge")).toHaveText("正常");
  const cards = dialog.getByRole("table", { name: "池内卡片列表" });
  await expect(cards.locator("tbody tr")).toHaveCount(20);
  await expect(
    cards.locator("tbody tr").first().locator(".status-badge"),
  ).toHaveText(["在用", "—"]);
  await dialog.getByRole("button", { name: "卡片下一页" }).click();
  await expect(cards.locator("tbody tr")).toHaveCount(1);
  await dialog.getByRole("textbox", { name: "搜索池内卡片" }).fill("106400");
  await dialog.getByRole("button", { name: "查询卡片" }).click();
  await expect(cards).toContainText("106400");
  expect(queries.at(-1)!.searchParams.get("page")).toBe("1");
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();

  await page
    .getByRole("combobox", { name: "供应商", exact: true })
    .selectOption({ label: "已维护供应商" });
  await expect(table.locator("tbody tr")).toHaveCount(20);
  await page
    .getByRole("combobox", { name: "运营商账户", exact: true })
    .selectOption({ label: "移动查询账户" });
  await page
    .getByRole("combobox", { name: "状态", exact: true })
    .selectOption("正常");
  await page.getByRole("textbox", { name: "搜索流量池" }).fill("CMCC-26");
  await page.getByRole("button", { name: "查询", exact: true }).click();
  await expect(table.locator("tbody tr")).toHaveCount(1);
  expect(queries.at(-1)!.searchParams.get("supplier_id")).toBe("26");
  expect(queries.at(-1)!.searchParams.get("carrier_account_id")).toBe("126");
  expect(queries.at(-1)!.searchParams.get("status")).toBe("正常");
  // Unsaved text edits must not silently change the exported selection.
  await page.getByRole("textbox", { name: "搜索流量池" }).fill("not-applied");
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "导出数据" }).click();
  await download;
  expect(exports[0]!.searchParams.get("keyword")).toBe("CMCC-26");
  expect(exports[0]!.searchParams.has("page")).toBe(false);
  await page.getByRole("button", { name: "重置", exact: true }).click();
  await expect(table.locator("tbody tr")).toHaveCount(20);
  expect(queries.at(-1)!.searchParams.has("supplier_id")).toBe(false);
  expect(writes).toBe(0);
});

test("运营商账户入口携带账户筛选，流量池查看权限独立且不显示导出", async ({
  page,
}) => {
  const listReads: URL[] = [];
  await page.route("**/api/v1/**", (route) => {
    const url = new URL(route.request().url()),
      path = url.pathname;
    if (path.endsWith("/carrier-accounts"))
      return route.fulfill({
        json: {
          code: 0,
          items: [
            {
              id: 126,
              name: "移动查询账户",
              supplier_name: "已维护供应商",
              carrier_type: "移动",
            },
          ],
          total: 1,
        },
      });
    if (path.endsWith("/cmcc/accounts"))
      return route.fulfill({ json: { code: 0, data: [] } });
    if (path.endsWith("/filter-options"))
      return route.fulfill({
        json: { code: 0, data: { suppliers, accounts } },
      });
    if (path.endsWith("/carrier-traffic-pools")) {
      listReads.push(url);
      return route.fulfill({ json: { code: 0, items: [pools[0]], total: 1 } });
    }
    return route.fulfill({
      status: 403,
      json: { code: 1003, message: "无其他模块权限" },
    });
  });
  await session(page, {
    "/carrier_accounts": { view: true },
    "/carrier_traffic_pools": { view: true },
  });
  await page.goto("/admin/carrier-accounts");
  await page.getByRole("link", { name: "流量池", exact: true }).click();
  await expect(page).toHaveURL(
    /carrier-traffic-pools\?carrier_account_id=126$/,
  );
  await expect(
    page.getByRole("combobox", { name: "运营商账户", exact: true }),
  ).toHaveValue("126");
  await expect(page.getByRole("button", { name: "导出数据" })).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "新增", exact: true }),
  ).toHaveCount(0);
  expect(listReads[0]!.searchParams.get("carrier_account_id")).toBe("126");
});

test("筛选与详情失败可重试，空数据和手机布局可用", async ({ page }) => {
  let optionAttempts = 0,
    listAttempts = 0,
    detailAttempts = 0;
  await page.route("**/api/v1/**", (route) => {
    const path = new URL(route.request().url()).pathname;
    const failure = () =>
      route.fulfill({
        status: 503,
        json: { code: 5000, message: "临时读取失败" },
      });
    if (path.endsWith("/filter-options")) {
      if (optionAttempts++ === 0) return failure();
      return route.fulfill({
        json: { code: 0, data: { suppliers, accounts } },
      });
    }
    if (path.endsWith("/cards"))
      return route.fulfill({ json: { code: 0, items: [], total: 0 } });
    if (/\/carrier-traffic-pools\/\d+$/.test(path)) {
      if (detailAttempts++ === 0) return failure();
      return route.fulfill({ json: { code: 0, data: pools[0] } });
    }
    if (path.endsWith("/carrier-traffic-pools")) {
      if (listAttempts++ === 0) return failure();
      return route.fulfill({ json: { code: 0, items: [pools[0]], total: 1 } });
    }
    return route.fulfill({
      status: 403,
      json: { code: 1003, message: "无其他模块权限" },
    });
  });
  await session(page, { "/carrier_traffic_pools": { view: true } });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/admin/carrier-traffic-pools");
  await expect(
    page.getByText("流量池加载失败，请重试", { exact: true }),
  ).toBeVisible();
  await page.getByRole("button", { name: "重试", exact: true }).click();
  await expect(
    page
      .getByRole("combobox", { name: "供应商", exact: true })
      .locator("option"),
  ).toHaveCount(3);
  await page.getByRole("button", { name: "查询", exact: true }).click();
  await page.getByRole("button", { name: "移动流量池1", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByRole("alert")).toContainText("临时读取失败");
  await dialog.getByRole("button", { name: "重试详情" }).click();
  await expect(dialog).toContainText("已维护供应商");
  await expect(dialog).toContainText("暂无匹配的池内卡片。");
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
});

test("无查看权限时隐藏菜单并阻止发起查询", async ({ page }) => {
  let poolReads = 0;
  await page.route("**/api/v1/**", (route) => {
    if (route.request().url().includes("carrier-traffic-pools")) poolReads++;
    return route.fulfill({
      status: 403,
      json: { code: 1003, message: "禁止访问" },
    });
  });
  await session(page, { "/carrier_accounts": { view: true } });
  await page.goto("/admin/carrier-traffic-pools");
  await expect(page.getByText("当前账号没有此页面的访问权限")).toBeVisible();
  await expect(
    page.getByRole("link", { name: "运营商流量池", exact: true }),
  ).toHaveCount(0);
  expect(poolReads).toBe(0);
});

for (const excel of [false, true]) {
  test(`管理员可以${excel ? "导入 Excel" : "手动勾选"}批量入池和出池`, async ({
    page,
  }) => {
    await page.route("**/api/v1/**", (route) =>
      route.fulfill({
        status: 403,
        json: { code: 1003, message: "无其他模块权限" },
      }),
    );
    await session(page, {
      "/carrier_traffic_pools": { view: true, edit: true },
    });
    const pool = pools[1]!;
    const cards = [
      { id: 41, iccid: "89860000000000000041", status: "inventory" },
      { id: 42, iccid: "89860000000000000042", status: "inventory" },
    ];
    let bound = false;
    await page.route(
      /\/api\/v1\/admin\/carrier-traffic-pools(?:[/?]|$)/,
      async (route) => {
        const path = new URL(route.request().url()).pathname;
        const endpoint = path.split("/").at(-1);
        if (endpoint === "filter-options")
          return route.fulfill({
            json: { code: 0, data: { suppliers, accounts } },
          });
        if (endpoint === "membership-import") {
          expect(new URL(route.request().url()).searchParams.get("bind")).toBe(
            String(!bound),
          );
          expect(route.request().headers()["content-type"]).toContain(
            "multipart/form-data",
          );
          return route.fulfill({
            json: { code: 0, data: { card_ids: [41, 42] } },
          });
        }
        if (endpoint === "bind-cards" || endpoint === "unbind-cards") {
          expect(route.request().postDataJSON()).toEqual({
            card_ids: [41, 42],
          });
          bound = endpoint === "bind-cards";
          return route.fulfill({ json: { code: 0, data: { affected: 2 } } });
        }
        if (endpoint === "cards" || endpoint === "available-cards") {
          const items = (endpoint === "cards" ? bound : !bound) ? cards : [];
          return route.fulfill({
            json: { code: 0, items, total: items.length },
          });
        }
        const row = { ...pool, card_count: bound ? 2 : 0 };
        if (endpoint === String(pool.id))
          return route.fulfill({ json: { code: 0, data: row } });
        return route.fulfill({ json: { code: 0, items: [row], total: 1 } });
      },
    );
    await page.goto("/admin/carrier-traffic-pools");
    await page.getByRole("button", { name: pool.name, exact: true }).click();
    const dialog = page.getByRole("dialog", { name: "运营商流量池详情" });
    await dialog.getByRole("button", { name: "批量入池" }).click();
    const file = {
      name: "cards.xlsx",
      mimeType:
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      buffer: Buffer.from("test"),
    };
    if (excel) {
      await dialog.getByLabel("导入入池 Excel").setInputFiles(file);
      await expect(dialog).toContainText("已匹配 2 张卡片");
      expect(bound).toBe(false);
    } else {
      await dialog.getByRole("checkbox", { name: "选择本页卡片" }).check();
      await dialog.getByRole("button", { name: "提交入池" }).click();
    }
    await dialog.getByRole("button", { name: "确认入池" }).click();
    await expect(dialog).toContainText("已入池 2 张卡片");
    if (excel) {
      await dialog.getByLabel("导入出池 Excel").setInputFiles(file);
      await expect(dialog).toContainText("已匹配 2 张卡片");
      expect(bound).toBe(true);
    } else {
      await dialog.getByRole("checkbox", { name: "选择本页卡片" }).check();
      await dialog.getByRole("button", { name: "批量出池" }).click();
    }
    await dialog.getByRole("button", { name: "确认出池" }).click();
    await expect(dialog).toContainText("已出池 2 张卡片");
    await expect(dialog).toContainText("暂无匹配的池内卡片");
  });
}
