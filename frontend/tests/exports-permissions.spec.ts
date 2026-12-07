import { expect, test, type Page } from "@playwright/test";
import { readFile } from "node:fs/promises";
import { listCsv } from "../src/listExport";

async function fixture(page: Page, area = "admin") {
  const state = { permissions: { "/": { view: true } } as Record<string, Record<string, boolean>>, saves: 0, failSave: false, exports: [] as URL[] };
  const rows = Array.from({ length: 26 }, (_, i) => ({ id: i + 1, order_no: `000123456789012345${i}`, agent_name: "测试客户", sales_person_name: '测试,"单位"', status: "待审核", payment_status: "paid", total_amount: 0, total_quantity: 0, created_at: "2026-12-07T10:20:30" }));
  await page.addInitScript((actor) => {
    sessionStorage.setItem("iot_token", "export-permission-test");
    sessionStorage.setItem("iot_area", actor);
  }, area);
  await page.route("**/api/v1/**", async route => {
    const req = route.request(), url = new URL(req.url()), path = url.pathname;
    if (path.endsWith("/auth/me")) return route.fulfill({ json: { code: 0, data: { user: { id: 1, role_code: "SUPER_ADMIN", agent_level: 1 }, permissions: {} } } });
    if (/\/auth\/roles\/5\/permissions$/.test(path)) {
      if (req.method() === "PUT") {
        if (state.failSave) return route.fulfill({ status: 503, json: { code: 1001, message: "保存暂时失败" } });
        state.permissions = req.postDataJSON().permissions;
        state.saves++;
      }
      return route.fulfill({ json: { code: 0, data: { permissions: state.permissions } } });
    }
    if (path.endsWith("/list-preferences")) return route.fulfill({ json: { code: 0, data: { columns: [{ key: "key:total_amount", visible: false }, { key: "key:order_no", visible: true }] } } });
    if (path.endsWith("/export-data")) {
      state.exports.push(url);
      return route.fulfill({ json: { code: 0, data: rows } });
    }
    if (path.endsWith("/orders")) return route.fulfill({ json: { code: 0, items: rows.slice(0, 20), total: rows.length } });
    if (path.endsWith("/roles")) return route.fulfill({ json: { code: 0, items: [{ id: 5, name: "测试角色", code: "TEST", status: 1 }], total: 1 } });
    return route.fulfill({ json: { code: 0, data: [], items: [], total: 0 } });
  });
  return state;
}

for (const area of ["admin", "client"]) {
  test(`${area} 导出包含隐藏列和全部筛选结果，使用已查询条件`, async ({ page }) => {
    const state = await fixture(page, area);
    await page.goto(`/${area}/orders`);
    const table = page.locator(".list-table table").first();
    await expect(table.locator("tbody tr")).toHaveCount(20);
    await expect(table.getByRole("columnheader", { name: "订单金额", exact: true })).toHaveCount(0);
    const filter = page.getByRole("textbox", { name: area === "admin" ? "客户名称筛选" : "订单编号筛选", exact: true });
    await filter.fill("已查询编号");
    await filter.press("Enter");
    await expect(page.getByRole("button", { name: "导出数据", exact: true })).toBeEnabled();
    await filter.fill("尚未查询编号");
    const download = page.waitForEvent("download");
    await page.getByRole("button", { name: "导出数据", exact: true }).click();
    const csv = await readFile((await (await download).path())!, "utf8");
    expect(state.exports).toHaveLength(1);
    expect(state.exports[0]!.searchParams.get(area === "admin" ? "agent_name" : "order_no")).toBe("已查询编号");
    const lines = csv.trimEnd().split("\r\n");
    expect(lines).toHaveLength(27);
    expect(lines[0]).toContain('"订单金额"');
    expect(lines[0]!.split(",")).toHaveLength(area === "admin" ? 18 : 16);
    expect(csv).toContain('"\t00012345678901234525"');
    expect(csv).toContain('"¥0.00"');
    expect(csv).toContain('"已支付"');
    expect(csv).toContain('"测试,""单位"""');
    expect(csv).toContain('"2026-12-07 10:20:30"');
  });
}

