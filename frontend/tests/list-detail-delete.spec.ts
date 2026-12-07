import { test, expect } from "@playwright/test";

for (const resource of ["agents", "contracting-parties", "business-persons", "suppliers"]) {
  test(`${resource} 的删除入口在详情中，列表名称可打开详情`, async ({ page }) => {
    const row = { id: 12, name: "测试名称", status: 1, account_enabled: 1, phone: "13812345678" };
    await page.addInitScript(() => {
      sessionStorage.setItem("iot_token", "detail-fixture");
      sessionStorage.setItem("iot_area", "admin");
    });
    let deleteCalls = 0;
    await page.route("**/api/v1/**", async route => {
      const url = new URL(route.request().url());
      if (url.pathname.endsWith("/auth/me")) {
        await route.fulfill({ json: { code: 0, data: { user: { id: 1, role_code: "SUPER_ADMIN", name: "管理员" }, permissions: {} } } });
      } else if (route.request().method() === "DELETE") {
        deleteCalls++;
        await route.fulfill({ json: { code: 0, data: {} } });
      } else if (url.pathname.endsWith(`/${resource}/12`)) {
        await route.fulfill({ json: { code: 0, data: row } });
      } else if (url.pathname.endsWith(`/${resource}`)) {
        await route.fulfill({ json: { code: 0, data: [], items: [row], total: 1 } });
      } else {
        await route.fulfill({ json: { code: 0, data: [], items: [], total: 0 } });
      }
    });
    await page.goto(`/admin/${resource}`);
    const listRow = page.locator(".list-table tbody tr").first();
    await expect(listRow.getByRole("button", { name: "删除", exact: true })).toHaveCount(0);
    await expect(listRow.getByRole("button", { name: "客户端登录", exact: true })).toHaveCount(0);
    const name = listRow.getByRole("button", { name: "测试名称" });
    await expect(name).toHaveClass(/record-link/);
    await name.click();
    const dialog = page.locator("dialog[open]").first();
    await expect(dialog.getByRole("button", { name: "删除", exact: true })).toBeVisible();
    await dialog.getByRole("button", { name: "删除", exact: true }).click();
    await expect(page.getByRole("dialog", { name: "确认删除" })).toBeVisible();
    expect(deleteCalls).toBe(0);
  });
}
