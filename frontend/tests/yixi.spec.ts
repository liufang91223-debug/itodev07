import { test, expect } from "@playwright/test";

test("上海伊息分类配置三项凭据、保存留空、查询目录与单卡预览", async ({
  page,
}) => {
  const category = {
    code: "SHANGHAI_YIXI",
    name: "上海伊息",
    handler: "SHANGHAI_YIXI",
    account_type: "第三方API",
    status: 1,
  };
  let account: Record<string, any> | null = null;
  const writes: Record<string, any>[] = [];
  const iccid = "898608A0000000000001";
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "fixture-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = {
        user: { role_code: "SUPER_ADMIN", name: "测试" },
        permissions: {},
      };
    else if (path.endsWith("/form-options"))
      data = {
        suppliers: [{ id: 8, name: "上海伊息供应商", status: 1 }],
        external_categories: [category],
      };
    else if (path.endsWith("/cmcc/accounts")) data = [];
    else if (path.endsWith("/carrier-accounts") && req.method() === "GET") {
      await route.fulfill({
        json: {
          code: 0,
          items: account ? [account] : [],
          total: account ? 1 : 0,
        },
      });
      return;
    } else if (
      path.endsWith("/carrier-accounts") ||
      path.endsWith("/carrier-accounts/51")
    ) {
      if (req.method() === "GET") data = account;
      else {
        const body = req.postDataJSON();
        writes.push(body);
        account = {
          ...account,
          ...body,
          id: 51,
          supplier_name: "上海伊息供应商",
          external_api_category_name: "上海伊息",
        };
        for (const key of [
          "api_access_key",
          "api_secret_key",
          "api_password",
        ]) {
          account[`${key}_configured`] =
            !!body[key] || !!account[`${key}_configured`];
          delete account[key];
        }
        data = { id: 51 };
      }
    } else if (path.endsWith("/queries/modes"))
      data = [
        "info",
        "status",
        "usage",
        "details",
        "package",
        "monthly",
        "daily",
      ];
    else if (
      path.endsWith("/queries/catalog") ||
      path.endsWith("/queries/jobs")
    )
      data = [];
    else if (path.endsWith("/supplier-catalog/packages"))
      data = [
        {
          pid: "13276",
          package_name: "移动30M",
          capacity_mb: "30.00",
          unitPrise: "5.00",
          type: "流量池",
        },
      ];
    else if (path.endsWith("/supplier-catalog/pools"))
      data = [
        {
          pid: "9",
          name: "测试池",
          capacity_mb: "300.00",
          usage_mb: "1.24",
          type: "组池",
        },
      ];
    else if (path.endsWith("/supplier-preview")) {
      expect(req.postDataJSON()).toEqual({ iccid });
      data = {
        iccid,
        synced: false,
        errors: {},
        reading: {
          msisdn: "1442000000001",
          imsi: "460130000000001",
          carrier_card_status: "已激活",
          flow_used: "1.24",
          carrier_package_name: "移动30M",
          carrier_expire_time: "2036-11-01T00:00:00",
        },
      };
    } else {
      await route.fulfill({
        status: 404,
        json: { code: 2001, message: `Unexpected API ${path}` },
      });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/carrier-accounts");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const form = page.getByRole("dialog", { name: "新增运营商账户" });
  await form
    .getByRole("textbox", { name: /^账户名称/ })
    .fill("上海伊息-SHYYWL");
  await form.getByRole("combobox", { name: /^所属供应商/ }).selectOption("8");
  await form
    .getByRole("combobox", { name: /^账户类型/ })
    .selectOption("第三方API");
  await expect(form.getByRole("combobox", { name: /^外部分类/ })).toHaveValue(
    category.code,
  );
  await expect(form.getByLabel(/^供应商 API 地址/)).toHaveValue(
    "http://global.anhuiyk.cn:8006",
  );
  await form
    .getByRole("combobox", { name: "接口调用", exact: true })
    .selectOption("1");
  await form.getByLabel(/^API_ID/).fill("fixture-id");
  await form.getByLabel(/^API_KEY/).fill("fixture-key");
  await form.getByLabel(/^API_PWD/).fill("fixture-password");
  await form.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(form).not.toBeVisible();
  expect(writes[0]).toMatchObject({
    account_type: "第三方API",
    external_api_category: category.code,
    api_adapter: category.code,
    auth_method: "ak_sk",
    api_access_key: "fixture-id",
    api_secret_key: "fixture-key",
    api_password: "fixture-password",
  });
  const row = page.locator("tbody tr").filter({ hasText: "上海伊息-SHYYWL" });
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  const edit = page.getByRole("dialog", { name: "编辑运营商账户" });
  for (const field of [/^API_ID/, /^API_KEY/, /^API_PWD/])
    await expect(edit.getByLabel(field)).toHaveValue("");
  await edit.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(edit).not.toBeVisible();
  expect(writes[1]).toMatchObject({
    api_access_key: "",
    api_secret_key: "",
    api_password: "",
  });
  await row
    .getByRole("button", { name: "接口调试与任务", exact: true })
    .click();
  const dialog = page.getByRole("dialog", { name: /接口调试与任务/ });
  await dialog
    .getByRole("button", { name: "查询供应商套餐", exact: true })
    .click();
  await expect(
    dialog.locator("tbody tr").filter({ hasText: "移动30M" }),
  ).toContainText("30.00");
  await dialog
    .getByRole("button", { name: "查询供应商流量池", exact: true })
    .click();
  await expect(
    dialog.locator("tbody tr").filter({ hasText: "测试池" }),
  ).toContainText("1.24");
  await dialog.getByLabel(/^供应商单卡预览/).fill(iccid);
  await dialog
    .getByRole("button", { name: "查询单卡预览", exact: true })
    .click();
  const preview = dialog.locator("tbody tr").filter({ hasText: iccid });
  await expect(preview).toContainText("1442000000001");
  await expect(preview).toContainText("460130000000001");
  await expect(preview.locator(".status-badge")).toHaveText("已激活");
});
