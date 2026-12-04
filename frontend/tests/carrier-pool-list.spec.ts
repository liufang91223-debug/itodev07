import { test, expect } from "@playwright/test";

test("运营商池17列、真实编辑请求、用量来源和冻结操作列", async ({ page }) => {
  let row: Record<string, unknown> = {
    id: 55,
    supplier_name: "供应商测试",
    carrier_account_name: "伊息账户",
    name: "测试流量池",
    pool_code: "13276",
    capacity: 1024,
    remote_usage_mb: 256,
    remaining_mb: 768,
    usage_rate: 25,
    month_progress: 12.9,
    member_count: 100,
    member_count_source: "carrier",
    remote_card_count: 100,
    tariff_display: "关联套餐",
    tariff_name: "",
    monthly_usage: 128,
    card_count: 2,
    monthly_record_count: 1,
    usage_month: "2026-12",
    oversell_ratio_book: 1.2,
    oversell_ratio_pool: 1,
    status: "正常",
    remote_synced_at: "2026-12-04T13:37:08",
  };
  const writes: unknown[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "pool-list-fixture");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    if (path.endsWith("/filter-options"))
      return route.fulfill({
        json: { code: 0, data: { suppliers: [], accounts: [] } },
      });
    if (req.method() === "PUT" && path.endsWith("/carrier-traffic-pools/55")) {
      const body = req.postDataJSON();
      writes.push(body);
      row = { ...row, ...body, tariff_display: body.tariff_name };
      return route.fulfill({ json: { code: 0, data: row } });
    }
    return route.fulfill({ json: { code: 0, items: [row], total: 1 } });
  });
  await page.goto("/admin/carrier-traffic-pools");
  const table = page.getByRole("table", { name: "运营商流量池列表" });
  await expect(table.locator("thead th")).toHaveText([
    "供应商",
    "运营商账户",
    "流量池名称",
    "流量池编号",
    "套餐容量",
    "运营商已用",
    "运营商剩余",
    "使用率",
    "当月进度",
    "成员卡数",
    "资费名称",
    "本月累计用量",
    "账面超卖比例",
    "入池超卖比例",
    "状态",
    "最近同步时间",
    "操作",
  ]);
  const first = table.locator("tbody tr").first();
  await expect(first).toContainText("≥ 128 MB");
  await expect(
    first.getByRole("progressbar", { name: "使用率", exact: true }),
  ).toHaveAttribute("aria-valuenow", "25");
  await expect(first.locator("td").nth(11)).toHaveAttribute(
    "title",
    /已采集 1 张.*上游成员 100 张/,
  );
  await first.getByRole("button", { name: "编辑", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "编辑运营商流量池" });
  await dialog.getByLabel("套餐容量(MB)").fill("2048.25");
  await dialog.getByLabel("资费名称").fill("保存后的资费");
  await dialog.getByLabel("账面超卖比例").fill("1.35");
  await dialog.getByLabel("入池超卖比例").fill("1.15");
  await dialog.getByLabel("状态", { exact: true }).selectOption("已停用");
  await dialog.getByRole("button", { name: "保存", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await expect(first).toContainText("保存后的资费");
  await expect(first).toContainText("已停用");
  expect(writes).toEqual([
    {
      capacity: 2048.25,
      tariff_name: "保存后的资费",
      oversell_ratio_book: 1.35,
      oversell_ratio_pool: 1.15,
      status: "已停用",
    },
  ]);
  const region = page.locator(".pool-table");
  const fixedBefore = await first
    .locator("td")
    .evaluateAll((es) =>
      es
        .slice(0, 3)
        .map((e) => ({
          x: e.getBoundingClientRect().x,
          width: e.getBoundingClientRect().width,
        })),
    );
  const left = (await first.locator("td").first().boundingBox())!.x;
  await region.evaluate((e) => {
    e.scrollLeft = e.scrollWidth;
  });
  const fixedAfter = await first
    .locator("td")
    .evaluateAll((es) =>
      es
        .slice(0, 3)
        .map((e) => ({
          x: e.getBoundingClientRect().x,
          width: e.getBoundingClientRect().width,
        })),
    );
  fixedBefore.forEach((b, i) =>
    expect(Math.abs(b.x - fixedAfter[i]!.x)).toBeLessThan(2),
  );
  expect(fixedAfter[1]!.x).toBeGreaterThanOrEqual(
    fixedAfter[0]!.x + fixedAfter[0]!.width - 2,
  );
  expect(fixedAfter[2]!.x).toBeGreaterThanOrEqual(
    fixedAfter[1]!.x + fixedAfter[1]!.width - 2,
  );
  expect(
    Math.abs((await first.locator("td").first().boundingBox())!.x - left),
  ).toBeLessThan(2);
  await expect(
    first.getByRole("button", { name: "编辑", exact: true }),
  ).toBeInViewport();
  await page.setViewportSize({ width: 390, height: 844 });
  await first.scrollIntoViewIfNeeded();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBeTruthy();
  await expect(
    first.getByRole("button", { name: "编辑", exact: true }),
  ).toBeInViewport();
});