test("客户端卡号导出沿用列表接口读取所有分页", async ({ page }) => {
  await fixture(page, "client");
  const requests: URLSearchParams[] = [];
  const cards = Array.from({ length: 105 }, (_, index) => ({
    id: index + 1,
    iccid: String(89860000000000000000n + BigInt(index)),
    customer_used_mb: 0,
  }));
  await page.route("**/api/v1/client/cards?**", route => {
    const params = new URL(route.request().url()).searchParams;
    const size = Number(params.get("size"));
    const offset = (Number(params.get("page")) - 1) * size;
    if (size === 100) requests.push(params);
    return route.fulfill({ json: { code: 0, items: cards.slice(offset, offset + size), total: cards.length } });
  });
  await page.goto("/client/cards");
  const filter = page.getByRole("textbox", { name: "ICCID筛选", exact: true });
  await filter.fill("8986");
  await filter.press("Enter");
  const button = page.getByRole("button", { name: "导出数据", exact: true });
  await expect(button).toBeEnabled();
  await filter.fill("1234");
  const download = page.waitForEvent("download");
  await button.click();
  const csv = await readFile((await (await download).path())!, "utf8");
  expect(requests.map(params => [params.get("page"), params.get("iccid")])).toEqual([["1", "8986"], ["2", "8986"]]);
  expect(csv.trimEnd().split("\r\n")).toHaveLength(106);
  expect(csv).toContain('"\t89860000000000000104"');
});

test("CSV 保留零值、长卡号与多行文本，并处理公式内容和空结果表头", () => {
  const columns = [{ key: "iccid", label: "ICCID" }, { key: "remark", label: "备注" }, { key: "n", label: "数量" }];
  const csv = listCsv([{ iccid: "89860000000000000001", remark: '含逗号,引号"和\n换行', n: 0 }, { remark: "=HYPERLINK(1)", n: false }], columns, (row, col) => row[col.key]);
  expect(csv).toContain('"\t89860000000000000001"');
  expect(csv).toContain('"含逗号,引号""和\n换行"');
  expect(csv).toContain('"\'');
  expect(csv).toContain('"0"');
  expect(csv).toContain('"false"');
  expect(listCsv([], columns, () => "")).toBe('\uFEFF"ICCID","备注","数量"\r\n');
});

test("权限按菜单、操作列和全部勾选，半选回显，保存失败可重试且保存后保留", async ({ page }, testInfo) => {
  const errors: string[] = [];
  page.on("pageerror", e => errors.push(e.message));
  const state = await fixture(page);
  await page.goto("/admin/roles");
  const open = () => page.getByRole("button", { name: "权限", exact: true }).click();
  await open();
  const dialog = page.getByRole("dialog");
  const all = dialog.getByRole("checkbox", { name: "全选所有权限", exact: true });
  const row = dialog.getByRole("checkbox", { name: "全选客户管理权限", exact: true });
  const col = dialog.getByRole("checkbox", { name: "全选查看权限", exact: true });
  const view = dialog.getByRole("checkbox", { name: "客户管理 查看", exact: true });
  await expect(all).toHaveJSProperty("indeterminate", true);
  await row.check();
  await expect(view).toBeChecked();
  await expect(dialog.getByRole("checkbox", { name: "客户管理 发送", exact: true })).toBeChecked();
  await col.check();
  await expect(dialog.getByRole("checkbox", { name: "销售订单 查看", exact: true })).toBeChecked();
  await view.uncheck();
  await expect(row).toHaveJSProperty("indeterminate", true);
  await expect(col).toHaveJSProperty("indeterminate", true);
  await all.check();
  await expect(dialog.locator('.permission-table input[type="checkbox"]:not(:checked)')).toHaveCount(0);
  await all.uncheck();
  await expect(dialog.locator('.permission-table input[type="checkbox"]:checked')).toHaveCount(0);
  await row.check();
  await page.screenshot({ path: testInfo.outputPath("iot-permissions-desktop.png") });
  state.failSave = true;
  await dialog.getByRole("button", { name: "保存权限", exact: true }).click();
  await expect(dialog.getByRole("alert")).toHaveText("保存暂时失败");
  await expect(row).toBeChecked();
  expect(state.saves).toBe(0);
  state.failSave = false;
  await dialog.getByRole("button", { name: "保存权限", exact: true }).click();
  await expect(dialog).toHaveCount(0);
  expect(state.saves).toBe(1);
  expect(Object.values(state.permissions["/agents"]!)).toEqual(Array(9).fill(true));
  await page.reload();
  await open();
  await expect(row).toBeChecked();
  await expect(all).toHaveJSProperty("indeterminate", true);
  await row.uncheck();
  await dialog.getByRole("button", { name: "取消", exact: true }).click();
  await open();
  await expect(row).toBeChecked();
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({ path: testInfo.outputPath("iot-permissions-mobile.png") });
  expect(errors).toEqual([]);
});


