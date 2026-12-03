import { test, expect, type Page } from "@playwright/test";

type Row = Record<string, any>;
async function setup(
  page: Page,
  writable = true,
  initialAccount: Row | null = null,
) {
  const categories: Row[] = [
    {
      id: 1,
      code: "CMCC",
      name: "中国移动",
      handler: "CMCC",
      account_type: "运营商API",
      carrier_type: "移动",
      status: 1,
      builtin: 1,
      account_count: 1,
    },
    {
      id: 2,
      code: "CMTE",
      name: "中国电信",
      handler: "CMTE",
      account_type: "运营商API",
      carrier_type: "电信",
      status: 1,
      builtin: 1,
      account_count: 0,
    },
    {
      id: 3,
      code: "CTBOSS",
      name: "CTBOSS",
      handler: "CTBOSS",
      account_type: "第三方API",
      status: 1,
      builtin: 1,
      account_count: 0,
    },
  ];
  categories.forEach((row) =>
    Object.assign(row, { sort_order: 0, description: "" }),
  );
  const writes: { path: string; body: Row }[] = [];
  let account: Row | null = initialAccount;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "fixture-token");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname,
      method = req.method();
    let data: unknown;
    if (path.endsWith("/auth/me"))
      data = {
        user: {
          name: "分类维护员",
          role_code: writable ? "SUPER_ADMIN" : "VIEWER",
        },
        permissions: writable ? {} : { "/carrier_accounts": { view: true } },
      };
    else if (path.endsWith("/external-categories/CMCC/catalog"))
      data = {
        category: categories[0],
        endpoints: [
          {
            key: "cmcc.CMIOT_API25S05",
            name: "三码查询",
            method: "GET",
            path: "/query/sim-card-info/batch",
            readOnly: true,
          },
        ],
        operations: ["info", "status", "usage"],
      };
    else if (path.endsWith("/external-categories") && method === "GET")
      data = {
        items: categories,
        handlers: [
          { code: "CMCC", name: "中国移动直连" },
          { code: "CMTE", name: "中国电信直连" },
          { code: "CTBOSS", name: "CTBOSS" },
        ],
      };
    else if (path.includes("/external-categories") && method !== "GET") {
      const body = req.postDataJSON();
      writes.push({ path, body });
      if (method === "POST")
        categories.push({
          ...body,
          id: 4,
          account_type: "第三方API",
          builtin: 0,
          account_count: 0,
        });
      else
        Object.assign(
          categories.find((c) => String(c.id) === path.split("/").at(-1))!,
          body,
        );
      data = { id: 4 };
    } else if (path.endsWith("/carrier-accounts/form-options"))
      data = {
        suppliers: [{ id: 1, name: "测试供应商", status: 1 }],
        external_categories: categories,
      };
    else if (
      (path.endsWith("/carrier-accounts") && method === "POST") ||
      (path.endsWith("/carrier-accounts/1") && method === "PUT")
    ) {
      const body = req.postDataJSON();
      writes.push({ path, body });
      if (
        method === "PUT" &&
        Number(account?.active_query_job_count || 0) > 0 &&
        body.external_api_category !== account?.external_api_category
      ) {
        await route.fulfill({
          status: 409,
          json: {
            code: 2001,
            message:
              "账户存在排队、执行或等待重试中的查询任务，任务全部结束后才能修改外部分类",
          },
        });
        return;
      }
      account = { ...account, ...body, id: 1 };
      for (const key of [
        "api_password",
        "api_access_key",
        "api_secret_key",
        "platform_password",
      ]) {
        account[`${key}_configured`] =
          !!body[key] || !!account[`${key}_configured`];
        delete account[key];
      }
      data = { id: 1 };
    } else if (path.endsWith("/carrier-accounts/1")) data = account;
    else if (path.endsWith("/carrier-accounts")) {
      await route.fulfill({
        json: {
          code: 0,
          items: account ? [account] : [],
          total: account ? 1 : 0,
        },
      });
      return;
    } else if (path.endsWith("/cmcc/accounts")) data = [];
    else {
      await route.fulfill({
        status: 404,
        json: { code: 2001, message: `Unexpected API ${path}` },
      });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/carrier-accounts");
  return {
    categories,
    writes,
    setActiveJobs: (count: number) => {
      if (account) account.active_query_job_count = count;
    },
  };
}

