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
          ];
    for (const resource of pages) {
      await page.setViewportSize({ width: 1920, height: 1080 });
      await page.goto(`/${area}/${resource}`);
      if (area === "admin" && resource === "cards") {
        await page.getByRole("button", { name: "更多条件 ▼" }).click();
      }
      const filters = page.locator(".list-filters, .pool-filters").first();
      await expect(filters).toBeVisible();
      const controls = filters.locator("input, select");
      expect(await controls.count(), resource).toBeGreaterThan(0);
      for (const control of await controls.all()) {
        const box = (await control.boundingBox())!;
        expect(box.width, resource).toBeLessThanOrEqual(220);
        expect(box.width, resource).toBeGreaterThanOrEqual(140);
      }
      await expect(
        filters.locator('input[aria-label*="ID"], select[aria-label*="ID"]'),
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

test("名称筛选向后端提交名称，关联跳转保留精确范围并可解除", async ({
  page,
}) => {
  const requests = await fixture(page, "admin");
  await page.goto("/admin/carrier-accounts?supplier_id=501");
  await expect(page.getByLabel("关联页面筛选范围")).toContainText(
    "华东物联供应商",
  );
  const name = page.getByLabel("供应商名称筛选", { exact: true });
  await name.fill("华东");
  await expect(page.getByLabel("关联页面筛选范围")).toHaveCount(0);
  await page.getByRole("button", { name: "应用筛选", exact: true }).click();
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
  await expect(name).toHaveValue("");
  await expect
    .poll(() =>
      requests
        .filter((u) => u.pathname.endsWith("/carrier-accounts"))
        .at(-1)
        ?.searchParams.has("supplier_name"),
    )
    .toBeFalsy();

  await page.goto("/admin/sim-card-inventories?batch_id=123&scope=history");
  await page.getByLabel("入库批次号筛选", { exact: true }).fill("RK2026");
  await page.getByRole("button", { name: "应用筛选", exact: true }).click();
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
