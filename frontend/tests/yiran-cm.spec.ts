import { expect, test } from "@playwright/test";

test("意然CM 使用服务端凭据并在独立入口预览 ICCID", async ({ page }) => {
  const category = {
    code: "YIRAN_CM",
    name: "意然CM",
    handler: "YIRAN_CM",
    account_type: "第三方API",
    status: 1,
  };
  const iccid = "89860476232D90349913";
  const account = {
    id: 52,
    name: "意然CM 测试账户",
    supplier_id: 8,
    api_enabled: 1,
    status: 1,
    carrier_type: "移动",
    account_type: category.account_type,
    api_adapter: category.handler,
    external_api_category: category.code,
    external_api_category_name: category.name,
    auth_method: "ak_sk",
  };
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "fixture-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    let data: unknown = [];
    if (path.endsWith("/auth/me"))
      data = {
        user: { role_code: "SUPER_ADMIN", name: "测试" },
        permissions: {},
      };
    else if (path.endsWith("/form-options"))
      data = {
        suppliers: [{ id: 8, name: "供应商", status: 1 }],
        external_categories: [category],
      };
    else if (path.endsWith("/carrier-accounts"))
      return route.fulfill({ json: { code: 0, items: [account], total: 1 } });
    else if (path.endsWith("/carrier-accounts/52")) data = account;
    else if (path.endsWith("/queries/modes"))
      data = ["info", "status", "usage", "both", "details"];
    else if (path.endsWith("/queries/supplier-preview")) {
      expect(request.postDataJSON()).toEqual({ iccid });
      data = {
        iccid,
        synced: false,
        errors: {},
        reading: { flow_used: "127.62" },
      };
    }
    return route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/carrier-accounts");
  const row = page.locator("tbody tr").filter({ hasText: account.name });
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  const editor = page.getByRole("dialog", { name: "编辑运营商账户" });
  await expect(editor.getByLabel(/^外部分类/)).toHaveValue(category.code);
  await expect(editor.getByText(/意然CM 使用服务端配置/)).toBeVisible();
  await expect(editor.getByLabel(/^供应商 API 地址/)).toHaveCount(0);
  await editor.getByRole("button", { name: "取消", exact: true }).click();
  await row
    .getByRole("button", { name: "接口调试与任务", exact: true })
    .click();
  const dialog = page.getByRole("dialog", { name: /接口调试与任务/ });
  await expect(
    dialog.getByRole("heading", { name: "意然CM 单卡联调" }),
  ).toBeVisible();
  await expect(
    dialog.getByRole("button", { name: "查询供应商套餐" }),
  ).toHaveCount(0);
  await dialog.getByLabel(/^供应商单卡预览/).fill(iccid);
  await dialog.getByRole("button", { name: "查询单卡预览" }).click();
  await expect(
    dialog.locator("tbody tr").filter({ hasText: iccid }),
  ).toContainText("127.62");
});
