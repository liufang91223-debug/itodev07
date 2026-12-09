import { test, expect, type Locator, type Page } from "@playwright/test";

async function expectAligned(dialog: Locator, action: string) {
  const filter = dialog.getByLabel("ICCID", { exact: true });
  const query = dialog.getByRole("button", { name: "查询", exact: true });
  const tool = dialog.getByRole("button", { name: action });
  await expect(tool).toBeVisible();
  const [fieldBox, queryBox, toolBox] = await Promise.all(
    [filter, query, tool].map((control) => control.boundingBox()),
  );
  const center = (box: NonNullable<typeof fieldBox>) => box.y + box.height / 2;
  expect(Math.abs(center(fieldBox!) - center(queryBox!))).toBeLessThan(1);
  expect(Math.abs(center(fieldBox!) - center(toolBox!))).toBeLessThan(1);
}

async function fixture(page: Page) {
  const calls: URL[] = [];
  await page.addInitScript(() => { sessionStorage.setItem("iot_token", "fixture"); sessionStorage.setItem("iot_area", "client"); });
  await page.route("**/api/v1/**", async (route) => {
    const url = new URL(route.request().url()); calls.push(url);
    const path = url.pathname.replace("/api/v1/client", "");
    if (path === "/auth/me") return route.fulfill({ json: { code: 0, data: { user: { agent_level: 1 }, permissions: {} } } });
    if (path === "/agent-pools") return route.fulfill({ json: { code: 0, total: 1, items: [{ id: 42, pool_name: "测试池", product_name: "测试套餐", total_cards: null, used_capacity_mb: 0 }] } });
    if (path === "/agent-pools/42/cards") return route.fulfill({ json: { code: 0, total: 21, items: [{ id: 7, iccid: "89860000000000000000", status: "active", customer_flow_used: 0 }] } });
    if (path === "/expiry-management/summary") return route.fulfill({ json: { code: 0, data: { levels: [4, 2, 1], groups: [{ base_product_name: "测试套餐", remaining_months: 2, count: 2 }] } } });
    if (path === "/expiry-management/export") return route.fulfill({ contentType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", body: "fixture" });
    if (path === "/expiry-management") return route.fulfill({ json: { code: 0, total: 2, items: [{ id: 1, iccid: "89860000000000000001", base_product_name: "测试套餐", remaining_months: 2 }] } });
    return route.fulfill({ json: { code: 0, data: [] } });
  });
  return calls;
}

test("客户流量池支持搜索、查看卡片及分页", async ({ page }) => {
  const calls = await fixture(page);
  await page.goto("/client/agent-pools");
  await expect(page.getByRole("link", { name: "流量池" })).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "套餐名称", exact: true })).toBeVisible();
  await expect(page.locator("tbody").first()).toContainText("测试池");
  await expect(page.locator("tbody").first()).toContainText("—");
  await expect(page.locator("tbody").first()).toContainText("0");
  await page.getByLabel("流量池名称").fill("测试池");
  await page.getByRole("button", { name: "查询", exact: true }).click();
  await expect.poll(() => calls.filter(x => x.pathname.endsWith("/agent-pools")).at(-1)?.searchParams.get("pool_name")).toBe("测试池");
  await page.getByRole("button", { name: "查看池内卡" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toContainText("已激活");
  await expectAligned(dialog, "列设置");
  await expect(dialog).toContainText("89860000000000000000");
  await dialog.getByLabel("ICCID").fill("898600");
  await dialog.getByRole("button", { name: "查询" }).click();
  await expect.poll(() => calls.filter(x => x.pathname.endsWith("/agent-pools/42/cards")).at(-1)?.searchParams.get("iccid")).toBe("898600");
  await dialog.getByRole("button", { name: "下一页" }).click();
  await expect.poll(() => calls.filter(x => x.pathname.endsWith("/agent-pools/42/cards")).at(-1)?.searchParams.get("page")).toBe("2");
});

test("到期管理展示完整统计并按档位筛选明细", async ({ page }) => {
  const calls = await fixture(page);
  await page.goto("/client/expiry-management");
  await expect(page.getByRole("link", { name: "到期管理" })).toBeVisible();
  await expect(page.getByRole("button", { name: "本月到期（4）" })).toBeVisible();
  await page.getByRole("button", { name: "剩余1个月（2）" }).click();
  await expect.poll(() => calls.filter(x => x.pathname.endsWith("/expiry-management")).at(-1)?.searchParams.get("remaining_months")).toBe("2");
  await expect(page.getByText("89860000000000000001")).toBeVisible();
  await expect(page.getByText("共 2 张，第 1 页")).toBeVisible();
  const detailHeaders = page.locator("table").last().getByRole("columnheader");
  await expect(detailHeaders).toHaveText(["ICCID", "手机号码", "IMSI", "套餐名称", "开通时间", "到期时间", "到期档位"]);
  const downloading = page.waitForEvent("download");
  await page.getByRole("button", { name: "导出明细" }).click();
  await downloading;
  expect(calls.find(x => x.pathname.endsWith("/expiry-management/export"))?.searchParams.get("remaining_months")).toBe("2");
});

test("客户可从流量池列表建池并分配卡片", async ({ page }) => {
  await fixture(page);
  const iccid = "89860000000000000000";
  let created = false;
  let assigned = false;
  let lastCardSearch: URLSearchParams | undefined;
  await page.route("**/api/v1/client/agent-pools**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/products"))
      return route.fulfill({ json: { code: 0, total: 1, items: [{ id: 7, name: "测试套餐", package_capacity: 1, capacity_unit: "GB" }] } });
    if (path.endsWith("/available-cards")) {
      lastCardSearch = new URL(route.request().url()).searchParams;
      return route.fulfill({ json: { code: 0, total: 1, items: [{ id: 9, iccid }] } });
    }
    if (path.endsWith("/import-iccids")) {
      expect(route.request().headers()["content-type"]).toContain("multipart/form-data");
      return route.fulfill({ json: { code: 0, data: { card_ids: [9] } } });
    }
    if (path.endsWith("/cards") && route.request().method() === "POST") {
      expect(route.request().postDataJSON()).toEqual({ card_ids: [9] });
      assigned = true;
      return route.fulfill({ json: { code: 0, data: { added: 1, total: 1 } } });
    }
    const items = created ? [{ id: 42, pool_name: "客户新池", product_name: "测试套餐", status: "正常", total_cards: assigned ? 1 : 0 }] : [];
    return route.fulfill({ json: { code: 0, total: items.length, items } });
  });
  await page.route("**/api/v1/client/products/7/pools", async (route) => {
    expect(route.request().postDataJSON()).toEqual({ name: "客户新池" });
    created = true;
    return route.fulfill({ json: { code: 0, data: { id: 42, name: "客户新池" } } });
  });
  await page.goto("/client/agent-pools");
  await page.getByRole("button", { name: "新建流量池" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("流量池名称").fill("客户新池");
  await dialog.getByRole("radio", { name: "选择套餐 测试套餐" }).check();
  await dialog.getByRole("button", { name: "创建流量池" }).click();
  await expect(page.getByRole("status")).toContainText("已创建流量池");
  await page.getByRole("button", { name: "分配卡片" }).click();
  await expectAligned(dialog, "导入 Excel");
  await dialog.getByLabel("ICCID", { exact: true }).fill("8986");
  await dialog.getByLabel("手机号码", { exact: true }).fill("106");
  await dialog.getByLabel("IMSI", { exact: true }).fill("460");
  await dialog.getByRole("button", { name: "查询", exact: true }).click();
  await expect.poll(() => ["iccid", "msisdn", "imsi"].map(key => lastCardSearch?.get(key)))
    .toEqual(["8986", "106", "460"]);
  await dialog.getByLabel("选择卡片 Excel 文件").setInputFiles({
    name: "cards.xlsx",
    mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    buffer: Buffer.from("mock workbook"),
  });
  await expect(dialog.getByText("已匹配 1 张卡，请确认加入流量池。")).toBeVisible();
  await expect(dialog.getByRole("checkbox", { name: `选择卡片 ${iccid}` })).toBeChecked();
  expect(assigned).toBe(false);
  await dialog.getByRole("button", { name: "确认加入流量池" }).click();
  await expect(page.getByRole("status")).toContainText("加入流量池 1 张卡");
  await expect(page.getByRole("row").filter({ hasText: "客户新池" })).toContainText("1");
});
