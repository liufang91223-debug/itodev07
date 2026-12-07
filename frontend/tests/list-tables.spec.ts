import { test, expect, type Page } from "@playwright/test";

async function fixture(page: Page, area: "admin" | "client") {
  await page.addInitScript((actor) => {
    sessionStorage.setItem("iot_token", "table-layout-fixture");
    sessionStorage.setItem("iot_area", actor);
  }, area);
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me")) {
      return route.fulfill({
        json: {
          code: 0,
          data: {
            user: {
              role_code: "SUPER_ADMIN",
              agent_level: 1,
              name: "测试账号",
            },
            permissions: {},
          },
        },
      });
    }
    if (path.endsWith("/filter-options")) {
      return route.fulfill({
        json: {
          code: 0,
          data: { statuses: { active: "在用" }, suppliers: [], accounts: [] },
        },
      });
    }
    const items = Array.from({ length: 40 }, (_, i) => ({
      id: i + 1,
      name: `业务名称${i + 1}`,
      agent_name: "客户名称",
      parent_name: "上级单位",
      product_name: "物联网业务套餐",
      title: "业务公告",
      iccid: `8986000000000000${String(i).padStart(4, "0")}`,
      login_account: "account",
      email: "test@example.com",
      bill_month: "2026-12",
      bill_status: "待确认",
      payment_status: "unpaid",
      order_no: `DD202612000${i}`,
      trade_no: `FK202612000${i}`,
      batch_no: `RK202612000${i}`,
      status: 1,
      task_type: "导入任务",
      source: "carrier_query",
      record_id: i + 1,
      actor_name: "操作人",
      log_type: "付款登记",
      created_at: "2026-12-04 10:00:00",
      agent_level: 1,
      role_name: "管理员",
      total_amount: 100,
    }));
    return route.fulfill({ json: { code: 0, items, total: 40, data: [] } });
  });
}

for (const area of ["admin", "client"] as const) {
  test(`${area} 列表勾选和全选时整行及固定列高亮`, async ({ page }) => {
    await fixture(page, area);
    await page.goto(`/${area}/${area === "admin" ? "agents" : "cards"}`);
    const table = page.locator(".list-table table").first();
    const rows = table.locator("tbody tr");
    await expect(rows.first()).toBeVisible();
    const row = rows.first();
    const checkbox = row.locator("input.row-selection");
    await checkbox.check();
    const selectedColors = await row.locator("td").evaluateAll(cells =>
      cells.map(cell => getComputedStyle(cell).backgroundColor),
    );
    expect(selectedColors.every(color => color === "rgb(220, 238, 255)")).toBe(true);
    await checkbox.uncheck();
    await expect.poll(() => row.locator("td").first().evaluate(cell => getComputedStyle(cell).backgroundColor)).not.toBe("rgb(220, 238, 255)");
    await table.locator('thead input[type="checkbox"]').check();
    await expect(rows.nth(1).locator("input.row-selection")).toBeChecked();
    await expect.poll(() => rows.nth(1).locator("td").last().evaluate(cell => getComputedStyle(cell).backgroundColor)).toBe("rgb(220, 238, 255)");
  });
  test(`${area} 列表横向和纵向滚动时关键列、表头和操作列保持固定`, async ({
    page,
  }) => {
    await fixture(page, area);
    const errors: string[] = [];
    page.on("pageerror", (e) => errors.push(e.message));
    const resources =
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
          ];
    for (const resource of resources) {
      await page.setViewportSize({ width: 1100, height: 1000 });
      await page.goto(`/${area}/${resource}`);
      const region = page.locator(".list-table").first();
      await expect(region).toBeVisible();
      const header = region.locator("thead tr").first();
      const row = region.locator("tbody tr").first();
      await expect(row).toBeVisible();
      const selection =
        (await header
          .locator("th")
          .first()
          .locator('input[type="checkbox"]')
          .count()) > 0;
      const key = row.locator("td").nth(selection ? 1 : 0);
      const keyHeader = header.locator("th").nth(selection ? 1 : 0);
      const actions = header.locator("th").last();
      const hasActions = (await actions.getAttribute("class"))?.includes(
        "table-actions-heading",
      );
      const initial = (await key.boundingBox())!;
      expect(
        await key.evaluate((e) => getComputedStyle(e).position),
        resource,
      ).toBe("sticky");
      await region.evaluate((e) => {
        e.scrollLeft = e.scrollWidth;
        e.scrollTop = 160;
      });
      await expect
        .poll(async () => Math.abs((await key.boundingBox())!.x - initial.x), {
          message: resource,
        })
        .toBeLessThan(2);
      const box = (await region.boundingBox())!;
      const headBox = (await keyHeader.boundingBox())!;
      expect(Math.abs(headBox.y - box.y), resource).toBeLessThan(2);
      expect(Math.abs(headBox.x - initial.x), resource).toBeLessThan(2);
      if (hasActions) {
        const actionCell = row.locator("td").last();
        const actionBox = (await actionCell.boundingBox())!;
        expect(
          Math.abs(actionBox.x + actionBox.width - box.x - box.width),
          resource,
        ).toBeLessThan(2);
        await region.evaluate((e) => {
          e.scrollLeft = e.scrollWidth / 2;
          e.scrollTop = 0;
        });
        const button = actionCell.locator("button:enabled, a").first();
        if (await button.count()) await button.click({ trial: true });
      }
      await page.setViewportSize({ width: 390, height: 844 });
      await page.waitForFunction(
        () =>
          document.querySelector(".sidebar")!.getBoundingClientRect().right <=
          1,
      );
      await region.evaluate((e) => {
        e.scrollLeft = e.scrollWidth / 2;
        e.scrollTop = 0;
      });
      const mobileKey = (await key.boundingBox())!;
      expect(mobileKey.width, resource).toBeLessThanOrEqual(142);
      if (hasActions) {
        const right = (await row.locator("td").last().boundingBox())!;
        expect(mobileKey.x + mobileKey.width, resource).toBeLessThanOrEqual(
          right.x + 1,
        );
        const button = row
          .locator("td")
          .last()
          .locator("button:enabled, a")
          .first();
        if (await button.count()) await button.click({ trial: true });
      }
      expect(
        await page.evaluate(
          () => document.documentElement.scrollWidth <= innerWidth,
        ),
        resource,
      ).toBeTruthy();
    }
    expect(errors).toEqual([]);
  });
}
