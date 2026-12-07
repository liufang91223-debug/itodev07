import { expect, test, type Page } from "@playwright/test";

type Choice = { key: string; visible: boolean };
async function fixture(page: Page, area: "admin" | "client") {
  const state = {
    account: 1,
    failLoad: false,
    failSave: false,
    empty: false,
    writes: 0,
  };
  const saved = new Map<string, Choice[]>();
  await page.addInitScript((actor) => {
    sessionStorage.setItem("iot_token", "column-settings-fixture");
    sessionStorage.setItem("iot_area", actor);
  }, area);
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      url = new URL(req.url()),
      path = url.pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: {
            user: {
              id: state.account,
              role_code: "SUPER_ADMIN",
              agent_level: 1,
            },
            permissions: {},
          },
        },
      });
    if (path.endsWith("/list-preferences")) {
      const key = `${state.account}|${url.searchParams.get("list_key")}`;
      if (req.method() === "PUT") {
        if (state.failSave)
          return route.fulfill({
            status: 503,
            json: { code: 1001, message: "保存暂时失败" },
          });
        state.writes++;
        saved.set(key, req.postDataJSON().columns);
      } else if (state.failLoad)
        return route.fulfill({
          status: 503,
          json: { code: 1001, message: "读取暂时失败" },
        });
      return route.fulfill({
        json: { code: 0, data: { columns: saved.get(key) || [] } },
      });
    }
    if (path.endsWith("/filter-options"))
      return route.fulfill({
        json: { code: 0, data: { statuses: {}, suppliers: [], accounts: [] } },
      });
    if (path.endsWith("/agents/form-options"))
      return route.fulfill({
        json: { code: 0, data: { managers: [], parents: [] } },
      });
    const items = state.empty
      ? []
      : [1, 2].map((id) => ({
          id,
          name: `客户${id}`,
          iccid: `8986000000000000000${id}`,
          msisdn: `106000000000${id}`,
          login_account: `account${id}`,
          agent_name: `单位${id}`,
          product_name: `套餐${id}`,
          phone: `1380000000${id}`,
          status: 1,
          agent_level: 1,
          created_at: "2026-12-07 10:00:00",
        }));
    return route.fulfill({
      json: { code: 0, data: [], items, total: items.length },
    });
  });
  const resource = area === "admin" ? "agents" : "cards";
  await page.goto(`/${area}/${resource}`);
  return { state, saved, resource };
}

test("旧配置自动补充新增列，拖动排序后保存，重新进入列表生效", async ({
  page,
}, testInfo) => {
  const { saved } = await fixture(page, "admin");
  await page.getByRole("button", { name: "列设置", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "列设置", exact: true });
  const original = await dialog
    .getByRole("switch")
    .evaluateAll((nodes) =>
      nodes.map((node) =>
        node.getAttribute("aria-label")!.replace("显示列 ", ""),
      ),
    );
  await page.screenshot({ path: testInfo.outputPath("iot-column-settings-desktop.png") });
  await dialog.getByRole("button", { name: "保存", exact: true }).click();
  const key = [...saved.keys()][0]!;
  const defaults = saved.get(key)!;
  saved.set(key, [
    { key: "label:已删除的旧字段", visible: false },
    { ...defaults[1]!, visible: false },
    { ...defaults[0]!, visible: true },
  ]);
  await page.reload();
  await page.getByRole("button", { name: "列设置", exact: true }).click();
  const rows = dialog.getByRole("listitem");
  await expect(rows).toHaveCount(defaults.length);
  await expect(dialog.getByRole("switch").first()).not.toBeChecked();
  await expect(dialog.getByRole("switch").nth(2)).toBeChecked();
  await rows.nth(2).dragTo(rows.first());
  await expect(rows.first()).toContainText(original[2]!);
  await dialog.getByRole("button", { name: "保存", exact: true }).click();
  await page.goto("/admin/base-products");
  await page.goto("/admin/agents");
  await page.getByRole("button", { name: "列设置", exact: true }).click();
  await expect(rows.first()).toContainText(original[2]!);
  await expect(
    dialog.getByRole("switch", { name: `显示列 ${original[1]}`, exact: true }),
  ).not.toBeChecked();
});

