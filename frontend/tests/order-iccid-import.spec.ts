import { test, expect, type Page } from "@playwright/test";

const a = "89860000000000000001",
  b = "89860000000000000002";
const file = {
  name: "cards.xlsx",
  mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  buffer: Buffer.from("excel-transport-fixture"),
};
function report(passed = 2, failed = 1) {
  return {
    total: passed + failed,
    matched_count: passed,
    failed_count: failed,
    matched: passed ? [{ row: 2, iccid: a, id: 81 }] : [],
    errors: failed
      ? [{ row: 4, iccid: b, reason: "库存卡不在库或已分配" }]
      : [],
    error_file: failed
      ? {
          name: "order-iccid-errors.xlsx",
          base64: Buffer.from("error-workbook-transport").toString("base64"),
        }
      : undefined,
  };
}
async function fixture(
  page: Page,
  mode: "partial" | "zero" | "retry" | "invalid" = "partial",
) {
  const item = {
    id: 61,
    agent_product_id: 11,
    base_product_id: 12,
    product_name: "客户套餐",
    quantity: 2,
    card_material: "普通插拔卡",
    card_size: "标准卡",
    card_type_desc: "普通插拔卡 标准卡",
    subtotal: 24,
  };
  const order: Record<string, any> = {
    id: 71,
    order_no: "EXCEL-VERIFY",
    agent_id: 9,
    status: "处理中",
    total_amount: 24,
    total_quantity: 2,
    reserved_amount: 24,
    settlement_status: "reserved",
    delivery_method: "自提",
    items: [item],
    projects: [
      {
        ...item,
        project_no: "PROJ-71-001",
        sub_projects: [
          {
            sub_no: "PROJ-71-001-1",
            quantity: 2,
            allocated_count: 0,
            project_status: "待划拨",
            project_config: {
              supplier_id: 21,
              carrier_account_id: 31,
              carrier_product_id: 41,
            },
          },
        ],
      },
    ],
  };
  const batches: any[] = [],
    calls: { path: string; text: string }[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "excel-test");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    let data: any = {};
    if (path.endsWith("/auth/me"))
      data = {
        user: { role_code: "OPERATOR" },
        permissions: {
          "/agent_purchase_orders": { view: true, operate: true },
        },
      };
    else if (path.endsWith("/stock/import-excel")) {
      calls.push({ path, text: req.postDataBuffer()?.toString() || "" });
      expect(req.headers()["content-type"]).toContain("multipart/form-data");
      if (mode === "invalid") {
        await route.fulfill({
          status: 400,
          json: {
            code: 400,
            message: "未找到 ICCID 列，只识别列名为 ICCID 的数据",
          },
        });
        return;
      }
      data = report();
    } else if (path.endsWith("/allocate-excel")) {
      calls.push({ path, text: req.postDataBuffer()?.toString() || "" });
      if (
        mode === "retry" &&
        calls.filter((c) => c.path.endsWith("/allocate-excel")).length === 1
      ) {
        await route.fulfill({
          status: 503,
          json: { code: 503, message: "网络暂时不可用，请重试" },
        });
        return;
      }
      data = {
        id: 91,
        success: mode === "zero" ? 0 : 1,
        import: report(mode === "zero" ? 0 : 1, mode === "zero" ? 3 : 2),
      };
      if (mode !== "zero") {
        batches.push({
          id: 91,
          batch_no: "ALLOC-EXCEL",
          success_count: 1,
          fail_count: 2,
          delivery_method: "自提",
        });
        order.projects[0].sub_projects[0].allocated_count = 1;
      }
    } else if (path.endsWith("/import-errors")) {
      expect(req.headers().authorization).toBe("Bearer excel-test");
      await route.fulfill({
        contentType:
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        body: Buffer.from("historical-error-workbook"),
      });
      return;
    } else if (path.endsWith("/fulfillment-options"))
      data = {
        products: [],
        materials: {},
        pools: [],
        suppliers: [],
        accounts: [],
        carrier_products: [],
        addresses: [],
      };
    else if (path.endsWith("/deliveries")) data = batches;
    else if (path.endsWith("/stock")) {
      await route.fulfill({ json: { code: 0, items: [], total: 0 } });
      return;
    } else if (path.endsWith("/orders/71")) data = order;
    else if (path.endsWith("/orders")) {
      await route.fulfill({ json: { code: 0, items: [order], total: 1 } });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/orders");
  await page.getByRole("button", { name: "订单交付", exact: true }).click();
  await page.getByRole("button", { name: "选卡交付", exact: true }).click();
  const dialog = page.getByRole("dialog", {
    name: "库存选卡与分批交付",
    exact: true,
  });
  await dialog.getByLabel("选卡方式").selectOption("excel");
  return { dialog, calls };
}

test("Excel预览、失败文件、确认时重新核验及历史下载", async ({ page }) => {
  const { dialog, calls } = await fixture(page);
  await expect(
    dialog.getByRole("button", { name: "确认交付本批" }),
  ).toBeDisabled();
  await dialog.getByLabel("导入ICCID文件").setInputFiles(file);
  await expect(dialog).toContainText("共 3 行，通过 2 行，失败 1 行");
  await expect(dialog).toContainText("库存卡不在库或已分配");
  const previewDownload = page.waitForEvent("download");
  await dialog.getByRole("button", { name: "下载失败明细 Excel" }).click();
  expect((await previewDownload).suggestedFilename()).toBe(
    "order-iccid-errors.xlsx",
  );
  await dialog.getByRole("button", { name: "确认交付本批" }).click();
  await expect(dialog).toBeHidden();
  const main = page.getByRole("dialog", {
    name: "订单交付 · EXCEL-VERIFY",
    exact: true,
  });
  await expect(main).toContainText("本批成功交付 1 张，跳过 2 行");
  await expect(main).toContainText("共 3 行，通过 1 行，失败 2 行");
  const historyDownload = page.waitForEvent("download");
  await main.getByRole("button", { name: "下载导入失败明细" }).click();
  expect((await historyDownload).suggestedFilename()).toContain("ALLOC-EXCEL");
  const committed = calls.find((c) => c.path.endsWith("/allocate-excel"))!;
  expect(committed.text).toContain('name="file"; filename="cards.xlsx"');
  expect(committed.text).toContain('name="logistics"');
  expect(committed.text).toContain('"delivery_method":"自提"');
});

test("全部卡号在提交时失效会保留错误报告且不提示交付成功", async ({ page }) => {
  const { dialog } = await fixture(page, "zero");
  await dialog.getByLabel("导入ICCID文件").setInputFiles(file);
  await expect(
    dialog.getByRole("button", { name: "确认交付本批" }),
  ).toBeEnabled();
  await dialog.getByRole("button", { name: "确认交付本批" }).click();
  await expect(dialog.getByRole("alert")).toContainText("未执行划拨");
  await expect(dialog).toContainText("共 3 行，通过 0 行，失败 3 行");
  await expect(
    dialog.getByRole("button", { name: "确认交付本批" }),
  ).toBeDisabled();
  await expect(
    dialog.getByRole("button", { name: "下载失败明细 Excel" }),
  ).toBeEnabled();
});

test("提交网络失败后重试复用幂等编号", async ({ page }) => {
  const { dialog, calls } = await fixture(page, "retry");
  await dialog.getByLabel("导入ICCID文件").setInputFiles(file);
  await expect(
    dialog.getByRole("button", { name: "确认交付本批" }),
  ).toBeEnabled();
  await dialog.getByRole("button", { name: "确认交付本批" }).click();
  await expect(dialog.getByRole("alert")).toContainText("请重试");
  await dialog.getByRole("button", { name: "确认交付本批" }).click();
  await expect(dialog).toBeHidden();
  const keys = calls
    .filter((c) => c.path.endsWith("/allocate-excel"))
    .map((c) => c.text.match(/name="idempotency_key"\r\n\r\n([^\r]+)/)?.[1]);
  expect(keys).toHaveLength(2);
  expect(keys[0]).toMatch(/^[a-zA-Z0-9_-]{16,64}$/);
  expect(keys[0]).toBe(keys[1]);
});

test("不符合Excel列要求的文件阻止交付", async ({ page }) => {
  const { dialog, calls } = await fixture(page, "invalid");
  await dialog.getByLabel("导入ICCID文件").setInputFiles(file);
  await expect(dialog.getByRole("alert")).toContainText("未找到 ICCID 列");
  await expect(
    dialog.getByRole("button", { name: "确认交付本批" }),
  ).toBeDisabled();
  expect(calls.filter((c) => c.path.endsWith("/allocate-excel"))).toHaveLength(
    0,
  );
});
