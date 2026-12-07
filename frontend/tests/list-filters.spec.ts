import { test, expect, type Page } from "@playwright/test";

async function fixture(page: Page, area: "admin" | "client") {
  const requests: URL[] = [];
  await page.addInitScript((area) => {
    sessionStorage.setItem("iot_token", "name-filter-fixture");
    sessionStorage.setItem("iot_area", area);
  }, area);
  await page.route("**/api/v1/**", async (route) => {
    const url = new URL(route.request().url());
    requests.push(url);
    if (url.pathname.endsWith("/auth/me")) {
      await route.fulfill({
        json: {
          code: 0,
          data: {
            user: {
              role_code: "SUPER_ADMIN",
              agent_level: 1,
              name: "测试用户",
            },
            permissions: {},
          },
        },
      });
    } else if (url.pathname.endsWith("/cards/filter-options")) {
      await route.fulfill({
        json: { code: 0, data: { statuses: { active: "在用" } } },
      });
    } else if (url.pathname.endsWith("/carrier-traffic-pools/filter-options")) {
      await route.fulfill({
        json: { code: 0, data: { suppliers: [], accounts: [] } },
      });
    } else if (
      url.pathname.endsWith("/carrier-accounts") &&
      url.searchParams.has("supplier_id")
    ) {
      await route.fulfill({
        json: {
          code: 0,
          items: [{ id: 7, name: "移动账户", supplier_name: "华东物联供应商" }],
          total: 1,
        },
      });
    } else {
      await route.fulfill({ json: { code: 0, data: [], items: [], total: 0 } });
    }
  });
  return requests;
}

for (const area of ["admin", "client"] as const) {
  test(`${area} 列表筛选控件宽度紧凑，手机布局不溢出且没有系统ID输入`, async ({
    page,
  }) => {
    const errors: string[] = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await fixture(page, area);
    const pages =
      area === "admin"
        ? [
            "agents",
            "base-products",
            "orders",
            "monthly-bills",
            "card-transfers",
            "recharge-orders",
            "wallet-logs",
            "wallets",
            "async-tasks",
            "announcements",
            "suppliers",
            "contracting-parties",
            "card-types",
            "business-persons",
            "carrier-accounts",
            "agent-products",
            "audit-events",
            "admin-users",
            "roles",
            "sim-card-inventories",
            "base-carrier-products",
            "carrier-traffic-pools",
            "cards",
          ]
        : [
            "orders",
            "monthly-bills",
            "card-transfers",
            "recharge-orders",
            "wallet-logs",
            "cards",
            "sub-units",
            "notifications",
            "announcements",
            "agent-pools",
            "credit-logs",
            "credit-records",
          ];
    for (const resource of pages) {
      await page.setViewportSize({ width: 1920, height: 1080 });
      await page.goto(`/${area}/${resource}`);
      await expect(page.locator(".page-footer")).toHaveCount(0);
      if (!(area === "admin" && ["cards", "carrier-traffic-pools"].includes(resource))) {
        await expect(page.locator(".unified-list-filters")).toHaveCount(1);
        await expect(page.locator(".search-bar.list-search")).toHaveCount(0);
      }
      const filters = page.locator(".list-filters, .pool-filters, .card-filters").first();
      await expect(filters).toBeVisible();
      const controls = filters.locator("input:visible, select:visible");
      expect(await controls.count(), resource).toBeGreaterThan(0);
      for (const control of await controls.all()) {
        const box = (await control.boundingBox())!;
        expect(box.width, resource).toBeLessThanOrEqual(220);
        expect(box.width, resource).toBeGreaterThanOrEqual(140);
      }
      await expect(
        filters.locator('input[aria-label*="ID"]:not([aria-label*="ICCID"]), select[aria-label*="ID"]:not([aria-label*="ICCID"])'),
      ).toHaveCount(0);
      await page.setViewportSize({ width: 390, height: 844 });
      await page.waitForFunction(
        () =>
          document.querySelector(".sidebar")!.getBoundingClientRect().right <=
          1,
      );
      for (const control of await controls.all()) {
        const box = (await control.boundingBox())!;
        expect(box.x, resource).toBeGreaterThanOrEqual(0);
        expect(box.x + box.width, resource).toBeLessThanOrEqual(390);
      }
      expect(
        await page.evaluate(
          () => document.documentElement.scrollWidth <= innerWidth,
        ),
        resource,
      ).toBeTruthy();
    }
    await page.screenshot({
      path: `test-artifacts/filter-widths-${area}-mobile.png`,
      fullPage: true,
    });
    expect(errors).toEqual([]);
  });
}

