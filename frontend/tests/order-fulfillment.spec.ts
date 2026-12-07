import { test, expect, type Page } from "@playwright/test";

async function fixture(page: Page, operate = true) {
  const order: Record<string, any> = {
    id: 71,
    order_no: "ORDER-DELIVERY-VERIFY",
    agent_id: 9,
    status: "待审核",
    total_amount: 0,
    total_quantity: 0,
    reserved_amount: 0,
    settled_amount: 0,
    settlement_status: "unconfirmed",
    payment_status: "unpaid",
    delivery_method: "自提",
    items: [],
    projects: [],
  };
  const batches: Record<string, any>[] = [],
    writes: Record<string, any>[] = [];
  const options: Record<string, any> = {
    products: [
      {
        id: 11,
        base_product_id: 12,
        name: "客户移动100MB",
        billing_mode: "prepay",
      },
    ],
    materials: { 普通插拔卡: ["标准卡", "三切卡"] },
    pools: [{ id: 99, base_product_id: 999, name: "其他套餐的流量池" }],
    suppliers: [{ id: 21, name: "已维护供应商" }],
    accounts: [{ id: 31, supplier_id: 21, name: "移动查询账户" }],
    carrier_products: [
      { id: 41, carrier_account_id: 31, name: "移动100MB运营商套餐" },
    ],
    addresses: [
      {
        id: 51,
        receiver_name: "张先生",
        phone: "13800000000",
        region: "广东省 深圳市",
        detail_address: "测试路1号",
      },
    ],
  };
  let failDelivery = true;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "order-test");
    sessionStorage.setItem("iot_area", "admin");
    Object.defineProperty(crypto, "randomUUID", { value: undefined });
  });
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname,
      method = req.method();
    let data: any = {};
    const body =
      method === "GET" || method === "DELETE" ? {} : req.postDataJSON() || {};
    if (method !== "GET") writes.push({ path, method, body });
    if (path.endsWith("/auth/me"))
      data = {
        user: { role_code: "OPERATOR" },
        permissions: { "/agent_purchase_orders": { view: true, operate } },
      };
    else if (path.endsWith("/fulfillment-options")) data = options;
    else if (path.endsWith("/customer-pools")) {
      if (body.pool_name === "重复池") {
        await route.fulfill({
          status: 409,
          json: { code: 409, message: "该客户已存在同名流量池" },
        });
        return;
      }
      data = { id: 73, name: body.pool_name, base_product_id: 12 };
      options.pools.push(data);
    } else if (/\/items(?:\/\d+)?$/.test(path)) {
      if (method === "DELETE") order.items = [];
      else
        order.items = [
          {
            ...body,
            id: 61,
            base_product_id: 12,
            product_name: "客户移动100MB",
            card_type_desc: `${body.card_material} ${body.card_size}`,
            package_fee: body.quantity * 10,
            card_fee: body.quantity * 2,
            subtotal: body.quantity * 12,
            remarks: body.remark,
          },
        ];
      order.total_quantity = order.items[0]?.quantity || 0;
      order.total_amount = order.total_quantity * 12;
      order.projects = [];
    } else if (path.endsWith("/confirm-funds")) {
      order.settlement_status = "manual";
      order.payment_status = body.payment_status;
      order.payment_note = body.payment_note;
      order.reserved_amount = 0;
    } else if (path.endsWith("/init-project"))
      order.projects = [
        {
          ...order.items[0],
          project_no: "PROJ-71-001",
          sub_projects: [
            {
              sub_no: "PROJ-71-001-1",
              quantity: 2,
              allocated_count: 0,
              project_status: "待审核",
            },
          ],
        },
      ];
    else if (path.endsWith("/approve")) {
      const sub = order.projects[0].sub_projects[0];
      sub.project_config = body;
      sub.project_status = "待划拨";
      order.status = "处理中";
    } else if (path.endsWith("/stock")) {
      await route.fulfill({
        json: {
          code: 0,
          items: [{ id: 81, iccid: "89860000000000000001" }],
          total: 1,
        },
      });
      return;
    } else if (path.endsWith("/allocate")) {
      if (failDelivery) {
        failDelivery = false;
        await route.fulfill({
          status: 409,
          json: { code: 4090, message: "所选库存状态变更，交付已回滚" },
        });
        return;
      }
      const subs = order.projects[0].sub_projects,
        sub = subs[subs.length - 1];
      sub.project_status = "已划拨";
      sub.allocated_count = 1;
      batches.push({
        id: 91 + batches.length,
        batch_no: `ALLOC-${batches.length + 1}`,
        project_no: sub.sub_no,
        success_count: 1,
        ...body.logistics,
      });
      if (batches.length === 1)
        subs.push({
          ...sub,
          sub_no: "PROJ-71-001-2",
          quantity: 1,
          allocated_count: 0,
          project_status: "待划拨",
        });
      else {
        order.status = "已完成";
        order.settlement_status = "manual";
        order.settled_amount = 0;
        order.reserved_amount = 0;
      }
    } else if (path.endsWith("/logistics")) {
      Object.assign(path.includes("/deliveries/") ? batches[0] : order, body);
    } else if (path.endsWith("/cards")) {
      await route.fulfill({
        json: {
          code: 0,
          items: [{ id: 1, iccid: "89860000000000000001", status: "成功" }],
          total: 1,
        },
      });
      return;
    } else if (path.endsWith("/deliveries")) data = batches;
    else if (path.endsWith("/orders/71")) data = order;
    else if (path.endsWith("/orders")) {
      await route.fulfill({ json: { code: 0, items: [order], total: 1 } });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/orders");
  await page.getByRole("button", { name: "订单交付", exact: true }).click();
  return { order, batches, writes, options };
}

