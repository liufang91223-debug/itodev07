import { test, expect } from "@playwright/test";

// UI contract tests use simulated platform responses; no carrier credentials or real SIM calls.
test("移动账户配置保留已存密码，展示流量、状态和部分失败，手机页面无横向溢出", async ({
  page,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  const account = {
    id: 1,
    name: "模拟移动账户",
    supplier_id: 1,
    carrier_type: "移动",
    account_type: "运营商API",
    status: 1,
    api_enabled: 1,
    auth_method: "appid_password",
    api_app_code: "mock-app",
  };
  const saved: Record<string, unknown>[] = [];
  const queried: Record<string, unknown>[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "ui-test-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request(),
      path = new URL(request.url()).pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = {
        user: { name: "模拟管理员", role_code: "SUPER_ADMIN" },
        permissions: {},
      };
    else if (path.endsWith("/carrier-accounts/form-options"))
      data = {
        external_categories: [
          {
            code: "CMCC",
            name: "中国移动",
            handler: "CMCC",
            account_type: "运营商API",
            carrier_type: "移动",
            status: 1,
          },
          {
            code: "CMTE",
            name: "中国电信",
            handler: "CMTE",
            account_type: "运营商API",
            carrier_type: "电信",
            status: 1,
          },
        ],
        suppliers: [{ id: 1, name: "模拟供应商", status: 1 }],
      };
    else if (path.endsWith("/cmcc/accounts/1/query")) {
      const body = request.postDataJSON();
      queried.push(body);
      data = {
        iccid: body.iccid,
        reading: {
          carrier_card_status: "停机",
          carrier_status_changed_at: "2026-11-30T15:30:45",
          ...(queried.length === 1 ? { flow_used: 12.34 } : {}),
        },
        errors:
          queried.length === 1 ? {} : { usage: "运营商查询失败（12000）" },
        complete: queried.length === 1,
        synced: !!body.sync,
      };
    } else if (path.endsWith("/carrier-accounts/1")) {
      if (request.method() === "PUT") {
        saved.push(request.postDataJSON());
        data = { id: 1 };
      } else
        data = {
          ...account,
          api_password_configured: true,
          api_access_key_configured: false,
          api_secret_key_configured: false,
        };
    } else if (path.endsWith("/cmcc/accounts")) data = [account];
    else if (path.endsWith("/carrier-accounts")) {
      await route.fulfill({
        json: { code: 0, items: [account], total: 1, page: 1, size: 20 },
      });
      return;
    } else {
      await route.fulfill({
        status: 404,
        json: { code: 2001, message: `Unexpected test API: ${path}` },
      });
      return;
    }
    await route.fulfill({ json: { code: 0, message: "success", data } });
  });
  await page.goto("/admin/carrier-accounts");
  await expect(
    page.getByRole("heading", { name: "中国移动接入与查询" }),
  ).toBeVisible();
  const queryFields = page.locator(".cmcc-query-fields");
  const controls = queryFields.locator("select, input");
  await expect(controls.nth(0)).toHaveAccessibleName(/^移动账户/);
  await expect(controls.nth(1)).toHaveAccessibleName(/^查询内容/);
  await expect(controls.nth(2)).toHaveAccessibleName("测试卡 ICCID");
  const layout = await controls.evaluateAll((elements) =>
    elements.map((element) => {
      const { bottom, width } = element.getBoundingClientRect();
      return { bottom, width };
    }),
  );
  expect(new Set(layout.map(({ bottom }) => bottom)).size).toBe(1);
  expect(layout[0]!.width).toBeLessThanOrEqual(280);
  expect(layout[1]!.width).toBeLessThanOrEqual(136);
  expect(layout[2]!.width).toBe(250);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(
    await queryFields.evaluate(
      (element) => element.scrollWidth <= element.clientWidth,
    ),
  ).toBe(true);
  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.getByRole("button", { name: "配置账户", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByRole("textbox", { name: /^查询密码/ })).toHaveValue(
    "",
  );
  await expect(dialog).toContainText("已配置，留空保留现有密码");
  await dialog.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(saved).toHaveLength(1);
  expect(saved[0].api_password).toBe("");
  await page.getByLabel("测试卡 ICCID").fill("89860000000000000001");
  await page.getByRole("button", { name: "查询移动接口", exact: true }).click();
  await expect(page.locator(".cmcc-result")).toContainText("12.34 MB");
  await expect(page.locator(".cmcc-result")).toContainText("停机");
  await expect(page.locator(".cmcc-result")).toContainText(
    "2026-11-30 15:30:45",
  );
  expect(queried[0]).toEqual({
    iccid: "89860000000000000001",
    query: "both",
    sync: false,
  });
  await page.getByRole("checkbox", { name: /将成功查询的数据同步/ }).check();
  await expect(page.locator(".cmcc-result")).toHaveCount(0);
  await page.getByRole("button", { name: "查询移动接口", exact: true }).click();
  await expect(page.locator(".cmcc-result")).toContainText(
    "流量：运营商查询失败",
  );
  await expect(page.locator(".cmcc-result")).toContainText(
    "成功查询的数据已同步",
  );
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({
    path: "test-artifacts/cmcc-mobile.png",
    fullPage: true,
    animations: "disabled",
  });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  await page.getByRole("button", { name: "新增", exact: true }).click();
  await dialog.getByLabel("鉴权方式").selectOption("ak_sk");
  await expect(dialog.getByLabel("Access Key", { exact: true })).toBeVisible();
  await expect(dialog.getByLabel("Secret Key", { exact: true })).toBeVisible();
  await dialog.getByRole("button", { name: "取消", exact: true }).click();
  expect(errors).toEqual([]);
});

test("只有查看权限的管理员不能配置或触发移动查询", async ({ page }) => {
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "viewer-test-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me"))
      await route.fulfill({
        json: {
          code: 0,
          data: {
            user: { name: "查看用户", role_code: "VIEWER" },
            permissions: { "/carrier_accounts": { view: true } },
          },
        },
      });
    else if (path.endsWith("/cmcc/accounts"))
      await route.fulfill({
        json: { code: 0, data: [{ id: 1, name: "模拟账户", api_enabled: 1 }] },
      });
    else
      await route.fulfill({
        json: { code: 0, items: [], total: 0, page: 1, size: 20 },
      });
  });
  await page.goto("/admin/carrier-accounts");
  await expect(page.getByRole("combobox", { name: /^移动账户/ })).toHaveValue(
    "1",
  );
  await expect(
    page.getByRole("button", { name: "查询移动接口", exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "配置账户", exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "新增", exact: true }),
  ).toHaveCount(0);
});