test("更多查询弹窗保留条件并提交筛选", async ({ page }) => {
  const requests = await fixture(page, "admin");
  await page.goto("/admin/agents");
  const more = page.getByRole("button", { name: "更多查询", exact: true });
  await expect(more).toHaveAttribute("aria-expanded", "false");
  await more.click();
  const dialog = page.getByRole("dialog", { name: "更多查询" });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("城市筛选").fill("测试城市");
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
  await expect(dialog).toHaveCount(0);
  await more.click();
  await expect(dialog.getByLabel("城市筛选")).toHaveValue("测试城市");
  await dialog.getByRole("button", { name: "查询", exact: true }).click();
  await expect.poll(() => requests.filter(u => u.pathname.endsWith("/agents")).at(-1)?.searchParams.get("city")).toBe("测试城市");
});

test("名称筛选向后端提交名称，关联跳转保留精确范围并可解除", async ({
  page,
}) => {
  const requests = await fixture(page, "admin");
  await page.goto("/admin/carrier-accounts?supplier_id=501");
  await expect(page.getByLabel("关联页面筛选范围")).toContainText(
    "华东物联供应商",
  );
  await page.getByRole("button", { name: "更多查询", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "更多查询" });
  const name = dialog.getByLabel("供应商名称筛选", { exact: true });
  await name.fill("华东");
  await expect(page.getByLabel("关联页面筛选范围")).toHaveCount(0);
  await dialog.getByRole("button", { name: "查询", exact: true }).click();
  await expect
    .poll(() =>
      requests
        .filter((u) => u.pathname.endsWith("/carrier-accounts"))
        .at(-1)
        ?.searchParams.get("supplier_name"),
    )
    .toBe("华东");
  expect(
    requests
      .filter((u) => u.pathname.endsWith("/carrier-accounts"))
      .at(-1)
      ?.searchParams.has("supplier_id"),
  ).toBeFalsy();
  await page.getByRole("button", { name: "重置", exact: true }).click();
  await page.getByRole("button", { name: "更多查询", exact: true }).click();
  await expect(name).toHaveValue("");
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
  await expect
    .poll(() =>
      requests
        .filter((u) => u.pathname.endsWith("/carrier-accounts"))
        .at(-1)
        ?.searchParams.has("supplier_name"),
    )
    .toBeFalsy();

  await page.goto("/admin/sim-card-inventories?batch_id=123&scope=history");
  await page.getByRole("button", { name: "更多查询", exact: true }).click();
  await dialog.getByLabel("入库批次号筛选", { exact: true }).fill("RK2026");
  await dialog.getByRole("button", { name: "查询", exact: true }).click();
  await expect
    .poll(() =>
      requests
        .filter((u) => u.pathname.endsWith("/sim-card-inventories"))
        .at(-1)
        ?.searchParams.get("batch_no"),
    )
    .toBe("RK2026");
  expect(
    requests
      .filter((u) => u.pathname.endsWith("/sim-card-inventories"))
      .at(-1)
      ?.searchParams.has("batch_id"),
  ).toBeFalsy();
});


test("独立筛选字段分别提交，批量删除不可见", async ({ page }) => {
  const requests = await fixture(page, "admin");
  await page.goto("/admin/suppliers");
  await page.getByLabel("供应商名称筛选").fill("上海");
  await page.getByRole("button", { name: "更多查询" }).click();
  const dialog = page.getByRole("dialog", { name: "更多查询" });
  await dialog.getByLabel("编码筛选").fill("SZ");
  await dialog.getByRole("button", { name: "查询", exact: true }).click();
  await expect.poll(() => requests.filter(u => u.pathname.endsWith("/suppliers")).at(-1)?.searchParams.get("code")).toBe("SZ");
  const params = requests.filter(u => u.pathname.endsWith("/suppliers")).at(-1)!.searchParams;
  expect(params.get("name")).toBe("上海");
  expect(params.has("keyword")).toBeFalsy();
  await page.goto("/admin/base-carrier-products");
  await expect(page.getByRole("button", { name: "批量删除" })).toHaveCount(0);
});