test("管理端商品维护、审批、两批交付与物流贯通，失败重试保留幂等编号", async ({
  page,
}) => {
  const { writes } = await fixture(page);
  const main = page.getByRole("dialog", {
    name: "订单交付 · ORDER-DELIVERY-VERIFY",
    exact: true,
  });
  await main.getByRole("button", { name: "添加商品", exact: true }).click();
  let dialog = page.getByRole("dialog", { name: "添加商品明细", exact: true });
  await dialog.getByRole("combobox", { name: /^客户套餐/ }).selectOption("11");
  await dialog.getByLabel("数量", { exact: true }).fill("2");
  await dialog.getByRole("button", { name: "保存明细并重算" }).click();
  await expect(main).toContainText("¥24.00");
  await main.getByRole("button", { name: "编辑", exact: true }).click();
  dialog = page.getByRole("dialog", { name: "编辑商品明细", exact: true });
  await dialog.getByLabel("数量", { exact: true }).fill("3");
  await dialog.getByRole("button", { name: "保存明细并重算" }).click();
  await expect(main).toContainText("¥36.00");
  await main.getByRole("button", { name: "查看详情", exact: true }).click();
  await page
    .getByRole("dialog", { name: "商品明细详情", exact: true })
    .getByRole("button", { name: "删除", exact: true })
    .click();
  await page
    .getByRole("dialog", { name: "删除商品明细", exact: true })
    .getByRole("button", { name: "确认删除", exact: true })
    .click();
  await expect(main).toContainText("暂无商品明细");
  await main.getByRole("button", { name: "添加商品", exact: true }).click();
  dialog = page.getByRole("dialog", { name: "添加商品明细", exact: true });
  await dialog.getByRole("combobox", { name: /^客户套餐/ }).selectOption("11");
  await dialog.getByLabel("数量", { exact: true }).fill("2");
  await dialog.getByRole("button", { name: "保存明细并重算" }).click();
  await main.getByRole("button", { name: "确认订单金额", exact: true }).click();
  await page.getByRole("button", { name: "确认并继续" }).click();
  await expect(main).toContainText("人工确认，不占用金额");
  await main.getByRole("button", { name: "生成订单项目" }).click();
  await main.getByRole("button", { name: "配置 / 审批" }).click();
  dialog = page.getByRole("dialog", { name: "项目配置与审批", exact: true });
  await dialog.getByRole("combobox", { name: /^供应商/ }).selectOption("21");
  await dialog
    .getByRole("combobox", { name: /^运营商账户/ })
    .selectOption("31");
  await dialog
    .getByRole("combobox", { name: /^运营商套餐/ })
    .selectOption("41");
  await dialog.getByRole("button", { name: "审核通过" }).click();
  await main.getByRole("button", { name: "选卡交付" }).click();
  dialog = page.getByRole("dialog", {
    name: "库存选卡与分批交付",
    exact: true,
  });
  await dialog
    .getByRole("checkbox", { name: "选择 89860000000000000001" })
    .check();
  await dialog.getByRole("button", { name: "确认交付本批" }).click();
  await expect(dialog.getByRole("alert")).toContainText("交付已回滚");
  await dialog.getByRole("button", { name: "确认交付本批" }).click();
  await expect(main).toContainText("已交付 1 张 · 待交付 1 张");
  const attempts = writes.filter((w) => w.path.endsWith("/allocate"));
  expect(attempts[0].body.idempotency_key).toMatch(/^[a-f0-9]{32}$/);
  expect(attempts[0].body).toEqual(attempts[1].body);
  await main.getByRole("button", { name: "选卡交付" }).click();
  dialog = page.getByRole("dialog", {
    name: "库存选卡与分批交付",
    exact: true,
  });
  await dialog
    .getByRole("combobox", { name: /^选卡方式/ })
    .selectOption("paste");
  await dialog
    .getByLabel("待交付卡号", { exact: true })
    .fill("89860000000000000002\n89860000000000000002");
  await dialog.getByRole("button", { name: "确认交付本批" }).click();
  await expect(main).toContainText("已完成");
  await expect(main).toContainText("未支付");
  expect(
    writes.find((w) => w.path.endsWith("/confirm-funds"))?.body.payment_status,
  ).toBe("unpaid");
  await expect(
    main.getByRole("button", { name: "添加商品", exact: true }),
  ).toHaveCount(0);
  expect(
    writes.filter((w) => w.path.endsWith("/allocate"))[2].body.identifiers,
  ).toEqual(["89860000000000000002"]);
  await main
    .getByRole("button", { name: "维护物流", exact: true })
    .first()
    .click();
  dialog = page.getByRole("dialog", { name: "维护物流", exact: true });
  await dialog
    .getByRole("combobox", { name: /^配送方式/ })
    .selectOption("商家邮寄");
  await dialog
    .getByRole("combobox", { name: /^已维护收货地址/ })
    .selectOption("51");
  await dialog.getByLabel("快递公司", { exact: true }).fill("顺丰");
  await dialog.getByLabel("快递单号", { exact: true }).fill("SF123456");
  await expect(dialog.getByLabel("收货人", { exact: true })).toHaveValue(
    "张先生",
  );
  await expect(dialog.getByLabel("收货地址", { exact: true })).toHaveValue(
    "广东省 深圳市 测试路1号",
  );
  await dialog.screenshot({
    path: "test-artifacts/iot-order-logistics-form.png",
  });
  await dialog.getByRole("button", { name: "保存物流" }).click();
  await expect(main).toContainText("SF123456");
  await main
    .getByRole("button", { name: "交付卡片", exact: true })
    .first()
    .click();
  await expect(
    page.getByRole("dialog", { name: "本批交付卡片", exact: true }),
  ).toContainText("89860000000000000001");
  await page
    .getByRole("dialog", { name: "本批交付卡片", exact: true })
    .getByRole("button", { name: "关闭弹窗" })
    .click();
  await page.screenshot({
    path: "test-artifacts/iot-order-delivery.png",
    fullPage: true,
  });
});

