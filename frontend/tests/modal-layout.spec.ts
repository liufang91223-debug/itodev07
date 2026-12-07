import { expect, test, type Page } from "@playwright/test";

async function fixture(page: Page, area: "admin" | "client", resource: string) {
  const row = {
    id: 12,
    name: "弹窗布局验收",
    status: 1,
    carrier_type: "中国移动",
    traffic_property: "通用",
    user_business_type: "自然月",
    billing_mode: "prepay",
    service_cycle: 1,
    package_capacity: 1024,
    capacity_unit: "MB",
    login_account: "layout-unit",
    description: "套餐说明\n".repeat(80),
    remark: "单位备注\n".repeat(80),
  };
  const writes: unknown[] = [];
  await page.addInitScript((actor) => {
    sessionStorage.setItem("iot_token", "modal-fixture");
    sessionStorage.setItem("iot_area", actor);
  }, area);
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me")) {
      return route.fulfill({
        json: {
          code: 0,
          data: {
            user: { id: 1, role_code: "SUPER_ADMIN", agent_level: 1 },
            permissions: {},
          },
        },
      });
    }
    if (path.endsWith(`/${resource}`)) {
      if (route.request().method() === "POST") {
        writes.push(route.request().postDataJSON());
        return route.fulfill({ json: { code: 0, data: row } });
      }
      return route.fulfill({ json: { code: 0, items: [row], total: 1 } });
    }
    if (path.endsWith(`/${resource}/12`)) {
      return route.fulfill({ json: { code: 0, data: row } });
    }
    if (path.endsWith("/agents/form-options")) {
      return route.fulfill({
        json: {
          code: 0,
          data: { managers: [{ id: 7, name: "客户经理" }], parents: [] },
        },
      });
    }
    if (path.endsWith("/regions")) {
      return route.fulfill({ json: { code: 0, data: { items: [] } } });
    }
    return route.fulfill({ json: { code: 0, data: [], items: [], total: 0 } });
  });
  await page.goto(`/${area}/${resource}`);
  return writes;
}

test("嵌套联系人弹窗的右上角操作不会意外提交客户表单", async ({ page }) => {
  const writes = await fixture(page, "admin", "agents");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const editor = page.getByRole("dialog", {
    name: "新增客户管理",
    exact: true,
  });
  await editor.getByLabel("客户名称").fill("嵌套弹窗验收");
  await editor.getByLabel("客户经理").selectOption("7");
  await editor.getByRole("button", { name: "添加联系人" }).click();
  await editor.getByLabel("联系人1姓名").fill("测试联系人");
  await editor.getByRole("button", { name: "查看联系人1详情" }).click();
  const detail = page.getByRole("dialog", { name: "联系人详情", exact: true });
  await detail.getByRole("button", { name: "关闭", exact: true }).click();
  await expect(detail).not.toBeVisible();
  await expect(editor).toBeVisible();
  expect(writes).toHaveLength(0);
  await editor.getByRole("button", { name: "查看联系人1详情" }).click();
  await detail.getByRole("button", { name: "删除", exact: true }).click();
  const confirmation = page.getByRole("dialog", {
    name: "确认删除",
    exact: true,
  });
  await expect(confirmation).toBeVisible();
  await confirmation.getByRole("button", { name: "取消", exact: true }).click();
  await expect(detail).toBeVisible();
  expect(writes).toHaveLength(0);
});

for (const area of ["admin", "client"] as const) {
  for (const width of [1440, 390]) {
    test(`${area} ${width}px 详情紧凑显示，滚动长内容后右上角按钮仍可操作`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height: 700 });
      await fixture(
        page,
        area,
        area === "admin" ? "base-products" : "sub-units",
      );
      await page.locator(".list-table tbody tr .record-link").first().click();
      const dialog = page.locator("dialog[open]");
      const header = dialog.locator(":scope > header");
      const close = header.getByRole("button", { name: "关闭", exact: true });
      await expect(close).toBeVisible();
      const bounds = (await dialog.boundingBox())!;
      expect(bounds.x).toBeGreaterThanOrEqual(0);
      expect(bounds.y).toBeGreaterThanOrEqual(0);
      expect(bounds.x + bounds.width).toBeLessThanOrEqual(width);
      expect(bounds.y + bounds.height).toBeLessThanOrEqual(700);
      expect(
        (await dialog.locator(".detail-grid > div").first().boundingBox())!
          .height,
      ).toBeLessThanOrEqual(44);
      const headerY = (await header.boundingBox())!.y;
      const scroll = await dialog.locator(".modal-body").evaluate((body) => {
        body.scrollTop = body.scrollHeight;
        return body.scrollTop;
      });
      expect(scroll).toBeGreaterThan(0);
      expect((await header.boundingBox())!.y).toBe(headerY);
      await expect(close).toBeInViewport();
      await dialog.locator(".modal-body").evaluate((body) => {
        body.scrollTop = 0;
      });
      await page.screenshot({
        path: `test-artifacts/modal-${area}-${width}.png`,
      });
      await close.click();
      await expect(dialog).toHaveCount(0);
    });
  }
}

for (const submit of ["click", "enter"] as const) {
  test(`右上角保存按钮保留必填校验，${submit} 提交只保存一次`, async ({
    page,
  }) => {
    const writes = await fixture(page, "admin", "business-persons");
    await page.getByRole("button", { name: "新增", exact: true }).click();
    const dialog = page.locator("dialog[open]");
    const save = dialog
      .locator(":scope > header")
      .getByRole("button", { name: "确认保存" });
    await save.click();
    await expect(dialog).toBeVisible();
    expect(writes).toHaveLength(0);
    const name = dialog.getByRole("textbox", { name: "姓名" });
    expect(
      await name.evaluate(
        (input: HTMLInputElement) => input.validity.valueMissing,
      ),
    ).toBe(true);
    await name.fill("弹窗提交验收");
    await dialog.getByRole("combobox", { name: "任职状态" }).selectOption("1");
    if (submit === "enter") await name.press("Enter");
    else await save.click();
    await expect(dialog).toHaveCount(0);
    expect(writes).toHaveLength(1);
    expect(writes[0]).toMatchObject({ name: "弹窗提交验收", status: 1 });
  });
}