for (const area of ["admin", "client"] as const) {
  test(`${area} 列显隐和顺序保存后刷新恢复，账号和列表配置独立`, async ({
    page,
  }) => {
    const errors: string[] = [];
    page.on("pageerror", (e) => errors.push(e.message));
    const { state, saved, resource } = await fixture(page, area);
    const table = page.locator(".list-table table").first();
    await expect(table.locator("tbody tr")).toHaveCount(2);
    const headers = await table.locator("thead th").allTextContents();
    const values = await table
      .locator("tbody tr")
      .first()
      .locator("td")
      .allTextContents();
    await page.getByRole("button", { name: "列设置", exact: true }).click();
    const dialog = page.getByRole("dialog", { name: "列设置", exact: true });
    const labels = await dialog
      .getByRole("switch")
      .evaluateAll((nodes) =>
        nodes.map((n) => n.getAttribute("aria-label")!.replace("显示列 ", "")),
      );
    expect(labels.length).toBeGreaterThan(3);
    await expect(dialog.getByRole("switch").first()).toBeChecked();
    await dialog
      .getByRole("button", { name: `选择列 ${labels[2]}`, exact: true })
      .click();
    await dialog.getByRole("button", { name: "上移所选列" }).click();
    await dialog.getByRole("button", { name: "上移所选列" }).click();
    await dialog
      .getByRole("switch", { name: `显示列 ${labels[1]}`, exact: true })
      .uncheck();
    await dialog.getByRole("button", { name: "保存", exact: true }).click();
    await expect(dialog).not.toBeVisible();
    expect(state.writes).toBe(1);
    const layout = [...saved.values()][0]!;
    expect(layout[0]!.visible).toBe(true);
    const expectedLabels = [labels[2], labels[0], ...labels.slice(3)];
    const fixed = headers
      .map((text, i) => ({ text: text.trim(), i }))
      .filter(({ text }) => !labels.includes(text));
    const expectedHeaders = [
      ...fixed.filter((x) => !x.text).map((x) => x.text),
      ...expectedLabels,
      ...fixed.filter((x) => x.text).map((x) => x.text),
    ];
    const expectedValues = expectedHeaders.map(
      (label) => values[headers.findIndex((text) => text.trim() === label)]!,
    );
    await expect(table.locator("thead th")).toHaveText(expectedHeaders);
    await expect(table.locator("tbody tr").first().locator("td")).toHaveText(
      expectedValues,
    );
    await page.getByRole("button", { name: "查询", exact: true }).click();
    await expect(table.locator("tbody tr").first().locator("td")).toHaveText(
      expectedValues,
    );
    await page.reload();
    await expect(table.locator("thead th")).toHaveText(expectedHeaders);
    await expect(table.locator("tbody tr").first().locator("td")).toHaveText(
      expectedValues,
    );
    const selection = table
      .locator("tbody tr")
      .first()
      .locator('input[type="checkbox"]');
    if (await selection.count()) {
      await selection.check();
      await expect(selection).toBeChecked();
    }
    await page.goto(
      `/${area}/${area === "admin" ? "base-products" : "orders"}`,
    );
    await page
      .getByRole("button", { name: "列设置", exact: true })
      .first()
      .click();
    await expect(dialog.getByRole("switch").first()).toBeChecked();
    expect(
      await dialog
        .getByRole("switch")
        .evaluateAll((nodes) =>
          nodes.every((n) => (n as HTMLInputElement).checked),
        ),
    ).toBe(true);
    await dialog.getByRole("button", { name: "取消", exact: true }).click();
    state.account = 2;
    await page.goto(`/${area}/${resource}`);
    await page.reload();
    await expect(table.locator("thead th")).toHaveText(
      headers.map((x) => x.trim()),
    );
    state.account = 1;
    await page.reload();
    await expect(table.locator("thead th")).toHaveText(expectedHeaders);
    await page.getByRole("button", { name: "列设置", exact: true }).click();
    await dialog.getByRole("button", { name: "恢复默认", exact: true }).click();
    await dialog.getByRole("button", { name: "保存", exact: true }).click();
    await expect(table.locator("thead th")).toHaveText(
      headers.map((x) => x.trim()),
    );
    expect(errors).toEqual([]);
  });
}

test("空列表也可设置，取消不写入，保存失败可重试且手机弹窗适配", async ({
  page,
}, testInfo) => {
  const { state } = await fixture(page, "admin");
  state.empty = true;
  await page.reload();
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole("button", { name: "列设置", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "列设置", exact: true });
  await expect(dialog).toBeVisible();
  const bounds = (await dialog.boundingBox())!;
  expect(bounds.x).toBeGreaterThanOrEqual(0);
  expect(bounds.x + bounds.width).toBeLessThanOrEqual(390);
  await dialog.getByRole("switch").first().uncheck();
  await dialog.getByRole("button", { name: "取消", exact: true }).click();
  expect(state.writes).toBe(0);
  await page.getByRole("button", { name: "列设置", exact: true }).click();
  await expect(dialog.getByRole("switch").first()).toBeChecked();
  const switches = dialog.getByRole("switch");
  for (const toggle of await switches.all()) await toggle.uncheck();
  await expect(
    dialog.getByRole("button", { name: "保存", exact: true }),
  ).toBeDisabled();
  await dialog.getByRole("button", { name: "全部显示", exact: true }).click();
  state.failSave = true;
  await dialog.getByRole("button", { name: "保存", exact: true }).click();
  await expect(dialog.getByRole("alert")).toContainText("保存暂时失败");
  await expect(dialog).toBeVisible();
  state.failSave = false;
  await dialog.getByRole("button", { name: "保存", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(state.writes).toBe(1);
  state.failLoad = true;
  await page.reload();
  await page.getByRole("button", { name: "列设置", exact: true }).click();
  await expect(
    dialog.getByRole("button", { name: "保存", exact: true }),
  ).toBeDisabled();
  state.failLoad = false;
  await dialog.getByRole("button", { name: "重新加载", exact: true }).click();
  await expect(
    dialog.getByRole("button", { name: "保存", exact: true }),
  ).toBeEnabled();
  await page.screenshot({ path: testInfo.outputPath("iot-column-settings-mobile.png") });
});
