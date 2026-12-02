import { test, expect } from "@playwright/test";

const api = process.env.E2E_API_URL || "http://127.0.0.1:18080";
test("列表删除及套餐价格、材质移除均需确认，取消或关闭不会修改数据", async ({
  page,
  request,
}) => {
  const account = process.env.BOOTSTRAP_ACCOUNT!,
    password = process.env.BOOTSTRAP_PASSWORD!;
  const login = await request.post(`${api}/api/v1/admin/auth/login`, {
    data: { login_account: account, password },
  });
  expect(login.ok()).toBeTruthy();
  const headers = {
    Authorization: `Bearer ${(await login.json()).data.token}`,
  };
  const marker = `删除验收${Date.now()}`;
  const created = await request.post(`${api}/api/v1/admin/card-types`, {
    headers,
    data: { name: marker },
  });
  expect(created.status()).toBe(201);
  const typeId = (await created.json()).data.id;
  await page.goto("/admin/login");
  await page.getByLabel("登录账号", { exact: true }).fill(account);
  await page.getByLabel("登录密码", { exact: true }).fill(password);
  await page.getByRole("button", { name: "登录工作台", exact: true }).click();
  await expect(page).toHaveURL(/\/admin$/);
  await page.goto("/admin/card-types");
  await page.getByLabel("搜索关键词").fill(marker);
  await page.getByRole("button", { name: "查询", exact: true }).click();
  const row = page.locator("tbody tr").filter({ hasText: marker });
  const confirmation = page.getByRole("dialog", {
    name: "确认删除",
    exact: true,
  });
  let deletes = 0;
  page.on("request", (r) => {
    if (r.method() === "DELETE") deletes++;
  });
  for (const dismiss of ["cancel", "escape", "close"]) {
    await row.getByRole("button", { name: "删除", exact: true }).click();
    await expect(confirmation).toContainText(marker);
    await expect(
      confirmation.getByRole("button", { name: "取消", exact: true }),
    ).toBeFocused();
    if (dismiss === "escape") await page.keyboard.press("Escape");
    else
      await confirmation
        .getByRole("button", {
          name: dismiss === "cancel" ? "取消" : "关闭弹窗",
          exact: true,
        })
        .click();
    await expect(confirmation).not.toBeVisible();
    await expect(row).toHaveCount(1);
    expect(deletes).toBe(0);
  }

  const productResponse = await request.post(
    `${api}/api/v1/admin/base-products`,
    {
      headers,
      data: {
        name: marker,
        carrier_type: "中国移动",
        traffic_property: "通用",
        user_business_type: "自然月",
        service_cycle: 1,
        billing_mode: "prepay",
        package_capacity: 1024,
        capacity_unit: "MB",
      },
    },
  );
  expect(productResponse.status()).toBe(201);
  const productId = (await productResponse.json()).data.id;
  const seeded = await request.put(
    `${api}/api/v1/admin/base-products/${productId}`,
    {
      headers,
      data: {
        favorable_prices: [1, 2].map((cycles) => ({
          cycles,
          distributor_price: "1.00",
          floor_price: "0.00",
        })),
        card_prices: [
          {
            card_type_id: typeId,
            card_type_name: marker,
            is_enabled: true,
            distributor_price: "0.00",
            floor_price: "0.00",
          },
        ],
      },
    },
  );
  expect(seeded.ok()).toBeTruthy();
  await page.goto("/admin/base-products");
  await page.getByLabel("搜索关键词").fill(marker);
  await page.getByRole("button", { name: "查询", exact: true }).click();
  await page
    .locator("tbody tr")
    .filter({ hasText: marker })
    .getByRole("button", { name: "定价", exact: true })
    .click();
  const pricing = page.getByRole("dialog", {
    name: `套餐定价 · ${marker}`,
    exact: true,
  });
  const priceRemove = pricing.getByRole("button", {
    name: "移除此价格",
    exact: true,
  });
  await expect(priceRemove).toHaveCount(2);
  await priceRemove.last().click();
  await expect(confirmation).toContainText("2周期");
  await confirmation.getByRole("button", { name: "取消", exact: true }).click();
  await expect(priceRemove).toHaveCount(2);
  await priceRemove.last().click();
  await confirmation
    .getByRole("button", { name: "确认删除", exact: true })
    .click();
  await expect(priceRemove).toHaveCount(1);
  const cardRemove = pricing.getByRole("button", {
    name: "移除此材质",
    exact: true,
  });
  await cardRemove.click();
  await expect(confirmation).toContainText(marker);
  await confirmation
    .getByRole("button", { name: "关闭弹窗", exact: true })
    .click();
  await expect(cardRemove).toHaveCount(1);
  await cardRemove.click();
  await confirmation
    .getByRole("button", { name: "确认删除", exact: true })
    .click();
  await expect(cardRemove).toHaveCount(0);
  const beforeSave = (
    await (
      await request.get(`${api}/api/v1/admin/base-products/${productId}`, {
        headers,
      })
    ).json()
  ).data;
  expect(beforeSave.favorable_prices).toHaveLength(2);
  expect(beforeSave.card_prices).toHaveLength(1);
  await pricing.getByRole("button", { name: "保存定价", exact: true }).click();
  await expect(pricing).not.toBeVisible();
  const afterSave = (
    await (
      await request.get(`${api}/api/v1/admin/base-products/${productId}`, {
        headers,
      })
    ).json()
  ).data;
  expect(afterSave.favorable_prices).toHaveLength(1);
  expect(afterSave.card_prices).toHaveLength(0);
  expect(deletes).toBe(0);

  await page.goto("/admin/card-types");
  await page.getByLabel("搜索关键词").fill(marker);
  await page.getByRole("button", { name: "查询", exact: true }).click();
  await row.getByRole("button", { name: "删除", exact: true }).click();
  await page.setViewportSize({ width: 390, height: 844 });
  const bounds = await confirmation.boundingBox();
  expect(bounds!.x).toBeGreaterThanOrEqual(0);
  expect(bounds!.width).toBeLessThanOrEqual(390);
  await page.screenshot({
    path: "test-artifacts/delete-confirmation-mobile.png",
  });
  await confirmation
    .getByRole("button", { name: "确认删除", exact: true })
    .click();
  await expect(confirmation).not.toBeVisible();
  await expect(row).toHaveCount(0);
  expect(deletes).toBe(1);
});
