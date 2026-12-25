import { test, expect } from "@playwright/test";
test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "parity-products-test");
    sessionStorage.setItem("iot_area", "admin");
  });
});

test("运营商原件筛选、资费ID保留、按当前条件导出Excel", async ({ page }) => {
  const product = {
    id: 11,
    name: "移动原件",
    share_type: "单卡",
    billing_mode: "预付",
    billing_rule: "单档位计费",
    capacity: 1024,
    service_cycle_type: "自然月",
    service_cycle_value: 1,
    status: 1,
  };
  const writes: any[] = [],
    queries: URL[] = [];
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      url = new URL(req.url()),
      path = url.pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: {
            user: { role_code: "OPERATOR" },
            permissions: {
              "/base_carrier_products": {
                view: true,
                edit: true,
                export: true,
              },
            },
          },
        },
      });
    if (path.endsWith("/export")) {
      writes.push(req.postDataJSON());
      return route.fulfill({
        contentType:
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        body: Buffer.from("workbook verified by database test"),
      });
    }
    if (req.method() === "PUT") {
      writes.push(req.postDataJSON());
      return route.fulfill({ json: { code: 0, data: { id: 11 } } });
    }
    if (path.endsWith("/11"))
      return route.fulfill({
        json: {
          code: 0,
          data: {
            ...product,
            tiers: [
              {
                id: 81,
                period_count: 1,
                price: 10,
                function_fee: null,
                overspeed_fee: null,
                overspeed_unit: null,
              },
            ],
          },
        },
      });
    queries.push(url);
    return route.fulfill({ json: { code: 0, items: [product], total: 1 } });
  });
  await page.goto("/admin/base-carrier-products");
  await page
    .getByRole("combobox", { name: "共享属性筛选" })
    .selectOption("单卡");
  await expect
    .poll(() => queries.at(-1)?.searchParams.get("share_type"))
    .toBe("单卡");
  await page.getByRole("button", { name: "维护资费", exact: true }).click();
  const dialog = page.getByRole("dialog", {
    name: "移动原件 · 资费档位",
    exact: true,
  });
  await expect(
    dialog.getByLabel("套餐价格（元）", { exact: true }),
  ).toHaveValue("10");
  await dialog.getByLabel("套餐价格（元）", { exact: true }).fill("12.50");
  await dialog.getByRole("button", { name: "保存配置", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(writes[0].tiers[0]).toMatchObject({ id: 81, price: 12.5 });
  await page.getByRole("button", { name: "更多查询", exact: true }).click();
  await page.getByRole("combobox", { name: "状态筛选" }).selectOption("1");
  await page
    .getByRole("dialog", { name: "更多查询", exact: true })
    .getByRole("button", { name: "查询", exact: true })
    .click();
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: /导出/ }).click();
  expect((await download).suggestedFilename()).toMatch(/\.xlsx$/);
  expect(writes[1]).toMatchObject({ status: "1" });
  await page.getByRole("button", { name: "编辑", exact: true }).click();
  const editor = page.getByRole("dialog", {
    name: "编辑运营商套餐",
    exact: true,
  });
  await editor.getByRole("combobox", { name: /^计费规则/ }).selectOption("");
  await editor.getByLabel(/^服务周期数量/).fill("");
  await editor.getByRole("button", { name: "确认保存", exact: true }).click();
  await expect(editor).not.toBeVisible();
  expect(writes[2]).toMatchObject({
    billing_rule: null,
    service_cycle_value: null,
  });
});