test("字典按分类查看接口、固定内置路由并支持停用，手机无页面横向溢出", async ({
  page,
}) => {
  const { writes } = await setup(page);
  await page.getByRole("button", { name: "外部分类字典", exact: true }).click();
  const dialog = page.getByRole("dialog", {
    name: "外部分类字典",
    exact: true,
  });
  const mobile = dialog.locator("tbody tr").filter({ hasText: "中国移动" });
  await mobile.getByRole("button", { name: "查看接口", exact: true }).click();
  const catalog = page.getByRole("dialog", {
    name: "分类接口 · CMCC",
    exact: true,
  });
  await expect(catalog).toContainText("cmcc.CMIOT_API25S05");
  await expect(catalog.locator("tbody tr")).toContainText("CMCC");
  await catalog.getByRole("button", { name: "关闭弹窗", exact: true }).click();
  await mobile.getByRole("button", { name: "编辑分类", exact: true }).click();
  await expect(dialog.getByLabel("分类编码", { exact: true })).toBeDisabled();
  await expect(
    dialog.getByRole("combobox", { name: "协议处理器", exact: true }),
  ).toBeDisabled();
  await dialog
    .getByRole("combobox", { name: "分类状态", exact: true })
    .selectOption("0");
  await dialog.getByRole("button", { name: "保存分类", exact: true }).click();
  await expect(mobile.locator(".status-badge")).toContainText("停用");
  expect(writes[0].body).toMatchObject({
    code: "CMCC",
    handler: "CMCC",
    status: 0,
  });
  await page.setViewportSize({ width: 390, height: 844 });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  await page.screenshot({
    path: "test-artifacts/external-categories-mobile.png",
    fullPage: true,
    animations: "disabled",
  });
});

test("账户新增和编辑从字典选择、回显并保存分类，协议随分类切换，电信只展示CMTE", async ({
  page,
}) => {
  const { writes } = await setup(page);
  await page.getByRole("button", { name: "外部分类字典", exact: true }).click();
  const dict = page.getByRole("dialog", { name: "外部分类字典", exact: true });
  await dict.getByRole("button", { name: "新增分类", exact: true }).click();
  await dict.getByLabel("分类编码", { exact: true }).fill("PARTNER_A");
  await dict.getByLabel("分类名称", { exact: true }).fill("供应商A");
  await dict
    .getByRole("combobox", { name: "协议处理器", exact: true })
    .selectOption("CTBOSS");
  await dict.getByRole("button", { name: "保存分类", exact: true }).click();
  await expect(
    dict.locator("tbody tr").filter({ hasText: "PARTNER_A" }),
  ).toContainText("供应商A");
  await dict.getByRole("button", { name: "关闭弹窗", exact: true }).click();
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const form = page.getByRole("dialog", {
    name: "新增运营商账户",
    exact: true,
  });
  const category = form.getByRole("combobox", { name: /^外部分类/ });
  await expect(category).toHaveValue("CMCC");
  await form
    .getByRole("combobox", { name: /^运营商种类/ })
    .selectOption("电信");
  await expect(category).toHaveValue("CMTE");
  await expect(category.locator("option")).toHaveCount(2);
  await form
    .getByRole("combobox", { name: "账户类型", exact: true })
    .selectOption("第三方API");
  await category.selectOption("PARTNER_A");
  await expect(form.getByRole("textbox", { name: /^供应商协议/ })).toHaveValue(
    "CTBOSS",
  );
  await expect(
    form.getByRole("textbox", { name: /^供应商协议/ }),
  ).toHaveAttribute("readonly", "");
  await form
    .getByRole("textbox", { name: /^账户名称/ })
    .fill("供应商A电信账户");
  await form.getByRole("combobox", { name: /^所属供应商/ }).selectOption("1");
  await form
    .getByRole("textbox", { name: /^供应商 API 地址/ })
    .fill("https://supplier.invalid");
  await form
    .getByRole("combobox", { name: "接口调用", exact: true })
    .selectOption("1");
  await form
    .getByLabel("API Key / 用户名", { exact: true })
    .fill("fixture-user");
  await form
    .getByLabel("API Secret / 密码", { exact: true })
    .fill("fixture-key");
  await form.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(form).not.toBeVisible();
  expect(writes.at(-1)?.body).toMatchObject({
    external_api_category: "PARTNER_A",
    api_adapter: "CTBOSS",
    account_type: "第三方API",
    carrier_type: "电信",
    auth_method: "ak_sk",
  });
  const row = page.locator("tbody tr").filter({ hasText: "供应商A电信账户" });
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  const edit = page.getByRole("dialog", {
    name: "编辑运营商账户",
    exact: true,
  });
  const editCategory = edit.getByRole("combobox", { name: /^外部分类/ });
  await expect(editCategory).toHaveValue("PARTNER_A");
  await expect(edit.getByRole("textbox", { name: /^供应商协议/ })).toHaveValue(
    "CTBOSS",
  );
  await expect(edit.getByLabel(/^API Key/)).toHaveValue("");
  await editCategory.selectOption("CTBOSS");
  await edit.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(edit).not.toBeVisible();
  expect(writes.at(-1)).toMatchObject({
    path: "/api/v1/admin/carrier-accounts/1",
    body: {
      external_api_category: "CTBOSS",
      api_adapter: "CTBOSS",
      api_access_key: "",
      api_secret_key: "",
    },
  });
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  await expect(editCategory).toHaveValue("CTBOSS");
});