test("只有查看权限的管理员不能维护明细或物流，窄屏不会撑破页面", async ({
  page,
}) => {
  const { writes } = await fixture(page, false);
  const dialog = page.getByRole("dialog", {
    name: "订单交付 · ORDER-DELIVERY-VERIFY",
    exact: true,
  });
  await expect(dialog).toContainText("暂无商品明细");
  await expect(
    dialog.getByRole("button", { name: "添加商品", exact: true }),
  ).toHaveCount(0);
  await expect(
    dialog.getByRole("button", { name: "订单物流", exact: true }),
  ).toHaveCount(0);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  expect(writes).toHaveLength(0);
});

test("共享商品可就地建池并复用，失败保留输入，手机表单不横向溢出", async ({
  page,
}) => {
  const { writes } = await fixture(page);
  const main = page.getByRole("dialog", {
    name: "订单交付 · ORDER-DELIVERY-VERIFY",
    exact: true,
  });
  await main.getByRole("button", { name: "添加商品", exact: true }).click();
  const dialog = page.getByRole("dialog", {
    name: "添加商品明细",
    exact: true,
  });
  await dialog.getByRole("combobox", { name: /^客户套餐/ }).selectOption("11");
  await dialog.getByLabel("数量", { exact: true }).fill("4");
  await dialog
    .getByRole("combobox", { name: /^共享类型/ })
    .selectOption("shared");
  const pool = dialog.getByLabel("客户流量池", { exact: true });
  await expect(pool).toContainText("暂无可用流量池");
  await expect(pool).not.toContainText("其他套餐的流量池");
  await expect(
    dialog.getByRole("button", { name: "保存明细并重算" }),
  ).toBeDisabled();
  await dialog.getByRole("button", { name: "新建流量池", exact: true }).click();
  await dialog.getByRole("button", { name: "创建并选用" }).click();
  await expect(dialog.getByRole("alert")).toContainText("请填写流量池名称");
  await dialog.getByLabel("流量池名称", { exact: true }).fill("重复池");
  await dialog.getByRole("button", { name: "创建并选用" }).click();
  await expect(dialog.getByRole("alert")).toContainText("同名流量池");
  await expect(dialog.getByLabel("数量", { exact: true })).toHaveValue("4");
  await dialog.getByLabel("流量池名称", { exact: true }).fill("项目一共享池");
  await dialog.getByRole("button", { name: "创建并选用" }).click();
  await expect(pool).toHaveValue("73");
  await expect(
    dialog.getByRole("button", { name: "保存明细并重算" }),
  ).toBeEnabled();
  await expect(
    dialog.getByRole("button", { name: "保存明细并重算" }),
  ).toBeInViewport({ ratio: 1 });
  expect(
    writes.findLast((w) => w.path.endsWith("/customer-pools"))?.body,
  ).toEqual({ agent_product_id: 11, pool_name: "项目一共享池" });
  await dialog.screenshot({ path: "test-artifacts/iot-order-item-form.png" });
  await dialog
    .getByRole("combobox", { name: /^共享类型/ })
    .selectOption("non_shared");
  await expect(pool).toHaveCount(0);
  await dialog
    .getByRole("combobox", { name: /^共享类型/ })
    .selectOption("shared");
  await expect(pool).toHaveValue("");
  await pool.selectOption("73");
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(
    dialog.getByRole("button", { name: "保存明细并重算" }),
  ).toBeInViewport({ ratio: 1 });
  expect(await dialog.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(
    true,
  );
  expect(
    await dialog
      .getByLabel("数量", { exact: true })
      .evaluate((el) => el.getBoundingClientRect().height),
  ).toBeGreaterThanOrEqual(40);
  await page.screenshot({ path: "test-artifacts/iot-order-item-mobile.png" });
  await dialog.getByRole("button", { name: "保存明细并重算" }).click();
  expect(writes.findLast((w) => /\/items$/.test(w.path))?.body).toMatchObject({
    agent_product_id: 11,
    quantity: 4,
    sharing_type: "shared",
    agent_pool_id: 73,
  });
  await main.getByRole("button", { name: "编辑", exact: true }).click();
  const edit = page.getByRole("dialog", { name: "编辑商品明细", exact: true });
  await expect(edit.getByLabel("客户流量池", { exact: true })).toHaveValue(
    "73",
  );
  await edit.getByRole("button", { name: "取消", exact: true }).click();
  await main.getByRole("button", { name: "订单物流", exact: true }).click();
  const logistics = page.getByRole("dialog", { name: "维护物流", exact: true });
  await logistics
    .getByRole("combobox", { name: /^配送方式/ })
    .selectOption("商家邮寄");
  expect(
    await logistics.evaluate((el) => el.scrollWidth <= el.clientWidth),
  ).toBe(true);
  await logistics
    .getByRole("combobox", { name: /^已维护收货地址/ })
    .selectOption("51");
  await expect(logistics.getByLabel("联系电话", { exact: true })).toHaveValue(
    "13800000000",
  );
  await page.screenshot({
    path: "test-artifacts/iot-order-logistics-mobile.png",
  });
});
