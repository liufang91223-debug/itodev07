import { test, expect } from "@playwright/test";

for (const path of [
  "/admin/cards",
  "/admin/sim-card-inventories",
  "/admin/sim-card-inventories?scope=history",
  "/admin/card-transfers",
  "/client/card-transfers",
]) {
  test(`${path} 当前持有单位统一显示标签，空值保留占位`, async ({ page }) => {
    const area = path.split("/")[1]!;
    await page.addInitScript((area) => {
      sessionStorage.setItem("iot_token", "holder-fixture");
      sessionStorage.setItem("iot_area", area);
    }, area);
    const rows = [
      {
        id: 1,
        iccid: "89860000000000000001",
        current_holder_name: "下级持有单位",
        from_agent_name: "原单位",
        to_agent_name: "接收单位",
      },
      { id: 2, iccid: "89860000000000000002", current_holder_name: null },
    ];
    await page.route("**/api/v1/**", async (route) => {
      const apiPath = new URL(route.request().url()).pathname;
      let data: unknown = [];
      if (apiPath.endsWith("/auth/me"))
        data = {
          user: {
            id: 1,
            name: "测试单位",
            role_code: "SUPER_ADMIN",
            agent_level: 1,
          },
          permissions: {},
        };
      else if (apiPath.endsWith("/cards/column-meta"))
        data = [
          {
            key: "iccid",
            title: "ICCID",
            group: "g1",
            type: "text",
            source: "cards.iccid",
          },
          {
            key: "current_holder_name",
            title: "当前持有单位",
            group: "g3",
            type: "text",
            source: "agents.name",
          },
        ];
      else if (/\/(cards|sim-card-inventories|card-transfers)$/.test(apiPath))
        return route.fulfill({
          json: { code: 0, items: rows, total: rows.length },
        });
      await route.fulfill({ json: { code: 0, data } });
    });
    await page.goto(path);
    const table = page.locator(
      path === "/admin/cards" ? ".card-table table" : ".data-panel table",
    );
    await expect(
      table.getByRole("columnheader", { name: "当前持有单位", exact: true }),
    ).toBeAttached();
    const headers = await table.locator("thead th").allTextContents();
    const index = headers.findIndex((text) => text.trim() === "当前持有单位");
    const cells = table.locator(`tbody tr td:nth-child(${index + 1})`);
    await expect(cells.first().locator(".holder-tag")).toHaveText(
      "下级持有单位",
    );
    await expect(cells.nth(1)).toHaveText("—");
    await expect(cells.nth(1).locator(".holder-tag")).toHaveCount(0);
    if (path.endsWith("card-transfers")) {
      await expect(
        table.locator("tbody tr").first().locator(".holder-tag"),
      ).toHaveText(["原单位", "接收单位", "下级持有单位"]);
    }
  });
}