test("账户绑定、独立资费、批量状态与删除确认、历史", async ({ page }) => {
  const account = {
    id: 2,
    name: "移动账户",
    carrier_type: "移动",
    status: 1,
    supplier_name: "供应商",
  };
  let binding: any = null;
  const writes: { path: string; body: any }[] = [];
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: {
            user: { role_code: "OPERATOR" },
            permissions: { "/carrier_accounts": { view: true, edit: true } },
          },
        },
      });
    if (path.endsWith("/cmcc/accounts"))
      return route.fulfill({ json: { code: 0, data: [account] } });
    if (path.endsWith("/carrier-accounts"))
      return route.fulfill({ json: { code: 0, items: [account], total: 1 } });
    if (path.endsWith("/available-for-import"))
      return route.fulfill({
        json: {
          code: 0,
          items: [
            { id: 11, name: "待导入原件", already_bound: 0 },
            { id: 12, name: "已绑定原件", already_bound: 1 },
          ],
          total: 2,
        },
      });
    if (req.method() !== "GET") {
      const body = req.postDataJSON();
      writes.push({ path, body });
      if (path.endsWith("/batch-import"))
        binding = {
          id: 21,
          name: "待导入原件",
          product_id: 11,
          status: 1,
          tiers: [],
        };
      else if (path.endsWith("/batch-toggle-status"))
        binding.status = body.status;
      else if (req.method() === "DELETE" && path.endsWith("/products/21"))
        binding = null;
      else binding = { ...binding, ...body };
      return route.fulfill({
        json: { code: 0, data: { imported: 1, skipped: 0 } },
      });
    }
    if (path.endsWith("/products/21"))
      return route.fulfill({ json: { code: 0, data: binding } });
    if (path.endsWith("/logs"))
      return route.fulfill({
        json: {
          code: 0,
          items: [
            {
              id: 1,
              operator: "测试人员",
              action: "更新套餐",
              detail: "已维护独立资费",
            },
          ],
          total: 1,
        },
      });
    if (path.endsWith("/products"))
      return route.fulfill({
        json: {
          code: 0,
          items: binding ? [binding] : [],
          total: binding ? 1 : 0,
        },
      });
    return route.fulfill({
      status: 404,
      json: { message: `Unexpected API ${path}` },
    });
  });
  await page.goto("/admin/carrier-accounts");
  await page
    .getByRole("button", { name: "账户套餐、卡片与历史", exact: true })
    .click();
  const parent = page.getByRole("dialog", {
    name: "移动账户 · 账户套餐、卡片与历史",
    exact: true,
  });
  await parent
    .getByRole("button", { name: "导入通用套餐", exact: true })
    .click();
  const importing = page.getByRole("dialog", {
    name: "导入已维护的运营商通用套餐",
    exact: true,
  });
  await expect(
    importing.getByRole("checkbox", { name: "选择 已绑定原件", exact: true }),
  ).toBeDisabled();
  await importing
    .getByRole("checkbox", { name: "选择 待导入原件", exact: true })
    .check();
  await importing
    .getByRole("button", { name: "确认导入", exact: true })
    .click();
  await expect(importing).not.toBeVisible();
  expect(writes[0].body).toEqual({ base_product_ids: [11] });
  await parent.getByRole("button", { name: "配置与资费", exact: true }).click();
  const pricing = page.getByRole("dialog", {
    name: "待导入原件 · 账户套餐配置",
    exact: true,
  });
  await expect(pricing).toContainText("暂无资费档位");
  await pricing
    .getByRole("combobox", { name: /^流量属性/ })
    .selectOption("定向流量");
  await pricing
    .getByRole("button", { name: "添加资费档位", exact: true })
    .click();
  await pricing.getByLabel("周期数量", { exact: true }).fill("3");
  await pricing.getByLabel("套餐价格（元）", { exact: true }).fill("18.50");
  await pricing.getByRole("button", { name: "保存配置", exact: true }).click();
  await expect(pricing).not.toBeVisible();
  expect(writes[1].body).toMatchObject({
    traffic_attribute: "定向流量",
    tiers: [{ period_count: 3, price: 18.5 }],
  });
  await parent
    .getByRole("checkbox", { name: "选择账户套餐 待导入原件", exact: true })
    .check();
  await parent.getByRole("button", { name: "批量失效", exact: true }).click();
  await expect(parent.locator("tbody")).toContainText("无效");
  expect(writes[2].body).toEqual({ ids: [21], status: 0 });
  await parent
    .getByRole("checkbox", { name: "选择账户套餐 待导入原件", exact: true })
    .check();
  await parent.getByRole("button", { name: "移除绑定", exact: true }).click();
  const confirmation = page.getByRole("alertdialog", {
    name: "确认删除",
    exact: true,
  });
  await confirmation.getByRole("button", { name: "取消", exact: true }).click();
  expect(writes).toHaveLength(3);
  await parent.getByRole("button", { name: "移除绑定", exact: true }).click();
  await confirmation.getByRole("button", { name: /确认删除/ }).click();
  await expect(parent).toContainText("暂无账户套餐");
  expect(writes[3].path).toMatch(/\/products\/21$/);
  expect(writes[3].body).toBeNull();
  await parent.getByRole("button", { name: "操作历史", exact: true }).click();
  await expect(parent).toContainText("已维护独立资费");
});

