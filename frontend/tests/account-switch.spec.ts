import { test, expect } from "@playwright/test";

const api = process.env.E2E_API_URL || "http://127.0.0.1:18080";
test("客户账号开关默认关闭，关闭需确认且保留原有凭据", async ({
  page,
  request,
}) => {
  const account = process.env.BOOTSTRAP_ACCOUNT!,
    password = process.env.BOOTSTRAP_PASSWORD!;
  const result = await request.post(`${api}/api/v1/admin/auth/login`, {
    data: { login_account: account, password },
  });
  expect(result.ok()).toBeTruthy();
  const headers = {
    Authorization: `Bearer ${(await result.json()).data.token}`,
  };
  const managerResult = await request.post(
    `${api}/api/v1/admin/business-persons`,
    { headers, data: { name: `开关验收经理${Date.now()}`, status: 1 } },
  );
  expect(managerResult.status()).toBe(201);
  const managerId = (await managerResult.json()).data.id;
  const marker = `账号开关验收${Date.now()}`,
    clientAccount = `switch${Date.now()}`,
    clientPassword = "E2e!Account2468";
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  let id: number | undefined;
  try {
    await page.goto("/admin/login");
    await page.getByLabel("登录账号", { exact: true }).fill(account);
    await page.getByLabel("登录密码", { exact: true }).fill(password);
    await page.getByRole("button", { name: "登录工作台", exact: true }).click();
    await expect(page).toHaveURL(/\/admin$/);
    await page.goto("/admin/agents");
    await page.getByRole("button", { name: "新增", exact: true }).click();
    const form = page.getByRole("dialog", { name: /客户管理/ });
    const toggle = form.getByRole("switch", { name: "开启账号" });
    await expect(toggle).not.toBeChecked();
    await expect(form.getByLabel("登录账号")).toHaveCount(0);
    await expect(form.getByLabel("登录密码")).toHaveCount(0);
    await expect(form.getByLabel("账号状态")).toHaveCount(0);
    await form.getByLabel("客户名称").fill(marker);
    await form.getByLabel("客户经理").selectOption(String(managerId));
    await page.setViewportSize({ width: 390, height: 844 });
    const mobileBounds = await form.boundingBox();
    expect(mobileBounds!.x).toBeGreaterThanOrEqual(0);
    expect(mobileBounds!.width).toBeLessThanOrEqual(390);
    await page.screenshot({
      path: "test-artifacts/customer-account-off-mobile.png",
      fullPage: false,
    });
    await form.getByRole("button", { name: "确认保存", exact: true }).click();
    await expect(form).not.toBeVisible();
    const list = await request.get(
      `${api}/api/v1/admin/agents?keyword=${encodeURIComponent(marker)}`,
      { headers },
    );
    id = (await list.json()).items[0].id;
    await page.setViewportSize({ width: 1440, height: 1000 });
    await page.getByLabel("搜索关键词").fill(marker);
    await page.getByRole("button", { name: "查询", exact: true }).click();
    const row = page.locator("tbody tr").filter({ hasText: marker });
    await expect(row).toHaveCount(1);
    await expect(row).toContainText("已关闭");
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await toggle.click();
    await form.getByLabel("登录账号").fill(clientAccount);
    await form.getByLabel("登录密码").fill(clientPassword);
    await page.screenshot({
      path: "test-artifacts/customer-account-on-desktop.png",
      fullPage: false,
    });
    await form.getByRole("button", { name: "确认保存", exact: true }).click();
    await expect(form).not.toBeVisible();
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await toggle.click();
    const confirm = page.getByRole("dialog", {
      name: "确认关闭账号",
      exact: true,
    });
    await expect(confirm).toBeVisible();
    await confirm.getByRole("button", { name: "取消", exact: true }).click();
    await expect(toggle).toBeChecked();
    await toggle.click();
    await page.screenshot({
      path: "test-artifacts/customer-account-confirm-desktop.png",
      fullPage: false,
    });
    await confirm
      .getByRole("button", { name: "确认关闭", exact: true })
      .click();
    await expect(toggle).not.toBeChecked();
    await expect(form.getByLabel("登录账号")).toHaveCount(0);
    await form.getByRole("button", { name: "取消", exact: true }).click();
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await expect(toggle).toBeChecked();
    await toggle.click();
    await confirm
      .getByRole("button", { name: "确认关闭", exact: true })
      .click();
    await form.getByRole("button", { name: "确认保存", exact: true }).click();
    await expect(form).not.toBeVisible();
    await expect(row).toContainText("已关闭");
    const disabled = await request.post(`${api}/api/v1/client/auth/login`, {
      data: { account: clientAccount, password: clientPassword },
    });
    expect(disabled.status()).toBe(401);
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await toggle.click();
    await expect(form.getByLabel("登录账号")).toHaveValue(clientAccount);
    await expect(form.getByLabel("登录密码")).toHaveValue("");
    await form.getByRole("button", { name: "确认保存", exact: true }).click();
    await expect(form).not.toBeVisible();
    const enabled = await request.post(`${api}/api/v1/client/auth/login`, {
      data: { account: clientAccount, password: clientPassword },
    });
    expect(enabled.status()).toBe(200);
    expect(errors).toEqual([]);
  } finally {
    await request.put(`${api}/api/v1/admin/business-persons/${managerId}`, {
      headers,
      data: { status: 2 },
    });
    if (id)
      await request.delete(`${api}/api/v1/admin/agents/${id}`, { headers });
  }
});
