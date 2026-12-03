import { test, expect } from "@playwright/test";

test("供应商通过主体名称选择，编辑回显并可清空，无需签约主体列表权限", async ({
  page,
}) => {
  const parties = Array.from({ length: 26 }, (_, index) => ({
    id: index + 1,
    name: `测试主体${index + 1}`,
    credit_code: "",
    status: 1,
  }));
  const suppliers: Record<string, unknown>[] = [];
  const saved: Record<string, unknown>[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "supplier-test-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request(),
      path = new URL(request.url()).pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = {
        user: { name: "供应商维护员", role_code: "OPERATOR" },
        permissions: { "/suppliers": { view: true, create: true, edit: true } },
      };
    else if (path.endsWith("/suppliers/form-options"))
      data = { contracting_parties: parties };
    else if (request.method() === "POST" || request.method() === "PUT") {
      const body = request.postDataJSON();
      saved.push(body);
      const supplier = {
        ...body,
        id: 1,
        contracting_party_name: parties.find(
          (p) => p.id === body.contracting_party_id,
        )?.name,
      };
      suppliers.splice(0, suppliers.length, supplier);
      data = { id: 1 };
    } else if (path.endsWith("/suppliers")) {
      await route.fulfill({
        json: { code: 0, items: suppliers, total: suppliers.length },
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
  await page.goto("/admin/suppliers");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog");
  const selector = dialog.getByRole("combobox", { name: /^签约主体/ });
  await expect(selector).toHaveValue("");
  await expect(selector).toHaveJSProperty("tagName", "SELECT");
  await expect(selector.locator("option")).toHaveCount(27);
  await dialog.getByLabel("供应商名称", { exact: false }).fill("测试供应商");
  await selector.selectOption({ label: "测试主体26" });
  await dialog.getByRole("button", { name: "确认保存", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(saved[0].contracting_party_id).toBe(26);
  const row = page.locator("tbody tr").filter({ hasText: "测试供应商" });
  await expect(row).toContainText("测试主体26");
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  await expect(selector).toHaveValue("26");
  await selector.selectOption("");
  await dialog.getByRole("button", { name: "确认保存", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(saved[1].contracting_party_id).toBeNull();
});

test("主体数据加载失败可重试，没有主体时提示维护且允许暂不关联", async ({
  page,
}) => {
  let failOptions = true;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "supplier-test-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me"))
      await route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    else if (path.endsWith("/form-options"))
      await route.fulfill(
        failOptions
          ? { status: 503, json: { code: 5000, message: "签约主体加载失败" } }
          : { json: { code: 0, data: { contracting_parties: [] } } },
      );
    else await route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/admin/suppliers");
  const create = page.getByRole("button", { name: "新增", exact: true });
  await create.click();
  await expect(page.getByRole("dialog")).not.toBeVisible();
  await expect(page.getByRole("alert")).toContainText("签约主体加载失败");
  failOptions = false;
  await create.click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toContainText(
    "暂无签约主体，请先在基础资料的“签约主体”页面维护",
  );
  await expect(dialog.getByRole("combobox", { name: /^签约主体/ })).toHaveValue(
    "",
  );
});
