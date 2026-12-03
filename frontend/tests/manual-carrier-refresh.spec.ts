import { test, expect, type Page } from "@playwright/test";

const cards = [11, 22, 33, 44, 55].map((account, index) => ({
  id: index + 1,
  iccid: `8986000000000000000${index + 1}`,
  carrier_account_id: account,
  carrier_account_name: `测试账户${account}`,
  carrier_type: account === 33 ? "电信" : "移动",
  account_type: account === 44 ? "第三方API" : "运营商API",
  api_adapter: account === 44 ? "XUNZHONG" : "",
  api_enabled: account === 55 ? 0 : 1,
  account_status: 1,
}));
async function setup(page: Page, role = "SUPER_ADMIN", permissions = {}) {
  const jobs: Record<string, any[]> = {};
  const calls: any[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "query-jobs-test");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = { user: { role_code: role }, permissions };
    else if (path.endsWith("/sim-card-inventories")) {
      await route.fulfill({
        json: { code: 0, items: cards, total: cards.length },
      });
      return;
    } else if (path.endsWith("/modes"))
      data = ["info", "status", "usage", "details", "package"];
    else if (path.endsWith("/catalog"))
      data = [
        {
          key: "cmcc.read",
          name: "查询示例",
          readOnly: true,
          parameters: ["iccid"],
          method: "GET",
          path: "/query/demo",
          tokenLimit: 1,
          akLimit: 1,
        },
        {
          key: "cmcc.write",
          name: "修改示例",
          readOnly: false,
          parameters: [],
          method: "GET",
          path: "/change/demo",
          tokenLimit: 1,
          akLimit: 1,
        },
      ];
    else if (path.endsWith("/jobs")) {
      const account = path.split("/").at(-3)!;
      if (req.method() === "POST") {
        const body = req.postDataJSON();
        calls.push({ account, ...body });
        (jobs[account] ??= []).unshift({
          id: calls.length,
          mode: body.query,
          state: "partial",
          total_count: body.iccids.length,
          processed_count: body.iccids.length,
          created_at: "2026-12-03 12:00:00",
          items: body.iccids.map((iccid: string, i: number) => ({
            id: i + 1,
            iccid,
            state: "partial",
            attempts: 3,
            synced: body.sync ? 1 : 0,
            reading_json: JSON.stringify({ imsi: "460130478058669" }),
            errors_json: JSON.stringify({ usage: "UPSTREAM" }),
          })),
        });
        data = { id: calls.length };
      } else data = jobs[account] || [];
    } else if (/\/jobs\/\d+\/cancel$/.test(path)) data = { requested: true };
    else if (/\/jobs\/\d+$/.test(path)) {
      const account = path.split("/").at(-4)!;
      data = (jobs[account] || []).find(
        (j) => j.id === Number(path.split("/").at(-1)),
      );
    } else {
      await route.fulfill({ status: 404, json: { code: 2001, message: path } });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  return calls;
}

test("按账户提交持久化任务，电信与供应商卡可选择，部分失败保留成功结果", async ({
  page,
}) => {
  const calls = await setup(page);
  await page.goto("/admin/sim-card-inventories");
  await expect(
    page.getByRole("checkbox", { name: `选择卡片 ${cards[4]!.iccid}` }),
  ).toBeDisabled();
  await page.getByRole("checkbox", { name: "选择本页可查询卡片" }).check();
  await page.getByRole("button", { name: /手动获取供应商信息/ }).click();
  const groups = page.getByRole("dialog", { name: "手动获取供应商信息" });
  await expect(groups).toContainText("已选择 4 张卡，分属 4 个账户");
  await groups.getByRole("button", { name: /测试账户44/ }).click();
  const dialog = page.getByRole("dialog", {
    name: "接口调试与任务 · 测试账户44",
  });
  await expect(dialog.getByRole("textbox", { name: /ICCID/ })).toHaveValue(
    cards[3]!.iccid,
  );
  await dialog
    .getByRole("combobox", { name: "查询内容" })
    .selectOption("details");
  await dialog.getByRole("checkbox", { name: "将成功结果写入本地" }).check();
  await dialog.getByRole("button", { name: "提交后台查询任务" }).click();
  await expect(dialog).toContainText("已写入成功结果");
  await expect(dialog).toContainText("UPSTREAM");
  expect(calls).toHaveLength(1);
  expect(calls[0]).toMatchObject({
    account: "44",
    query: "details",
    sync: true,
    iccids: [cards[3]!.iccid],
  });
  expect(calls[0].request_key.length).toBeGreaterThan(8);
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
  await expect(groups).toBeVisible();
  await groups.getByRole("button", { name: "关闭弹窗" }).click();
});

test("指定接口入口禁用修改类接口，并提交 JSON 参数到后台", async ({ page }) => {
  const calls = await setup(page);
  await page.goto("/admin/sim-card-inventories");
  await page
    .getByRole("checkbox", { name: `选择卡片 ${cards[0]!.iccid}` })
    .check();
  await page.getByRole("button", { name: /手动获取供应商信息/ }).click();
  const dialog = page.getByRole("dialog", {
    name: "接口调试与任务 · 测试账户11",
  });
  await dialog
    .getByRole("combobox", { name: "查询内容" })
    .selectOption("endpoint");
  await expect(dialog.locator('option[value="cmcc.write"]')).toHaveJSProperty(
    "disabled",
    true,
  );
  await dialog
    .getByRole("combobox", { name: "运营商接口" })
    .selectOption("cmcc.read");
  await dialog
    .getByRole("textbox", { name: "接口 JSON 参数" })
    .fill(JSON.stringify({ iccid: cards[0]!.iccid }));
  await dialog.getByRole("button", { name: "提交后台查询任务" }).click();
  await expect(dialog).toContainText("任务已提交到后台");
  expect(calls[0]).toMatchObject({
    query: "endpoint:cmcc.read",
    sync: false,
    all_cards: false,
    parameters: { iccid: cards[0]!.iccid },
  });
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
});

test("没有卡片编辑权限时可查询预览，查看用户无执行入口", async ({ page }) => {
  await setup(page, "OPERATOR", {
    "/sim_card_inventories": { view: true },
    "/carrier_accounts": { view: true, edit: true },
  });
  await page.goto("/admin/sim-card-inventories");
  await page
    .getByRole("checkbox", { name: `选择卡片 ${cards[0]!.iccid}` })
    .check();
  await page.getByRole("button", { name: /手动获取供应商信息/ }).click();
  const dialog = page.getByRole("dialog", {
    name: "接口调试与任务 · 测试账户11",
  });
  await expect(
    dialog.getByRole("button", { name: "提交后台查询任务" }),
  ).toBeVisible();
  await expect(
    dialog.getByRole("checkbox", { name: "将成功结果写入本地" }),
  ).toHaveCount(0);
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
  await setup(page, "VIEWER", { "/sim_card_inventories": { view: true } });
  await page.reload();
  await expect(
    page.getByRole("heading", { name: "库存卡管理" }).first(),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: /手动获取供应商信息/ }),
  ).toHaveCount(0);
});
