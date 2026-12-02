import { test, expect } from "@playwright/test";

const api = process.env.E2E_API_URL || "http://127.0.0.1:18080";
test("客户基本资料、多联系人和省市区联动可保存并回显", async ({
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
  const marker = `联系人验收${Date.now()}`;
  const person = await request.post(`${api}/api/v1/admin/business-persons`, {
    headers,
    data: { name: `${marker}经理`, status: 1 },
  });
  expect(person.status()).toBe(201);
  const managerId = (await person.json()).data.id;
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  let customerId: number | undefined;
  try {
    await page.goto("/admin/login");
    await page.getByLabel("登录账号", { exact: true }).fill(account);
    await page.getByLabel("登录密码", { exact: true }).fill(password);
    await page.getByRole("button", { name: "登录工作台", exact: true }).click();
    await expect(page).toHaveURL(/\/admin$/);
    await page.goto("/admin/agents");
    await page.getByRole("button", { name: "新增", exact: true }).click();
    const form = page.getByRole("dialog", { name: /客户管理/ });
    await expect(form.getByLabel("联系人1姓名")).toHaveCount(0);
    await expect(
      form.getByRole("switch", { name: "开启账号" }),
    ).not.toBeChecked();
    await form.getByLabel("客户名称").fill(marker);
    await form.getByLabel("客户经理").selectOption(String(managerId));
    await form.getByLabel("手机号码", { exact: true }).fill("13800000001");
    await form.getByLabel("企业法人", { exact: true }).fill("张法人");
    await form
      .getByLabel("营业执照编码", { exact: true })
      .fill("91310000123456789X");
    await form.getByLabel("注册地址", { exact: true }).fill("上海市测试路1号");
    await form.getByLabel(/注册资本/).fill("200000.50");
    await form.getByRole("button", { name: "添加联系人" }).click();
    await form.getByLabel("联系人1联系电话").fill("13900000001");
    await form.getByRole("button", { name: "确认保存", exact: true }).click();
    await expect(form).toBeVisible();
    expect(
      await form
        .getByLabel("联系人1姓名")
        .evaluate((el: HTMLInputElement) => el.validity.valueMissing),
    ).toBeTruthy();
    await form.getByLabel("联系人1姓名").fill("张采购");
    await form.getByLabel("联系人1座机").fill("021-12345678");
    await form.getByLabel("联系人1部门").fill("采购部");
    await form.getByLabel("联系人1邮箱").fill("first@example.com");
    await form.getByLabel("联系人1省份").selectOption({ label: "广东省" });
    await form.getByLabel("联系人1城市").selectOption({ label: "广州市" });
    await form.getByLabel("联系人1区县").selectOption({ label: "天河区" });
    await form.getByLabel("联系人1省份").selectOption({ label: "北京市" });
    await expect(form.getByLabel("联系人1城市")).toHaveValue("");
    await expect(form.getByLabel("联系人1区县")).toHaveValue("");
    await form.getByLabel("联系人1城市").selectOption({ label: "北京市" });
    await form.getByLabel("联系人1区县").selectOption({ label: "海淀区" });
    await form.getByLabel("联系人1详细地址").fill("测试街道1号");
    await form.getByRole("button", { name: "添加联系人" }).click();
    await form.getByLabel("联系人2姓名").fill("李财务");
    await form.getByRole("radio", { name: "设联系人2为默认" }).check();
    await expect(
      form.getByRole("radio", { name: "设联系人1为默认" }),
    ).not.toBeChecked();
    await page.screenshot({
      path: "test-artifacts/customer-contacts-desktop.png",
    });
    await page.setViewportSize({ width: 390, height: 844 });
    const bounds = await form.boundingBox();
    expect(bounds!.x).toBeGreaterThanOrEqual(0);
    expect(bounds!.width).toBeLessThanOrEqual(390);
    await page.screenshot({
      path: "test-artifacts/customer-contacts-mobile.png",
    });
    await form.getByRole("button", { name: "确认保存", exact: true }).click();
    await expect(form).not.toBeVisible();
    const list = await request.get(
      `${api}/api/v1/admin/agents?keyword=${encodeURIComponent(marker)}`,
      { headers },
    );
    customerId = (await list.json()).items[0].id;
    const detail = await request.get(
      `${api}/api/v1/admin/agents/${customerId}`,
      { headers },
    );
    const saved = (await detail.json()).data;
    expect(saved.contacts).toHaveLength(2);
    expect(saved.contacts[0]).toMatchObject({
      name: "张采购",
      landline: "021-12345678",
      department: "采购部",
      province_name: "北京市",
      district_name: "海淀区",
      is_default: 0,
    });
    expect(saved.contacts[1]).toMatchObject({ name: "李财务", is_default: 1 });
    expect(Number(saved.registered_capital)).toBe(200000.5);
    await page.setViewportSize({ width: 1440, height: 1000 });
    await page.getByLabel("搜索关键词").fill(marker);
    await page.getByRole("button", { name: "查询", exact: true }).click();
    const row = page.locator("tbody tr").filter({ hasText: marker });
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await expect(form.getByLabel("联系人1姓名")).toHaveValue("张采购");
    await expect(form.getByLabel("联系人1区县")).toHaveValue(
      saved.contacts[0].district_code,
    );
    await form.getByLabel("删除联系人2").click();
    const confirmation = page.getByRole("dialog", {
      name: "确认删除",
      exact: true,
    });
    await expect(confirmation).toContainText("李财务");
    await expect(confirmation).toContainText("默认联系人");
    await expect(
      confirmation.getByRole("button", { name: "取消", exact: true }),
    ).toBeFocused();
    await confirmation
      .getByRole("button", { name: "取消", exact: true })
      .click();
    await expect(form.getByLabel("联系人2姓名")).toHaveValue("李财务");
    await expect(
      form.getByRole("radio", { name: "设联系人2为默认" }),
    ).toBeChecked();
    await form.getByLabel("删除联系人2").click();
    await confirmation
      .getByRole("button", { name: "确认删除", exact: true })
      .click();
    await expect(confirmation).not.toBeVisible();
    await expect(form.getByLabel("联系人2姓名")).toHaveCount(0);
    await form.getByRole("radio", { name: "设联系人1为默认" }).check();
    await form.getByRole("button", { name: "确认保存", exact: true }).click();
    await expect(form).not.toBeVisible();
    const edited = (
      await (
        await request.get(`${api}/api/v1/admin/agents/${customerId}`, {
          headers,
        })
      ).json()
    ).data;
    expect(edited.contacts).toHaveLength(1);
    expect(edited.contacts[0].id).toBe(saved.contacts[0].id);
    expect(edited.contact_person).toBe("张采购");
    expect(errors).toEqual([]);
  } finally {
    if (customerId)
      await request.delete(`${api}/api/v1/admin/agents/${customerId}`, {
        headers,
      });
    await request.put(`${api}/api/v1/admin/business-persons/${managerId}`, {
      headers,
      data: { status: 2 },
    });
  }
});
