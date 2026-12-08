import { test, expect, type Page } from "@playwright/test";
const api = process.env.E2E_API_URL || "http://127.0.0.1:18080";
const account = process.env.BOOTSTRAP_ACCOUNT!,
  password = process.env.BOOTSTRAP_PASSWORD!;
if (!account || !password)
  throw new Error(
    "E2E tests require a verification server and BOOTSTRAP_ACCOUNT / BOOTSTRAP_PASSWORD",
  );
async function login(page: Page, actor: string, user: string, secret: string) {
  await page.goto(`/${actor}/login`);
  await page.getByLabel("登录账号", { exact: true }).fill(user);
  await page.getByLabel("登录密码", { exact: true }).fill(secret);
  await page.getByRole("button", { name: "登录工作台" }).click();
  await expect(page).toHaveURL(new RegExp(`/${actor}$`));
  await expect(
    page.getByRole("heading", { name: "工作台.", exact: true }),
  ).toBeVisible();
}
async function openMenu(page: Page, group: string, label: string) {
  const nav = page.getByRole("navigation", { name: "主导航" });
  const toggle = nav.getByRole("button", { name: group, exact: true });
  if ((await toggle.getAttribute("aria-expanded")) !== "true")
    await toggle.click();
  await nav.getByRole("link", { name: label, exact: true }).click();
}
test.beforeEach(async ({ request }) => {
  const login = await request.post(`${api}/api/v1/admin/auth/login`, {
    data: { login_account: account, password },
  });
  expect(login.ok()).toBeTruthy();
  const headers = {
    Authorization: `Bearer ${(await login.json()).data.token}`,
  };
  const result = await request.get(`${api}/api/v1/admin/agents/form-options`, {
    headers,
  });
  if (!(await result.json()).data.managers.length) {
    const created = await request.post(`${api}/api/v1/admin/business-persons`, {
      headers,
      data: { name: "流程验收经理", status: 1 },
    });
    expect(created.status()).toBe(201);
  }
});
async function managerId(request: any, headers: Record<string, string>) {
  const response = await request.get(
    `${api}/api/v1/admin/agents/form-options`,
    { headers },
  );
  return (await response.json()).data.managers[0].id;
}
test("客户开户、收款登记、人工确认及权限配置在真实接口上完成", async ({
  page,
  browser,
  request,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  page.on("response", (r) => {
    if (r.status() >= 500) errors.push(`${r.status()} ${r.url()}`);
  });
  await page.goto("/admin/login");
  await page.screenshot({
    path: "test-artifacts/iot-login-desktop.png",
    fullPage: true,
    animations: "disabled",
  });
  await login(page, "admin", account, password);
  await expect(page.getByRole("alert")).toHaveCount(0);
  await page.screenshot({
    path: "test-artifacts/iot-dashboard-desktop.png",
    fullPage: true,
    animations: "disabled",
  });
  const marker = `验收客户${Date.now()}`,
    clientAccount = `e2e${Date.now()}`,
    clientPassword = "E2e!Customer2468";
  await openMenu(page, "业务管理", "客户管理");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("客户名称").fill(marker);
  await dialog.getByLabel("客户经理").selectOption({ index: 1 });
  await dialog.getByRole("switch", { name: "开启账号" }).click();
  await dialog.getByLabel("登录账号").fill(clientAccount);
  await dialog.getByLabel("登录密码").fill(clientPassword);
  await dialog.getByRole("button", { name: "添加联系人" }).click();
  await dialog.getByLabel("联系人1姓名", { exact: true }).fill("张女士");
  await dialog
    .getByLabel("联系人1联系电话", { exact: true })
    .fill("13800001234");
  await dialog.getByRole("button", { name: "确认保存" }).click();
  await expect(dialog).not.toBeVisible();
  await page.getByLabel("搜索关键词").fill(marker);
  await page.getByRole("button", { name: "查询", exact: true }).click();
  const customerRow = page.locator("tbody tr").filter({ hasText: marker });
  await expect(customerRow).toHaveCount(1);
  await page.screenshot({
    path: "test-artifacts/iot-agents-desktop.png",
    fullPage: true,
    animations: "disabled",
  });
  await customerRow.getByRole("button", { name: "编辑", exact: true }).click();
  await dialog.getByLabel("联系人1姓名", { exact: true }).fill("李女士");
  await dialog.getByRole("button", { name: "确认保存" }).click();
  await expect(dialog).not.toBeVisible();
  await expect(customerRow).toContainText("李女士");
  await openMenu(page, "系统设置", "角色与权限");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  await dialog.getByLabel("角色名称").fill(marker + "角色");
  await dialog.getByRole("button", { name: "确认保存" }).click();
  await expect(dialog).not.toBeVisible();
  const roleRow = page.locator("tbody tr").filter({ hasText: marker + "角色" });
  await roleRow.getByRole("button", { name: "权限", exact: true }).click();
  await dialog
    .getByRole("checkbox", { name: "客户管理 查看", exact: true })
    .check();
  await dialog.getByRole("button", { name: "保存权限" }).click();
  await expect(dialog).not.toBeVisible();
  await roleRow.getByRole("button", { name: "权限", exact: true }).click();
  await expect(
    dialog.getByRole("checkbox", { name: "客户管理 查看", exact: true }),
  ).toBeChecked();
  await dialog.getByRole("button", { name: "取消", exact: true }).click();
  const clientContext = await browser.newContext({
    viewport: { width: 1440, height: 1000 },
  });
  const client = await clientContext.newPage();
  client.on("pageerror", (e) => errors.push(e.message));
  client.on("response", (r) => {
    if (r.status() >= 500) errors.push(`${r.status()} ${r.url()}`);
  });
  await login(client, "client", clientAccount, clientPassword);
  await openMenu(client, "财务中心", "付款登记");
  await client.getByRole("button", { name: "登记付款", exact: true }).click();
  const cd = client.getByRole("dialog");
  await cd.getByLabel("登记金额（元）").fill("123.45");
  await cd.getByLabel("是否已支付 *", { exact: true }).selectOption("unpaid");
  await cd.getByRole("button", { name: "确认保存" }).click();
  await expect(cd).not.toBeVisible();
  await expect(client.locator(".data-panel tbody tr").first()).toContainText(
    "123.45",
  );
  await openMenu(page, "财务中心", "收款登记");
  const recharge = page.locator("tbody tr").filter({ hasText: marker });
  await recharge
    .getByRole("button", { name: "审核并确认支付", exact: true })
    .click();
  await expect(dialog).toContainText("123.45");
  await dialog.getByLabel("是否已支付 *", { exact: true }).selectOption("paid");
  await dialog.getByRole("button", { name: "确认", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await expect(recharge).toContainText("已通过");
  const token = await client.evaluate(() =>
    sessionStorage.getItem("iot_token"),
  );
  const wallet = await request.get(`${api}/api/v1/client/wallet`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  expect(wallet.status()).toBe(200);
  expect(Number((await wallet.json()).data.balance)).toBe(0);
  await openMenu(client, "财务中心", "钱包管理");
  await expect(client.getByTestId("wallet-balance")).toHaveText("¥0.00");
  await expect(
    client.getByRole("button", { name: "归还信用额度" }),
  ).toBeDisabled();
  await client.screenshot({
    path: "test-artifacts/iot-wallet-desktop.png",
    fullPage: true,
    animations: "disabled",
  });
  for (const resource of ["credit-logs", "credit-records"]) {
    await client.goto(`/client/${resource}`);
    await expect(client.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(client.getByRole("alert")).toHaveCount(0);
    await expect(client.getByText("正在读取数据…")).toHaveCount(0);
  }
  await openMenu(client, "财务中心", "资金流水");
  await expect(client.getByText("暂时没有记录", { exact: true })).toBeVisible();
  await expect(client.locator(".data-panel tbody tr")).toHaveCount(0);
  await client.reload();
  await expect(
    client.getByRole("heading", { name: "资金流水.", exact: true }),
  ).toBeVisible();
  await openMenu(client, "业务管理", "下级单位");
  await client.getByRole("button", { name: "新增", exact: true }).click();
  const childAccount = `${clientAccount}child`;
  await cd.getByLabel("单位名称").fill(`${marker}下级`);
  await cd.getByLabel("登录账号").fill(childAccount);
  await cd.getByLabel("登录密码").fill(clientPassword);
  await cd.getByRole("button", { name: "确认保存" }).click();
  await expect(cd).not.toBeVisible();
  await expect(client.locator(".data-panel tbody tr").first()).toContainText(
    childAccount,
  );
  await page.goto("/admin/agents");
  await page.getByLabel("搜索关键词").fill(childAccount);
  await page.getByRole("button", { name: "查询", exact: true }).click();
  const childRow = page
    .locator(".data-panel tbody tr")
    .filter({ hasText: childAccount });
  await childRow.getByRole("button", { name: "编辑", exact: true }).click();
  await expect(dialog.getByLabel("信用额度（元）")).toHaveCount(0);
  await dialog.getByLabel("客户经理").selectOption({ index: 1 });
  await dialog.getByRole("button", { name: "添加联系人" }).click();
  await dialog.getByLabel("联系人1姓名").fill("下级验收联系人");
  await dialog.getByRole("button", { name: "确认保存" }).click();
  await expect(dialog).not.toBeVisible();
  await expect(childRow).toContainText("下级验收联系人");
  await openMenu(client, "业务管理", "卡号划拨");
  await client.getByRole("button", { name: "新增", exact: true }).click();
  await cd.getByLabel("卡号列表").fill("not_found_card");
  await cd.getByLabel("操作类型").selectOption("revert");
  await expect(cd.getByLabel("目标单位编号")).toHaveCount(0);
  await cd.getByRole("button", { name: "确认保存" }).click();
  await expect(cd.getByRole("alert")).toHaveText("记录不存在");
  await cd.getByRole("button", { name: "取消", exact: true }).click();
  const child = await clientContext.newPage();
  await login(child, "client", childAccount, clientPassword);
  await expect(
    child.getByRole("link", {
      name: "付款登记",
      exact: true,
      includeHidden: true,
    }),
  ).toHaveCount(0);
  await child.reload();
  await expect(
    child.getByRole("link", {
      name: "月账单",
      exact: true,
      includeHidden: true,
    }),
  ).toHaveCount(0);
  await child.goto("/client/monthly-bills");
  await expect(child.getByText("当前账号没有此页面的访问权限")).toBeVisible();
  await client.getByRole("link", { name: "账户设置", exact: true }).click();
  await client.getByLabel("联系人", { exact: true }).fill("客户验收联系人");
  await client.getByRole("button", { name: "保存个人资料" }).click();
  await expect(client.getByRole("status")).toHaveText("个人资料已保存");
  await client.reload();
  await expect(client.getByLabel("联系人", { exact: true })).toHaveValue(
    "客户验收联系人",
  );
  for (const resource of [
    "card-transfers",
    "cards",
    "sim-card-inventories",
    "base-products",
    "agent-products",
    "orders",
    "wallets",
    "monthly-bills",
    "wallet-logs",
    "async-tasks",
    "announcements",
    "suppliers",
    "contracting-parties",
    "carrier-accounts",
    "card-types",
    "business-persons",
    "admin-users",
    "audit-events",
  ]) {
    await page.goto(`/admin/${resource}`);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByRole("alert")).toHaveCount(0);
    await expect(page.getByText("正在读取数据…")).toHaveCount(0);
  }
  await page.goto("/admin");
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({
    path: "test-artifacts/iot-dashboard-mobile.png",
    fullPage: true,
    animations: "disabled",
  });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  await page.getByRole("button", { name: "打开导航" }).click();
  await openMenu(page, "业务管理", "客户管理");
  await expect(
    page.getByRole("heading", { name: "客户管理.", exact: true }),
  ).toBeVisible();
  await page.screenshot({
    path: "test-artifacts/iot-agents-mobile.png",
    fullPage: true,
    animations: "disabled",
  });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  await clientContext.close();
  expect(errors).toEqual([]);
  // Keep the single labelled verification customer and financial trail for manual review.
});
test("信用还款页面在丢失响应后刷新重试，复用原请求编号（故障模拟）", async ({
  page,
  request,
}) => {
  const loginResult = await request.post(`${api}/api/v1/admin/auth/login`, {
    data: { login_account: account, password },
  });
  expect(loginResult.status()).toBe(200);
  const adminToken = (await loginResult.json()).data.token;
  const headers = { Authorization: `Bearer ${adminToken}` };
  const clientAccount = `repayui${Date.now()}`,
    clientPassword = "E2e!Repayment2468";
  const created = await request.post(`${api}/api/v1/admin/agents`, {
    headers,
    data: {
      name: clientAccount,
      manager_id: await managerId(request, headers),
      account_enabled: true,
      login_account: clientAccount,
      login_password: clientPassword,
      agent_level: 1,
      credit_limit: "100",
    },
  });
  expect(created.status()).toBe(201);
  const customer = (await created.json()).data;
  let processed = false;
  const attempts: { amount: string; request_id: string }[] = [];
  await page.route("**/api/v1/client/wallet", async (route) => {
    await route.fulfill({
      json: {
        code: 0,
        data: {
          balance: "100",
          credit_limit: "100",
          credit_used: processed ? "0" : "23.45",
          frozen_amount: "60",
          available_balance: "40",
          available_credit: processed ? "100" : "76.55",
          total_recharged: "100",
          status: 1,
        },
      },
    });
  });
  await page.route("**/api/v1/client/credit/repay", async (route) => {
    attempts.push(route.request().postDataJSON());
    if (!processed) {
      processed = true;
      await route.abort("failed");
    } else
      await route.fulfill({
        json: {
          code: 0,
          data: {
            id: 123,
            balance: "100",
            credit_used: "0",
            credit_limit: "100",
            replayed: true,
          },
        },
      });
  });
  try {
    await login(page, "client", clientAccount, clientPassword);
    await page.goto("/client/wallets");
    await page.getByRole("button", { name: "归还信用额度" }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("还款金额（元）").fill("23.45");
    await dialog
      .getByLabel("是否已支付 *", { exact: true })
      .selectOption("paid");
    await dialog.getByRole("button", { name: "确认登记" }).click();
    await expect(dialog.getByRole("alert")).toContainText("网络连接中断");
    expect(attempts).toHaveLength(1);
    expect(
      await page.evaluate(
        (id) => sessionStorage.getItem(`iot_repayment_${id}`),
        customer.id,
      ),
    ).not.toBeNull();
    await dialog.getByRole("button", { name: "取消", exact: true }).click();
    await page.reload();
    await expect(page.getByTestId("credit-used")).toHaveText("¥0.00");
    expect(
      await page.evaluate(
        (id) => sessionStorage.getItem(`iot_repayment_${id}`),
        customer.id,
      ),
    ).not.toBeNull();
    await expect(
      page.getByRole("button", { name: "核对上次还款" }),
    ).toBeVisible();
    await page.getByRole("button", { name: "核对上次还款" }).click();
    await expect(dialog.getByLabel("还款金额（元）")).toHaveValue("23.45");
    await expect(dialog.getByLabel("还款金额（元）")).toBeDisabled();
    await dialog.getByRole("button", { name: "确认登记" }).click();
    await expect(dialog).not.toBeVisible();
    expect(attempts).toHaveLength(2);
    expect(attempts[1]).toEqual(attempts[0]);
    await expect(page.getByRole("status")).toContainText("未重复登记");
    await expect(
      page.getByRole("button", { name: "归还信用额度" }),
    ).toBeDisabled();
    expect(
      await page.evaluate(
        (id) => sessionStorage.getItem(`iot_repayment_${id}`),
        customer.id,
      ),
    ).toBeNull();
    await page.setViewportSize({ width: 390, height: 844 });
    await page.screenshot({
      path: "test-artifacts/iot-wallet-mobile.png",
      fullPage: true,
      animations: "disabled",
    });
    expect(
      await page.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
    ).toBe(true);
  } finally {
    await request.delete(`${api}/api/v1/admin/agents/${customer.id}`, {
      headers,
    });
  }
});

test("套餐配置、未支付采购、补录付款和退回重购使用真实接口，重试不会重复下单", async ({
  page,
  browser,
  request,
}) => {
  test.setTimeout(120000);
  const auth = await request.post(`${api}/api/v1/admin/auth/login`, {
    data: { login_account: account, password },
  });
  expect(auth.status()).toBe(200);
  const headers = { Authorization: `Bearer ${(await auth.json()).data.token}` };
  const marker = `采购验收${Date.now()}`;
  const username = `purchase${Date.now()}`;
  const secret = "E2e!Purchase2468";
  const created = await request.post(`${api}/api/v1/admin/agents`, {
    headers,
    data: {
      name: marker,
      manager_id: await managerId(request, headers),
      account_enabled: true,
      login_account: username,
      login_password: secret,
      agent_level: 1,
      balance: "100.00",
    },
  });
  expect(created.status()).toBe(201);
  const customer = (await created.json()).data;
  const context = await browser.newContext({
    viewport: { width: 1440, height: 1000 },
  });
  const client = await context.newPage();
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  client.on("pageerror", (e) => errors.push(e.message));
  try {
    await login(page, "admin", account, password);
    await page.goto("/admin/base-products");
    await page.getByRole("button", { name: "新增", exact: true }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("套餐名称").fill(marker);
    await dialog.getByLabel("套餐容量").fill("1024");
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(dialog).not.toBeVisible();
    await page.getByLabel("搜索关键词").fill(marker);
    await page.getByRole("button", { name: "查询", exact: true }).click();
    const row = page.locator("tbody tr").filter({ hasText: marker });
    await expect(row).toHaveCount(1);
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await expect(
      dialog.getByRole("combobox", { name: "语音功能", exact: true }),
    ).toHaveValue("0");
    await dialog.getByLabel("套餐说明").fill("真实接口采购验收");
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(dialog).not.toBeVisible();
    await row.getByRole("button", { name: "定价", exact: true }).click();
    await dialog.getByRole("button", { name: "添加价格" }).click();
    await dialog.getByLabel("标准价（元 / 周期）").fill("1.20");
    await dialog.getByLabel("设置功能费").check();
    await dialog.getByLabel("功能费标准价").fill("0.05");
    await page.screenshot({
      path: "test-artifacts/iot-product-pricing.png",
      fullPage: true,
      animations: "disabled",
    });
    await dialog.getByRole("button", { name: "保存定价" }).click();
    await expect(dialog).not.toBeVisible();
    const products = await request.get(
      `${api}/api/v1/admin/base-products?keyword=${encodeURIComponent(marker)}`,
      { headers },
    );
    expect(products.status()).toBe(200);
    const product = (await products.json()).items[0];
    await page.goto("/admin/agent-products");
    await page.getByRole("button", { name: "新增", exact: true }).click();
    await dialog
      .getByRole("combobox", { name: /^客户 \*/ })
      .selectOption(String(customer.id));
    await dialog
      .getByRole("combobox", { name: /^通用套餐 \*/ })
      .selectOption(String(product.id));
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(dialog).not.toBeVisible();
    await expect(
      page.locator("tbody tr").filter({ hasText: marker }).first(),
    ).toBeVisible();
    await login(client, "client", username, secret);
    await client.goto("/client/addresses");
    await client.getByRole("button", { name: "新增地址" }).click();
    const cd = client.getByRole("dialog");
    await cd.getByLabel("收件人").fill("采购验收联系人");
    await cd.getByLabel("联系电话").fill("13800001234");
    await cd.getByLabel("所在地区").fill("浙江省 / 杭州市 / 西湖区");
    await cd.getByLabel("详细地址").fill("验收路1号");
    await cd.getByLabel("默认地址").selectOption("1");
    await cd.getByRole("button", { name: "保存", exact: true }).click();
    await expect(cd).not.toBeVisible();
    const deletion = client.getByRole("dialog", {
      name: "确认删除",
      exact: true,
    });
    await client.getByRole("button", { name: "新增地址" }).click();
    await cd.getByLabel("收件人").fill("待删除地址");
    await cd.getByLabel("联系电话").fill("13800001234");
    await cd.getByLabel("所在地区").fill("上海市");
    await cd.getByLabel("详细地址").fill("删除验收路2号");
    await cd.getByRole("button", { name: "保存", exact: true }).click();
    await expect(cd).not.toBeVisible();
    const disposableAddress = client
      .locator(".address-card")
      .filter({ hasText: "待删除地址" });
    let deleteRequests = 0;
    client.on("request", (r) => {
      if (r.method() === "DELETE") deleteRequests++;
    });
    await disposableAddress
      .getByRole("button", { name: "删除", exact: true })
      .click();
    await expect(deletion).toContainText("删除验收路2号");
    await deletion.getByRole("button", { name: "取消", exact: true }).click();
    await expect(disposableAddress).toBeVisible();
    expect(deleteRequests).toBe(0);
    await disposableAddress
      .getByRole("button", { name: "删除", exact: true })
      .click();
    await deletion
      .getByRole("button", { name: "确认删除", exact: true })
      .click();
    await expect(disposableAddress).toHaveCount(0);
    expect(deleteRequests).toBe(1);
    await client.goto("/client/products");
    await expect(
      client.locator(".product-card").filter({ hasText: marker }),
    ).toHaveCount(1);
    await client.screenshot({
      path: "test-artifacts/iot-products-desktop.png",
      fullPage: true,
      animations: "disabled",
    });
    await client.getByRole("link", { name: "选规格与采购数量" }).click();
    await client.getByLabel("采购数量").fill("3");
    await client.getByLabel("采购周期数").fill("2");
    await expect(client.locator(".fee-total dd")).toHaveText("¥7.30");
    await client.getByRole("button", { name: "加入购物车" }).click();
    await expect(client.getByRole("status")).toContainText("已加入购物车");
    await client.goto("/client/shopping-cart");
    await expect(client.locator(".checkout-total strong")).toHaveText("¥7.30");
    await client.getByRole("button", { name: "移除", exact: true }).click();
    await expect(deletion).toContainText(marker);
    await deletion.getByRole("button", { name: "取消", exact: true }).click();
    await expect(client.locator(".checkout-total strong")).toHaveText("¥7.30");
    expect(deleteRequests).toBe(1);
    await client.getByRole("button", { name: "移除", exact: true }).click();
    await deletion
      .getByRole("button", { name: "确认删除", exact: true })
      .click();
    await expect(client.getByText("购物车还是空的")).toBeVisible();
    expect(deleteRequests).toBe(2);
    await client.goto("/client/products");
    await client.getByRole("link", { name: "选规格与采购数量" }).click();
    await client.getByLabel("采购数量").fill("3");
    await client.getByLabel("采购周期数").fill("2");
    await expect(client.locator(".fee-total dd")).toHaveText("¥7.30");
    await client.getByRole("button", { name: "加入购物车" }).click();
    await expect(client.getByRole("status")).toContainText("已加入购物车");
    await client.goto("/client/shopping-cart");
    await expect(client.locator(".checkout-total strong")).toHaveText("¥7.30");
    await client.screenshot({
      path: "test-artifacts/iot-cart-desktop.png",
      fullPage: true,
      animations: "disabled",
    });
    let committed = false;
    const attempts: Record<string, unknown>[] = [];
    await client.route("**/api/v1/client/orders/checkout", async (route) => {
      attempts.push(route.request().postDataJSON());
      const response = await route.fetch();
      expect(response.status()).toBe(201);
      if (!committed) {
        committed = true;
        await route.fulfill({
          status: 503,
          json: { code: 503, message: "验收模拟：下单响应丢失" },
        });
      } else await route.fulfill({ response });
    });
    await client.getByRole("button", { name: "确认采购", exact: true }).click();
    await cd.getByLabel("是否已支付 *", { exact: true }).selectOption("unpaid");
    await cd.getByRole("button", { name: "提交订单", exact: true }).click();
    await expect(cd.getByRole("alert")).toContainText("下单响应丢失");
    await cd.getByRole("button", { name: "稍后处理" }).click();
    await client.reload();
    await expect(client.getByText("购物车还是空的")).toBeVisible();
    await client
      .getByRole("button", { name: "核对上次下单", exact: true })
      .click();
    await cd.getByRole("button", { name: "核对上次下单", exact: true }).click();
    await expect(cd).not.toBeVisible();
    expect(attempts).toHaveLength(2);
    expect(attempts[1]).toEqual(attempts[0]);
    const token = await client.evaluate(() =>
      sessionStorage.getItem("iot_token"),
    );
    const clientHeaders = { Authorization: `Bearer ${token}` };
    const orders = await request.get(`${api}/api/v1/client/orders`, {
      headers: clientHeaders,
    });
    expect(orders.status()).toBe(200);
    const purchased = await orders.json();
    expect(purchased.total).toBe(1);
    const order = purchased.items[0];
    const wallet = await request.get(`${api}/api/v1/client/wallet`, {
      headers: clientHeaders,
    });
    expect(Number((await wallet.json()).data.frozen_amount)).toBe(0);
    await client.goto("/client/orders");
    const paymentRow = client
      .locator("tbody tr")
      .filter({ hasText: order.order_no });
    await expect(paymentRow).toContainText("未支付");
    await paymentRow
      .getByRole("button", { name: "确认支付", exact: true })
      .click();
    await cd.getByLabel("是否已支付 *", { exact: true }).selectOption("paid");
    await cd.getByLabel("支付备注", { exact: true }).fill("线下转账补录验收");
    await client.setViewportSize({ width: 390, height: 844 });
    await expect(cd).toBeVisible();
    expect(
      await client.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
    ).toBe(true);
    await client.screenshot({
      path: "test-artifacts/manual-payment-mobile.png",
      fullPage: true,
    });
    await client.setViewportSize({ width: 1440, height: 1000 });
    await cd.getByRole("button", { name: "确认", exact: true }).click();
    await expect(cd).not.toBeVisible();
    await expect(paymentRow).toContainText("已支付");
    await page.goto("/admin/orders");
    await page.getByLabel("搜索关键词").fill(order.order_no);
    await page.getByRole("button", { name: "查询", exact: true }).click();
    const orderRow = page
      .locator("tbody tr")
      .filter({ hasText: order.order_no });
    await orderRow.getByRole("button", { name: "退回", exact: true }).click();
    await dialog.getByLabel("原因").fill("退回重购验收");
    await dialog.getByRole("button", { name: "确认", exact: true }).click();
    await expect(dialog).not.toBeVisible();
    await expect(orderRow).toContainText("已退回");
    await client.goto("/client/orders");
    await client
      .locator("tbody tr")
      .first()
      .getByRole("button", { name: "重新选购" })
      .click();
    await cd.getByRole("button", { name: "确认", exact: true }).click();
    await expect(cd).not.toBeVisible();
    await expect(client.getByRole("status")).toContainText("套餐加入购物车");
    await client.unroute("**/api/v1/client/orders/checkout");
    await client.goto("/client/shopping-cart");
    await expect(client.locator(".checkout-total strong")).toHaveText("¥7.30");
    await client.setViewportSize({ width: 390, height: 844 });
    await client.screenshot({
      path: "test-artifacts/iot-cart-mobile.png",
      fullPage: true,
      animations: "disabled",
    });
    expect(
      await client.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
    ).toBe(true);
    await client.setViewportSize({ width: 1440, height: 1000 });
    await client.getByRole("button", { name: "确认采购", exact: true }).click();
    await cd.getByLabel("配送方式").selectOption("自提");
    await cd.getByLabel("是否已支付 *", { exact: true }).selectOption("unpaid");
    await cd.getByRole("button", { name: "提交订单", exact: true }).click();
    await expect(cd).not.toBeVisible();
    await client.goto("/client/orders");
    const latest = client.locator("tbody tr").first();
    await latest.getByRole("button", { name: "取消订单", exact: true }).click();
    await cd.getByRole("button", { name: "确认", exact: true }).click();
    await expect(cd).not.toBeVisible();
    await expect(latest).toContainText("已取消");
    const finalWallet = await request.get(`${api}/api/v1/client/wallet`, {
      headers: clientHeaders,
    });
    expect(Number((await finalWallet.json()).data.frozen_amount)).toBe(0);
    expect(Number((await finalWallet.json()).data.balance)).toBe(100);
    expect(errors).toEqual([]);
  } finally {
    await context.close();
    await request.delete(`${api}/api/v1/admin/agents/${customer.id}`, {
      headers,
    });
  }
});

test("手机登录页可用，错误密码提示清楚", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/client/login");
  await page
    .getByLabel("登录账号", { exact: true })
    .fill(`invalid${Date.now()}`);
  await page.getByLabel("登录密码", { exact: true }).fill("Wrong!Password2468");
  await page.getByRole("button", { name: "登录工作台" }).click();
  await expect(page.getByRole("alert")).toHaveText("账号或密码不正确");
  await page.screenshot({
    path: "test-artifacts/iot-login-mobile.png",
    fullPage: true,
    animations: "disabled",
  });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
});
