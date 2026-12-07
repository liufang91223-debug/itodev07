import { test, expect } from "@playwright/test";

for (const area of ["admin", "client"] as const) {
  test(`${area} 本月用量进度保留零值、换算GB、限制超额并处理缺失值`, async ({
    page,
  }) => {
    const values = [
      { customer_used_mb: 25, cycle_remaining: 75 },
      { customer_used_mb: 0, cycle_remaining: 100 },
      { customer_used_mb: 125, cycle_remaining: -25 },
      {
        customer_used_mb: 1536,
        customer_package_capacity: 2,
        customer_capacity_unit: "GB",
        current_topup: 1024,
      },
      { customer_used_mb: null, cycle_remaining: null },
      { customer_used_mb: 10 },
    ];
    const cards = values.map((v, i) => ({
      id: i + 1,
      iccid: `8986000000000000000${i}`,
      ...v,
      g3_flow: v.customer_used_mb,
      monthly_capacity_mb: i === 3 ? 3072 : i < 3 ? 100 : null,
      status: "inventory",
      online_status: i % 2 ? "停机" : "正常",
      g3_status: "库存",
      g3_online: i % 2 ? "停机" : "正常",
    }));
    await page.addInitScript((area) => {
      sessionStorage.setItem("iot_token", "card-usage-fixture");
      sessionStorage.setItem("iot_area", area);
    }, area);
    await page.route("**/api/v1/**", async (route) => {
      const path = new URL(route.request().url()).pathname.replace(
        `/api/v1/${area}`,
        "",
      );
      let data: unknown = [];
      if (path === "/auth/me")
        data = {
          user: { role_code: "SUPER_ADMIN", agent_level: 1, id: 1 },
          permissions: {},
        };
      else if (path === "/cards")
        return route.fulfill({
          json: { code: 0, items: cards, total: cards.length },
        });
      else if (path === "/cards/column-meta")
        data = [
          { key: "iccid", title: "ICCID", group: "g1", type: "text" },
          {
            key: "g3_status",
            title: "客户SIM卡状态",
            group: "g3",
            type: "text",
          },
          {
            key: "g3_online",
            title: "客户联网状态",
            group: "g3",
            type: "text",
          },
          {
            key: "g3_flow",
            title: "本月已用流量",
            group: "g3",
            type: "traffic",
          },
        ];
      else if (path === "/cards/column-config") data = null;
      await route.fulfill({ json: { code: 0, data } });
    });
    await page.goto(`/${area}/cards`);
    const table = page.locator(
      area === "admin" ? ".card-table" : ".data-panel table",
    );
    await expect(
      table.getByRole("columnheader", { name: "本月已用流量", exact: true }),
    ).toBeAttached();
    const rows = table.locator("tbody tr");
    for (const [i, percent] of [25, 0, 100, 50].entries()) {
      const progress = rows
        .nth(i)
        .getByRole("progressbar", { name: "本月已用流量" });
      await expect(progress).toHaveAttribute("aria-valuenow", String(percent));
      expect(
        await progress
          .locator(".usage-fill")
          .evaluate(
            (el) =>
              el.getBoundingClientRect().width <=
              el.parentElement!.getBoundingClientRect().width,
          ),
      ).toBe(true);
    }
    await expect(rows.nth(1).locator(".usage-value")).toContainText("0");
    await expect(rows.nth(4).locator(".usage-value")).toHaveText("—");
    await expect(rows.nth(4).locator(".usage-track")).toHaveCount(0);
    await expect(rows.nth(5).locator(".usage-unknown")).toHaveCount(1);
    await expect(rows.nth(5).getByRole("progressbar")).toHaveCount(0);
    await expect(rows.first().locator(".status-badge").first()).toHaveClass(
      /positive/,
    );
    await expect(rows.first().locator(".status-badge").first()).toHaveText(
      "库存",
    );
    await expect(rows.nth(1).locator(".status-badge").nth(1)).toHaveClass(
      /negative/,
    );
    await rows.first().getByRole("progressbar").scrollIntoViewIfNeeded();
    await page.screenshot({
      path: `test-artifacts/${area}-card-usage-progress.png`,
      fullPage: true,
    });
  });
}
