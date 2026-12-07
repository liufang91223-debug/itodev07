import { test, expect } from "@playwright/test";

test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "fixture");
    sessionStorage.setItem("iot_area", "client");
  });
});

test("地址使用省市区联动并提交区划编码", async ({ page }) => {
  let submitted: any;
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname.replace(
      "/api/v1/client",
      "",
    );
    if (path === "/auth/me")
      return route.fulfill({
        json: { code: 0, data: { user: { agent_level: 1 }, permissions: {} } },
      });
    if (path === "/regions")
      return route.fulfill({
        json: {
          code: 0,
          data: {
            items: [
              {
                code: "p",
                name: "甲省",
                children: [
                  {
                    code: "c",
                    name: "甲市",
                    children: [{ code: "d", name: "甲区" }],
                  },
                ],
              },
            ],
          },
        },
      });
    if (path === "/addresses" && route.request().method() === "POST") {
      submitted = route.request().postDataJSON();
      return route.fulfill({ json: { code: 0, data: { id: 1 } } });
    }
    return route.fulfill({ json: { code: 0, data: [] } });
  });
  await page.goto("/client/addresses");
  await page.getByRole("button", { name: "新增地址" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("收件人").fill("张三");
  await dialog.getByLabel("联系电话").fill("13800000000");
  await expect(dialog.getByLabel("城市")).toBeDisabled();
  await dialog.getByLabel("省份").selectOption("p");
  await dialog.getByLabel("城市").selectOption("c");
  await dialog.getByLabel("区县").selectOption("d");
  await dialog.getByLabel("详细地址").fill("测试路1号");
  await dialog.getByRole("button", { name: "保存" }).click();
  await expect.poll(() => submitted?.district_code).toBe("d");
  expect(submitted).toMatchObject({ province_code: "p", city_code: "c" });
});

for (const resource of ["orders", "recharge-orders"]) {
  test(`${resource} 仅待支付可提交付款信息`, async ({ page }) => {
    let submitted: any;
    await page.route("**/api/v1/**", async (route) => {
      const path = new URL(route.request().url()).pathname.replace(
        "/api/v1/client",
        "",
      );
      if (path === "/auth/me")
        return route.fulfill({
          json: {
            code: 0,
            data: { user: { agent_level: 1 }, permissions: {} },
          },
        });
      if (path === `/${resource}/1/${resource === "orders" ? "payment-submissions" : "payment-request"}`) {
        submitted = route.request().postDataJSON();
        return route.fulfill({ json: { code: 0, data: { id: 1 } } });
      }
      if (path === `/${resource}`)
        return route.fulfill({
          json: {
            code: 0,
            total: 2,
            items: [
              {
                id: 1,
                order_no: "待支付订单",
                trade_no: "待支付登记",
                status: resource === "orders" ? "待审核" : "pending",
                payment_status: "unpaid",
                amount: 10,
                total_amount: 10,
              },
              {
                id: 2,
                order_no: "已支付订单",
                trade_no: "已支付登记",
                status: resource === "orders" ? "待审核" : "approved",
                payment_status: "paid",
              },
            ],
          },
        });
      return route.fulfill({ json: { code: 0, data: [] } });
    });
    await page.goto(`/client/${resource}`);
    const rows = page.locator("tbody").first().locator("tr");
    await expect(rows).toHaveCount(2);
    await expect(
      rows.nth(0).getByRole("button", { name: resource === "orders" ? "支付" : "付款", exact: true }),
    ).toBeVisible();
    await expect(
      rows.nth(1).getByRole("button", { name: /^(付款|支付|确认支付)$/ }),
    ).toHaveCount(0);
    await rows
      .nth(0)
      .getByRole("button", { name: resource === "orders" ? "支付" : "付款", exact: true })
      .click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("线下付款信息").fill("银行转账凭证编号123");
    await dialog.getByRole("button", { name: "确认", exact: true }).click();
    await expect
      .poll(() => resource === "orders" ? submitted?.note : submitted?.payment_request_note)
      .toBe("银行转账凭证编号123");
    await expect(
      page.getByText("付款信息已提交，等待管理端确认。"),
    ).toBeVisible();
  });
}

test("客户端采购订单展示角色字段并提交新增筛选条件", async ({ page }) => {
  const queries: string[] = [];
  await page.route("**/api/v1/**", async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname.endsWith("/auth/me"))
      return route.fulfill({ json: { code: 0, data: { user: { agent_level: 1 }, permissions: {} } } });
    if (url.pathname.endsWith("/orders")) {
      queries.push(url.search);
      return route.fulfill({ json: { code: 0, total: 1, items: [{ id: 1, order_no: "TEST-123", status: "待审核", payment_status: "partial" }] } });
    }
    return route.fulfill({ json: { code: 0, data: [] } });
  });
  await page.goto("/client/orders");
  const headers = page.locator("thead").first();
  await expect(headers.getByText("商务人员", { exact: true })).toBeVisible();
  await expect(headers.getByText("已确认付款", { exact: true })).toBeVisible();
  await expect(headers.getByText("付款信息", { exact: true })).toBeVisible();
  await expect(headers.getByText("客户编号", { exact: true })).toHaveCount(0);
  await expect(headers.getByText("客户名称", { exact: true })).toHaveCount(0);
  await page.getByLabel("订单编号筛选").fill("TEST-123");
  await page.getByRole("button", { name: "更多查询" }).click();
  const filters = page.getByRole("dialog", { name: "更多查询" });
  await filters.getByLabel("支付状态筛选").selectOption("partial");
  await filters.getByRole("button", { name: "查询", exact: true }).click();
  await expect.poll(() => queries.some((query) => {
    const params = new URLSearchParams(query);
    return params.get("order_no") === "TEST-123" && params.get("payment_status") === "partial";
  })).toBe(true);
});