test("资费读取失败时禁止提交，避免覆盖档位", async ({ page }) => {
  let writes = 0;
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    if (req.method() !== "GET") writes++;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    if (path.endsWith("/11"))
      return route.fulfill({ status: 503, json: { message: "资费读取失败" } });
    return route.fulfill({
      json: { code: 0, items: [{ id: 11, name: "原件" }], total: 1 },
    });
  });
  await page.goto("/admin/base-carrier-products");
  await page.getByRole("button", { name: "维护资费", exact: true }).click();
  const dialog = page.getByRole("dialog", {
    name: "原件 · 资费档位",
    exact: true,
  });
  await expect(dialog.getByRole("alert")).toContainText("资费读取失败");
  await expect(
    dialog.getByRole("button", { name: "保存配置", exact: true }),
  ).toBeDisabled();
  expect(writes).toBe(0);
});

test("账户卡片区分库存、业务和运营商状态，导出沿用筛选", async ({ page }) => {
  const queries: URL[] = [];
  await page.route("**/api/v1/**", async (route) => {
    const url = new URL(route.request().url()),
      path = url.pathname;
    const account = {
      id: 2,
      name: "移动账户",
      carrier_type: "移动",
      status: 1,
    };
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    if (path.endsWith("/cmcc/accounts"))
      return route.fulfill({ json: { code: 0, data: [account] } });
    if (path.endsWith("/carrier-accounts"))
      return route.fulfill({ json: { code: 0, items: [account], total: 1 } });
    if (path.includes("/sim-cards")) {
      queries.push(url);
      if (path.endsWith("/export"))
        return route.fulfill({
          contentType: "text/csv",
          body: "ICCID,库存状态,运营商状态\r\n89860000000000000001,在库,运营商已激活\r\n",
        });
      return route.fulfill({
        json: {
          code: 0,
          items: [
            {
              id: 5,
              iccid: "89860000000000000001",
              status: "在库",
              card_status: "active",
              carrier_status: "运营商已激活",
              carrier_product_name: "账户资费",
              activation_time: "2026-12-01T13:14:15",
            },
          ],
          total: 1,
        },
      });
    }
    return route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/admin/carrier-accounts");
  await page
    .getByRole("button", { name: "账户套餐、卡片与历史", exact: true })
    .click();
  const dialog = page.getByRole("dialog", {
    name: "移动账户 · 账户套餐、卡片与历史",
    exact: true,
  });
  await dialog.getByRole("button", { name: "账户卡片", exact: true }).click();
  await expect(
    dialog.getByRole("cell", { name: "运营商已激活", exact: true }),
  ).toBeVisible();
  await expect(
    dialog.getByRole("cell", { name: "已激活", exact: true }),
  ).toBeVisible();
  await dialog
    .getByRole("textbox", { name: "查询号码", exact: true })
    .fill("898600");
  await dialog
    .getByRole("combobox", { name: "库存状态", exact: true })
    .selectOption("在库");
  await dialog
    .getByRole("combobox", { name: "卡片业务状态", exact: true })
    .selectOption("active");
  await dialog.getByRole("button", { name: "查询卡片", exact: true }).click();
  await expect
    .poll(() => queries.at(-1)?.searchParams.get("keyword"))
    .toBe("898600");
  const download = page.waitForEvent("download");
  await dialog
    .getByRole("button", { name: "导出账户卡片", exact: true })
    .click();
  expect((await download).suggestedFilename()).toBe("sim_cards_2.csv");
  expect(queries.at(-1)?.searchParams.get("status")).toBe("在库");
  expect(queries.at(-1)?.searchParams.get("card_status")).toBe("active");
  await dialog.getByRole("button", { name: "账户套餐", exact: true }).click();
  await expect(
    dialog.getByText("暂无账户套餐。", { exact: true }),
  ).toBeVisible();
});