test("管理端和客户端高级查询弹窗包含全部条件并提交", async ({ page }) => {
  for (const [area, resource] of [["admin", "suppliers"], ["client", "orders"], ["admin", "cards"]] as const) {
    const requests = await fixture(page, area);
    await page.goto(`/${area}/${resource}`);
    const more = page.getByRole("button", { name: /更多查询/ });
    await expect(more).toBeVisible();
    await more.click();
    const dialog = page.getByRole("dialog", { name: "更多查询" });
    await expect(dialog).toBeVisible();
    await expect(dialog.locator("input, select").first()).toBeVisible();
    const first = dialog.locator('input[type="text"], input:not([type])').first();
    const hasTextInput = (await first.count()) > 0;
    if (hasTextInput) {
      await first.fill("测试筛选");
      await expect(first).toHaveValue("测试筛选");
    }
    await dialog.getByRole("button", { name: "查询", exact: true }).click();
    await expect(dialog).toHaveCount(0);
    if (hasTextInput) {
      await expect.poll(() => requests.some((url) => [...url.searchParams.values()].includes("测试筛选"))).toBeTruthy();
    }
    await page.unrouteAll({ behavior: "wait" });
  }
});

test('日期区间选择可在管理端、客户端和卡号列表提交并重置', async ({ page }) => {
  for (const [area, resource, label, from, to] of [
    ['admin', 'orders', '日期', 'from_date', 'to_date'],
    ['client', 'orders', '日期', 'from_date', 'to_date'],
    ['admin', 'cards', '入库日期', 'inbound_time_from', 'inbound_time_to'],
  ] as const) {
    const requests = await fixture(page, area);
    await page.goto(`/${area}/${resource}`);
    await page.getByRole('button', { name: /更多查询/ }).click();
    const dialog = page.getByRole('dialog', { name: '更多查询' });
    const trigger = dialog.getByRole('button', { name: `${label}日期范围` });
    await trigger.click();
    const calendar = page.getByRole('dialog', { name: `${label}日期选择` });
    await expect(calendar).toBeVisible();
    await expect(calendar.locator('.date-range-month')).toHaveCount(2);
    const dates = await calendar.locator('.date-range-month').first().locator('button:not(.outside)[aria-label^="20"]').all();
    const start = await dates[2]!.getAttribute('aria-label');
    const end = await dates[8]!.getAttribute('aria-label');
    await dates[2]!.click();
    await dates[8]!.click();
    await expect(trigger).toContainText(start!);
    await expect(trigger).toContainText(end!);
    await dialog.getByRole('button', { name: '查询', exact: true }).click();
    await expect.poll(() => requests.some(u => u.searchParams.get(from) === start && u.searchParams.get(to) === end)).toBeTruthy();
    await page.getByRole('button', { name: /更多查询/ }).click();
    await page.getByRole('button', { name: `清除${label}` }).click();
    await expect(page.getByRole('button', { name: `${label}日期范围` })).toContainText('开始日期');
    await page.getByRole('dialog', { name: '更多查询' }).getByRole('button', { name: '查询', exact: true }).click();
    await expect.poll(() => { const last = requests.filter(u => u.pathname.endsWith('/' + resource)).at(-1); return last && !last.searchParams.has(from) && !last.searchParams.has(to); }).toBeTruthy();
    await page.unrouteAll({ behavior: 'wait' });
  }
});

test('管理端和客户端更多查询弹窗可拖动且背景清晰', async ({ page }) => {
  for (const [area, resource] of [['admin', 'orders'], ['client', 'orders'], ['admin', 'cards']] as const) {
    await fixture(page, area);
    await page.goto(`/${area}/${resource}`);
    await page.getByRole('button', { name: /更多查询/ }).click();
    const modal = page.getByRole('dialog', { name: '更多查询' });
    const header = modal.locator('header');
    const original = await modal.boundingBox();
    const handle = await header.boundingBox();
    expect(original).not.toBeNull();
    expect(handle).not.toBeNull();
    expect(await modal.evaluate(el => getComputedStyle(el, '::backdrop').backdropFilter)).toBe('none');
    await page.mouse.move(handle!.x + 80, handle!.y + handle!.height / 2);
    await page.mouse.down();
    await page.mouse.move(handle!.x + 180, handle!.y + handle!.height / 2 + 80, { steps: 5 });
    await page.mouse.up();
    const moved = await modal.boundingBox();
    expect(moved!.x - original!.x).toBeGreaterThan(50);
    expect(moved!.y - original!.y).toBeGreaterThan(50);
    await modal.getByRole('button', { name: '关闭弹窗' }).click();
    await expect(modal).toHaveCount(0);
    await page.unrouteAll({ behavior: 'wait' });
  }
});
