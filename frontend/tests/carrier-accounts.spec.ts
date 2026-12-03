import { test, expect } from "@playwright/test";

test("列表新增运营商账户、下拉关联供应商并维护两类凭据，编辑留空保留密码", async ({
  page,
}) => {
  let record: Record<string, any> | null = null;
  const saved: Record<string, any>[] = [];
  const suppliers = Array.from({ length: 26 }, (_, i) => ({
    id: i + 1,
    name: `测试供应商${i + 1}`,
    status: 1,
  }));
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "carrier-test-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request(),
      path = new URL(request.url()).pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = {
        user: { name: "账户维护员", role_code: "OPERATOR" },
        permissions: {
          "/carrier_accounts": { view: true, create: true, edit: true },
        },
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
        suppliers,
      };
    else if (request.method() === "POST" || request.method() === "PUT") {
      const payload = request.postDataJSON();
      saved.push(payload);
      record = {
        ...record,
        ...payload,
        id: 1,
        supplier_name: suppliers.find((s) => s.id === payload.supplier_id)
          ?.name,
      };
      for (const key of [
        "platform_password",
        "api_password",
        "api_access_key",
        "api_secret_key",
      ]) {
        record[`${key}_configured`] =
          !!payload[key] || !!record[`${key}_configured`];
        delete record[key];
      }
      data = { id: 1 };
    } else if (path.endsWith("/carrier-accounts/1")) data = record;
    else if (path.endsWith("/cmcc/accounts"))
      data = record && record.carrier_type === "移动" ? [record] : [];
    else if (path.endsWith("/carrier-accounts")) {
      await route.fulfill({
        json: { code: 0, items: record ? [record] : [], total: record ? 1 : 0 },
      });
      return;
    } else {
      await route.fulfill({
        status: 404,
        json: { code: 2001, message: `Unexpected API: ${path}` },
      });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/carrier-accounts");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "新增运营商账户" });
  await expect(dialog).toBeVisible();
  await dialog.getByRole("textbox", { name: /^账户名称/ }).fill("测试移动账户");
  const supplierSelect = dialog.getByRole("combobox", { name: /^所属供应商/ });
  await expect(supplierSelect.locator("option")).toHaveCount(27);
  await supplierSelect.selectOption({ label: "测试供应商26" });
  await dialog
    .getByLabel("运营商平台账号", { exact: true })
    .fill("mock-portal-user");
  await dialog.getByLabel(/^运营商平台密码/).fill("mock-portal-pass");
  await dialog
    .getByRole("combobox", { name: "接口调用", exact: true })
    .selectOption("1");
  await dialog
    .getByLabel("查询账号（AppID）", { exact: true })
    .fill("mock-query-app");
  await dialog.getByLabel(/^查询密码/).fill("mock-query-pass");
  await dialog.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(saved[0]).toMatchObject({
    supplier_id: 26,
    carrier_type: "移动",
    platform_account: "mock-portal-user",
    platform_password: "mock-portal-pass",
    api_app_code: "mock-query-app",
    api_password: "mock-query-pass",
  });
  const row = page.locator("tbody tr").filter({ hasText: "测试移动账户" });
  await expect(row).toContainText("测试供应商26");
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  const edit = page.getByRole("dialog", { name: "编辑运营商账户" });
  await expect(edit.getByRole("combobox", { name: /^所属供应商/ })).toHaveValue(
    "26",
  );
  await expect(edit.getByLabel(/^运营商平台密码/)).toHaveValue("");
  await expect(edit.getByLabel(/^查询密码/)).toHaveValue("");
  await expect(edit).toContainText("已配置，留空保留现有密码。");
  await edit.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(edit).not.toBeVisible();
  expect(saved[1].platform_password).toBe("");
  expect(saved[1].api_password).toBe("");
  await expect(page.getByRole("combobox", { name: /^移动账户/ })).toHaveValue(
    "1",
  );
});

test("电信采用AK/SK，无供应商时提示维护且不能提交", async ({ page }) => {
  let writes = 0;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "carrier-test-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (route.request().method() !== "GET") writes++;
    if (path.endsWith("/auth/me"))
      await route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    else if (path.endsWith("/form-options"))
      await route.fulfill({ json: { code: 0, data: { suppliers: [] } } });
    else if (path.endsWith("/cmcc/accounts"))
      await route.fulfill({ json: { code: 0, data: [] } });
    else await route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/admin/carrier-accounts");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toContainText(
    "暂无供应商，请先在基础资料的“供应商”页面维护。",
  );
  await dialog.getByRole("textbox", { name: /^账户名称/ }).fill("测试电信账户");
  await dialog
    .getByRole("combobox", { name: /^运营商种类/ })
    .selectOption("电信");
  await expect(dialog.getByRole("combobox", { name: /^鉴权方式/ })).toHaveValue(
    "ak_sk",
  );
  await expect(
    dialog.getByRole("combobox", { name: /^鉴权方式/ }),
  ).toBeDisabled();
  await expect(dialog.getByLabel("Access Key", { exact: true })).toBeVisible();
  await dialog.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(dialog).toBeVisible();
  expect(writes).toBe(0);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
});
