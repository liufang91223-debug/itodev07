import { expect, test } from "@playwright/test";

for (const postpaid of [false, true]) {
  test(`套餐选购页显示规格与${postpaid ? "后付费" : "预付费"}费用，提交购物车`, async ({
    page,
  }) => {
    const product = {
      id: 17,
      name: "采购测试套餐",
      carrier_type: "中国移动",
      package_capacity: 1,
      capacity_unit: "GB",
      user_business_type: "自然月",
      service_cycle: 1,
      sharing_type: postpaid ? "shared" : "non_shared",
      is_has_voice_function: 1,
      overspeed_fee: 0,
      overspeed_unit: "1024MB",
      pools: [],
      billing_mode: postpaid ? "after_pay" : "prepay",
      billing_rule: "single_gear",
      unit_price: 1.2,
      function_fee: 0.05,
      tier_period_count: 1,
      price_tiers: [{ period_count: 1, price: 1.2 }],
      materials: {
        普通插拔卡: ["标准卡", "三切卡"],
        工业级贴片卡: ["贴片卡"],
        普通贴片卡: ["贴片卡"],
      },
      card_prices: [
        { card_type_name: "工业级贴片卡", is_enabled: 1, distributor_price: 4 },
        { card_type_name: "普通贴片卡", is_enabled: 0, distributor_price: 2 },
      ],
    };
    let submitted: unknown;
    await page.setViewportSize({ width: 390, height: 844 });
    await page.addInitScript(() => {
      sessionStorage.setItem("iot_token", "test-token");
      sessionStorage.setItem("iot_area", "client");
    });
    await page.route("**/api/v1/client/**", async (route) => {
      const req = route.request();
      const path = new URL(req.url()).pathname;
      if (path.endsWith("/auth/me"))
        return route.fulfill({
          json: {
            code: 0,
            data: { user: { id: 1, agent_level: 1 }, permissions: {} },
          },
        });
      if (path.endsWith("/products/17/pools") && req.method() === "POST") {
        expect(req.postDataJSON()).toEqual({ name: "采购测试共享池" });
        return route.fulfill({
          json: { code: 0, data: { id: 32, name: "采购测试共享池" } },
        });
      }
      if (path.endsWith("/products/17"))
        return route.fulfill({ json: { code: 0, data: product } });
      if (path.endsWith("/products"))
        return route.fulfill({ json: { code: 0, items: [product], total: 1 } });
      if (path.endsWith("/shopping-cart") && req.method() === "POST")
        submitted = req.postDataJSON();
      return route.fulfill({ json: { code: 0, data: {} } });
    });

    await page.goto("/client/products");
    const card = page.locator(".catalog-card");
    await expect(card.getByText("单档位")).toBeVisible();
    await expect(card.getByText("¥0.00 / 1024MB")).toBeVisible();
    await expect(card.getByRole("table")).toContainText("1 周期");
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth),
    ).toBeLessThanOrEqual(390);
    await page.getByRole("link", { name: "选规格与采购数量" }).click();
    await expect(page).toHaveURL(/\/client\/products\/17$/);
    await expect(
      page.getByRole("heading", { name: product.name }),
    ).toBeVisible();
    await expect(
      page.getByRole("radio", { name: /普通贴片卡/ }),
    ).toBeDisabled();
    await page.getByRole("radio", { name: /工业级贴片卡/ }).check();
    await expect(
      page.getByRole("radio", { name: "贴片卡", exact: true }),
    ).toBeChecked();
    await expect(page.getByText("¥0.00 / 1024MB")).toBeVisible();
    if (postpaid) {
      await expect(
        page.getByRole("button", { name: "加入购物车" }),
      ).toBeDisabled();
      await page.getByRole("button", { name: "新建客户流量池" }).click();
      await page.getByLabel("流量池名称").fill("采购测试共享池");
      await page.getByRole("button", { name: "创建", exact: true }).click();
      await expect(
        page
          .getByLabel("客户流量池", { exact: true })
          .locator("option:checked"),
      ).toHaveText("采购测试共享池");
    }
    await page.getByLabel("采购数量").fill("3");
    if (postpaid)
      await expect(page.getByLabel("采购周期数")).toHaveAttribute(
        "readonly",
        "",
      );
    else await page.getByLabel("采购周期数").fill("2");
    await expect(page.locator(".fee-total dd")).toHaveText(
      postpaid ? "¥12.00" : "¥19.30",
    );
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth),
    ).toBeLessThanOrEqual(390);
    await page.getByRole("button", { name: "加入购物车" }).click();
    await expect(page.getByRole("status")).toContainText("已加入购物车");
    expect(submitted).toMatchObject({
      agent_product_id: 17,
      quantity: 3,
      period_count: postpaid ? 1 : 2,
      card_material: "工业级贴片卡",
      card_size: "贴片卡",
      agent_pool_id: postpaid ? 32 : null,
    });
  });
}