test("分类只读权限保留查看入口且隐藏维护操作", async ({ page }) => {
  const { writes } = await setup(page, false);
  await page.getByRole("button", { name: "外部分类字典", exact: true }).click();
  const dict = page.getByRole("dialog", { name: "外部分类字典", exact: true });
  await expect(
    dict.getByRole("button", { name: "查看接口", exact: true }),
  ).toHaveCount(3);
  await expect(
    dict.getByRole("button", { name: "新增分类", exact: true }),
  ).toHaveCount(0);
  await expect(
    dict.getByRole("button", { name: "编辑分类", exact: true }),
  ).toHaveCount(0);
  await expect(
    dict.getByRole("button", { name: "删除分类", exact: true }),
  ).toHaveCount(0);
  expect(writes).toHaveLength(0);
});

test("未结束任务锁定分类及联动字段，普通编辑可保存，弹窗打开后产生任务也会拦截，结束后可修改", async ({
  page,
}) => {
  const { categories, writes, setActiveJobs } = await setup(page, true, {
    id: 1,
    name: "任务中账户",
    supplier_id: 1,
    carrier_type: "移动",
    status: 1,
    account_type: "运营商API",
    api_enabled: 1,
    auth_method: "appid_password",
    external_api_category: "CMCC",
    api_app_code: "fixture-app",
    api_password_configured: true,
    active_query_job_count: 2,
  });
  categories.push({
    ...categories[0],
    id: 4,
    code: "CMCC_ALT",
    name: "移动备用分类",
    builtin: 0,
  });
  const row = page.locator("tbody tr").filter({ hasText: "任务中账户" });
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  const form = page.getByRole("dialog", {
    name: "编辑运营商账户",
    exact: true,
  });
  const category = form.getByRole("combobox", { name: /^外部分类/ });
  await expect(form.getByRole("status")).toContainText("2 个未结束的查询任务");
  for (const name of [/^外部分类/, /^账户类型/, /^运营商种类/]) {
    await expect(form.getByRole("combobox", { name })).toBeDisabled();
  }
  await expect(category).toHaveValue("CMCC");
  await form
    .getByRole("textbox", { name: /^账户名称/ })
    .fill("任务中账户已编辑");
  await form.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(form).not.toBeVisible();
  expect(writes.at(-1)?.body).toMatchObject({
    external_api_category: "CMCC",
    name: "任务中账户已编辑",
  });
  setActiveJobs(0);
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  await expect(category).toBeEnabled();
  await category.selectOption("CMCC_ALT");
  setActiveJobs(1);
  await form.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(form).toBeVisible();
  await expect(form.getByRole("alert")).toContainText(
    "任务全部结束后才能修改外部分类",
  );
  await form.getByRole("button", { name: "取消", exact: true }).click();
  setActiveJobs(0);
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  await expect(category).toHaveValue("CMCC");
  await category.selectOption("CMCC_ALT");
  await form.getByRole("button", { name: "保存账户", exact: true }).click();
  await expect(form).not.toBeVisible();
  await row.getByRole("button", { name: "编辑", exact: true }).click();
  await expect(category).toHaveValue("CMCC_ALT");
});
