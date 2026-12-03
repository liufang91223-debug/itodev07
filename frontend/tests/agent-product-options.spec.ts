import { test, expect } from "@playwright/test";

test("客户套餐按名称选择已维护的客户与套餐，保存关联并在编辑时显示名称", async ({
  page,
}) => {
  const customers = Array.from({ length: 26 }, (_, i) => ({
    id: i + 1,
    name: `测试客户${i + 1}`,
  }));
  const products = Array.from({ length: 26 }, (_, i) => ({
    id: i + 101,
    name: `测试套餐${i + 1}`,
    carrier_type: "中国移动",
    status: "有效",
  }));
  let record: Record<string, any> | null = null;
  const saved: Record<string, any>[] = [];
  let optionReads = 0;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "product-options-test");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request(),
      path = new URL(request.url()).pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = {
        user: { role_code: "OPERATOR" },
        permissions: {
          "/agent_products": { view: true, create: true, edit: true },
        },
      };
    else if (path.endsWith("/agent-products/form-options")) {
      optionReads++;
      data = { agents: customers, base_products: products };
    } else if (request.method() === "POST" || request.method() === "PUT") {
      const payload = request.postDataJSON();
      saved.push(payload);
      record = {
        ...record,
        ...payload,
        id: 1,
        agent_name: "测试客户26",
        product_name: "测试套餐26",
        billing_mode: "prepay",
      };
      data = { id: 1 };
    } else if (path.endsWith("/agent-products/1")) data = record;
    else if (path.endsWith("/agent-products")) {
      await route.fulfill({
        json: { code: 0, items: record ? [record] : [], total: record ? 1 : 0 },
      });
      return;
    } else {
      await route.fulfill({
        status: 403,
        json: { code: 4030, message: "无权限" },
      });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/agent-products");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "新增客户套餐" });
  const customer = dialog.getByRole("combobox", { name: /^客户 \*/ });
  const product = dialog.getByRole("combobox", { name: /^通用套餐 \*/ });
  await expect(customer).toHaveValue("");
  await expect(product).toHaveValue("");
  await expect(customer.locator("option")).toHaveCount(27);
  await expect(product.locator("option")).toHaveCount(27);
  await dialog.getByRole("button", { name: "确认保存" }).click();
  expect(saved).toHaveLength(0);
  await customer.selectOption({ label: "测试客户26" });
  await product.selectOption({ label: "测试套餐26 · 中国移动" });
  await dialog.getByLabel("关联价格", { exact: false }).fill("12.50");
  await dialog.getByRole("button", { name: "确认保存" }).click();
  await expect(dialog).not.toBeVisible();
  expect(saved[0]).toMatchObject({ agent_id: 26, base_product_id: 126 });
  const row = page.locator("tbody tr").filter({ hasText: "测试套餐26" });
  await expect(row).toContainText("测试客户26");
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  const edit = page.getByRole("dialog", { name: "编辑客户套餐" });
  await expect(edit).toContainText("客户：测试客户26");
  await expect(edit).toContainText("通用套餐：测试套餐26");
  await expect(edit.getByRole("combobox", { name: /^客户/ })).toHaveCount(0);
  await expect(edit.getByRole("combobox", { name: /^通用套餐/ })).toHaveCount(
    0,
  );
  await edit.getByLabel("关联价格", { exact: false }).fill("13.00");
  await edit.getByRole("button", { name: "确认保存" }).click();
  await expect(edit).not.toBeVisible();
  expect(saved[1]).not.toHaveProperty("agent_id");
  expect(saved[1]).not.toHaveProperty("base_product_id");
  expect(optionReads).toBe(1);
});

test("选项加载失败可重试，空数据提示维护且不能提交", async ({ page }) => {
  let failed = true,
    writes = 0;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "product-options-test");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request(),
      path = new URL(request.url()).pathname;
    if (request.method() !== "GET") writes++;
    if (path.endsWith("/auth/me"))
      await route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    else if (path.endsWith("/agent-products/form-options"))
      await route.fulfill(
        failed
          ? {
              status: 503,
              json: { code: 5000, message: "客户套餐选项加载失败" },
            }
          : { json: { code: 0, data: { agents: [], base_products: [] } } },
      );
    else await route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/admin/agent-products");
  const create = page.getByRole("button", { name: "新增", exact: true });
  await create.click();
  await expect(page.getByRole("dialog")).not.toBeVisible();
  await expect(page.getByRole("alert")).toContainText("客户套餐选项加载失败");
  failed = false;
  await create.click();
  const dialog = page.getByRole("dialog", { name: "新增客户套餐" });
  await expect(dialog).toContainText(
    "暂无有效客户，请先在“客户管理”页面维护。",
  );
  await expect(dialog).toContainText(
    "暂无通用套餐，请先在“通用套餐”页面维护。",
  );
  await dialog.getByRole("button", { name: "确认保存" }).click();
  await expect(dialog).toBeVisible();
  expect(writes).toBe(0);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
});