for (const area of ["admin", "client"]) {
  test(`${area} 划拨记录的手机号码和 IMSI 可显示、配置和导出`, async ({ page }) => {
    await fixture(page, area);
    const transfer = { id: 1, batch_no: "TEST-BATCH", iccid: "89860000000000000123", msisdn: "1064000000123", imsi: "460010000000123" };
    await page.route("**/api/v1/**/list-preferences?*", (route) =>
      route.fulfill({ json: { code: 0, data: { columns: [
        { key: "key:iccid", visible: true }, { key: "key:batch_no", visible: true },
      ] } } }),
    );
    await page.route("**/api/v1/**/card-transfers?*", (route) =>
      route.fulfill({ json: { code: 0, items: [transfer], total: 1 } }),
    );
    await page.goto(`/${area}/card-transfers`);
    const iccid = page.locator(".list-table thead th").filter({ hasText: /^ICCID$/ });
    await expect(iccid.locator("xpath=following-sibling::th[1]")).toHaveText("手机号码");
    await expect(iccid.locator("xpath=following-sibling::th[2]")).toHaveText("IMSI");
    await expect(iccid.locator("xpath=following-sibling::th[3]")).toHaveText("批次号");
    await expect(page.getByRole("cell", { name: transfer.msisdn })).toBeVisible();
    await expect(page.getByRole("cell", { name: transfer.imsi })).toBeVisible();
    await page.getByRole("button", { name: "列设置" }).click();
    const settings = page.getByRole("dialog", { name: "列设置" });
    await expect(settings.getByText("手机号码", { exact: true })).toBeVisible();
    await expect(settings.getByText("IMSI", { exact: true })).toBeVisible();
    await settings.getByRole("button", { name: "关闭弹窗" }).click();
    const download = page.waitForEvent("download");
    await page.getByRole("button", { name: "导出数据" }).click();
    const contents = await readFile((await (await download).path())!, "utf8");
    expect(contents).toContain('"ICCID","手机号码","IMSI"');
    expect(contents).toContain(transfer.msisdn);
    expect(contents).toContain(transfer.imsi);
  });
}

test("管理端四个列表使用指定字段打开详情，账号保留原值", async ({ page }) => {
  await fixture(page);
  const cases = [
    { resource: "card-types", label: "测试卡板", row: { id: 31, name: "测试卡板" } },
    { resource: "base-products", label: "测试套餐", row: { id: 32, name: "测试套餐" } },
    { resource: "roles", label: "测试角色", row: { id: 33, name: "测试角色", user_count: 3 } },
    { resource: "admin-users", label: "admin", row: { id: 34, login_account: "admin", email: "ops@example.test" } },
  ];
  for (const { resource, label, row } of cases) {
    await page.route(`**/api/v1/admin/${resource}?*`, (route) =>
      route.fulfill({ json: { code: 0, items: [row], total: 1 } }),
    );
    await page.route(`**/api/v1/admin/${resource}/${row.id}`, (route) =>
      route.fulfill({ json: { code: 0, data: row } }),
    );
    await page.goto(`/admin/${resource}`);
    await page.locator(".list-table").getByRole("button", { name: label, exact: true }).click();
    await expect(page.getByRole("dialog")).toContainText(label);
  }
});

test("商务人员打开页面及重置时默认查询在职，仍可查询全部", async ({ page }) => {
  await fixture(page);
  const queries: (string | null)[] = [];
  await page.route("**/api/v1/admin/business-persons?*", (route) => {
    queries.push(new URL(route.request().url()).searchParams.get("status"));
    return route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/admin/business-persons");
  const status = page.getByRole("combobox", { name: "任职状态筛选" });
  await expect(status).toHaveValue("1");
  await expect.poll(() => queries.at(-1)).toBe("1");
  await status.selectOption("");
  await page.getByRole("button", { name: "查询", exact: true }).click();
  await expect.poll(() => queries.at(-1)).toBeNull();
  await page.getByRole("button", { name: "重置", exact: true }).click();
  await expect(status).toHaveValue("1");
  await expect.poll(() => queries.at(-1)).toBe("1");
});
