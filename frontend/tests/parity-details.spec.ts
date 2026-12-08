import { test, expect } from "@playwright/test";

test("客户上级随层级联动选择名称，一级客户不显示上级", async ({ page }) => {
  let saved: any;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "parity-test");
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
    if (path.endsWith("/agents/form-options"))
      return route.fulfill({
        json: {
          code: 0,
          data: {
            managers: [{ id: 9, name: "客户经理" }],
            parents: [
              { id: 11, name: "一级客户甲", agent_level: 1 },
              { id: 12, name: "二级客户乙", agent_level: 2 },
            ],
          },
        },
      });
    if (path.endsWith("/regions"))
      return route.fulfill({ json: { code: 0, data: { items: [] } } });
    if (req.method() === "POST") {
      saved = req.postDataJSON();
      return route.fulfill({ json: { code: 0, data: { id: 99 } } });
    }
    return route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/admin/agents");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog", {
    name: "新增客户管理",
    exact: true,
  });
  await expect(dialog).toBeVisible();
  const level = dialog.getByRole("combobox", { name: /^客户层级/ });
  const parent = dialog.getByRole("combobox", { name: /^上级客户/ });
  await expect(parent).toHaveCount(0);
  await level.selectOption("2");
  await expect(parent.locator("option")).toHaveCount(2);
  await parent.selectOption({ label: "一级客户甲" });
  await level.selectOption("3");
  await expect(parent).toHaveValue("");
  await expect(parent.locator("option")).toHaveCount(2);
  await parent.selectOption({ label: "二级客户乙" });
  await dialog.getByLabel(/^客户名称/).fill("三级客户");
  await dialog.getByRole("combobox", { name: /^客户经理/ }).selectOption("9");
  await dialog.getByRole("button", { name: "确认保存", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(saved).toMatchObject({ agent_level: 3, parent_id: 12 });
});

test("客户端划拨按名称选择直接下级，收回时不提交目标", async ({ page }) => {
  const writes: any[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "parity-test");
    sessionStorage.setItem("iot_area", "client");
  });
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: {
            user: { id: 1, name: "一级单位", agent_level: 1 },
            permissions: {},
          },
        },
      });
    if (path.endsWith("/card-transfers/import-iccids")) {
      expect(req.headers()["content-type"]).toContain("multipart/form-data");
      return route.fulfill({ json: { code: 0, data: { iccids: ["89860000000000000001"] } } });
    }
    if (path.endsWith("/card-transfers/form-options"))
      return route.fulfill({
        json: {
          code: 0,
          data: { targets: [{ id: 22, name: "有效下级单位" }] },
        },
      });
    if (req.method() === "POST") {
      writes.push(req.postDataJSON());
      return route.fulfill({ json: { code: 0, data: { success_count: 1 } } });
    }
    return route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/client/card-transfers");
  await page
    .getByRole("button", { name: /划拨|新增/ })
    .last()
    .click();
  const dialog = page.getByRole("dialog");
  const target = dialog.getByRole("combobox", { name: /^目标单位/ });
  await expect(
    dialog.getByRole("combobox", { name: /^操作类型/ }).locator("option"),
  ).toHaveText(["请选择", "划拨至直接下级", "收回至本单位"]);
  await expect(target.locator("option")).toHaveCount(2);
  await target.selectOption({ label: "有效下级单位" });
  await dialog.getByLabel(/ICCID/).fill("89860000000000000001");
  await dialog.getByRole("button", { name: "确认保存", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(writes[0].target_agent_id).toBe(22);
  await page
    .getByRole("button", { name: /划拨|新增/ })
    .last()
    .click();
  await dialog
    .getByRole("combobox", { name: /^操作类型/ })
    .selectOption("revert");
  await expect(target).toHaveCount(0);
  await dialog.getByLabel("导入 Excel").setInputFiles({
    name: "cards.xlsx",
    mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    buffer: Buffer.from("Excel upload fixture"),
  });
  await expect(dialog.getByRole("textbox", { name: /卡号列表/ })).toHaveValue("89860000000000000001");
  await dialog.getByRole("button", { name: "确认保存", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect(writes[1]).toMatchObject({
    transfer_type: "revert", iccids: ["89860000000000000001"], iccid_only: true,
  });
  expect(writes[1].target_agent_id).toBeUndefined();
});

test("批次状态筛选、完整详情和备注保存，不把批次删除当撤销入库", async ({
  page,
}) => {
  const queries: URL[] = [],
    writes: any[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "parity-test");
    sessionStorage.setItem("iot_area", "admin");
  });
  const row = {
    id: 4,
    batch_no: "RK-PARITY",
    supplier_name: "供应商",
    carrier_account_name: "移动账户",
    product_name: "账户套餐",
    total_count: 2,
    success_count: 2,
    fail_count: 0,
    inventory_count: 2,
    status: "成功",
    apn_params: "CMIOT",
    cycle_quantity: 3,
    remarks: "原备注",
  };
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      url = new URL(req.url()),
      path = url.pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          code: 0,
          data: { user: { role_code: "SUPER_ADMIN" }, permissions: {} },
        },
      });
    if (req.method() === "PUT") {
      writes.push(req.postDataJSON());
      return route.fulfill({ json: { code: 0, data: row } });
    }
    if (path.endsWith("/inventory-batches/4"))
      return route.fulfill({ json: { code: 0, data: row } });
    if (path.endsWith("/inventory-batches")) {
      queries.push(url);
      return route.fulfill({ json: { code: 0, items: [row], total: 1 } });
    }
    return route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/admin/sim-card-inventories");
  await page.getByRole("button", { name: "查看入库批次", exact: true }).click();
  const list = page.getByRole("dialog", { name: "入库批次", exact: true });
  await expect(list.locator(".status-badge")).toHaveText("成功");
  await list
    .getByRole("combobox", { name: /批次状态筛选/ })
    .selectOption("成功");
  await list.getByRole("button", { name: "搜索批次", exact: true }).click();
  await expect
    .poll(() => queries.at(-1)?.searchParams.get("status"))
    .toBe("成功");
  await list.getByRole("button", { name: "批次详情", exact: true }).click();
  const detail = page.getByRole("dialog", {
    name: "批次详情 · RK-PARITY",
    exact: true,
  });
  await expect(detail).toContainText("CMIOT");
  await expect(detail).toContainText("关联卡片总数（含已出库）");
  await expect(detail.locator(".status-badge")).toHaveText("成功");
  await expect(detail.locator(".status-badge")).toHaveClass(/positive/);
  await expect(
    detail.getByRole("button", { name: "删除空批次", exact: true }),
  ).toHaveCount(0);
  await detail.getByLabel("批次备注", { exact: true }).fill("核对后的备注");
  await detail
    .getByRole("button", { name: "保存批次备注", exact: true })
    .click();
  await expect(detail.getByRole("status")).toContainText("批次备注已保存");
  expect(writes).toEqual([{ remarks: "核对后的备注" }]);
  await detail
    .getByRole("button", { name: "查看本批次收发记录", exact: true })
    .click();
  await expect(page).toHaveURL(/batch_id=4/);
  await expect(page).toHaveURL(/scope=history/);
});
