import { test, expect, type Page } from "@playwright/test";

async function mockApi(page: Page, fail = false) {
  const logins: { path: string; body: Record<string, string> }[] = [];
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request(),
      path = new URL(request.url()).pathname;
    const user = path.includes("/admin/")
      ? {
          id: 1,
          name: "测试管理员",
          role_code: "SUPER_ADMIN",
          login_account: "admin-test",
        }
      : { id: 2, name: "测试客户", agent_level: 1, account: "client-test" };
    let data: unknown = {};
    if (path.endsWith("/auth/login")) {
      logins.push({ path, body: request.postDataJSON() });
      if (fail) {
        await route.fulfill({
          status: 401,
          json: { code: 1001, message: "账号或密码错误" },
        });
        return;
      }
      data = { token: "login-fixture-token", user, permissions: {} };
    } else if (path.endsWith("/auth/me")) data = { user, permissions: {} };
    else if (path.endsWith("/dashboard"))
      data = {
        stats: {},
        trend: { orderTrend: [] },
        simCardDistribution: [],
        recentOrders: [],
      };
    await route.fulfill({ json: { code: 0, data } });
  });
  return logins;
}

async function signIn(page: Page, area: "admin" | "client", remember = false) {
  await page.goto(`/${area}/login`);
  await page.getByLabel("登录账号", { exact: true }).fill(`${area}-test`);
  await page
    .getByLabel("登录密码", { exact: true })
    .fill(`${area}-fixture-password`);
  await page.getByRole("checkbox", { name: "记住账号" }).setChecked(remember);
  await page.getByRole("button", { name: "登录工作台" }).click();
  await expect(page).toHaveURL(new RegExp(`/${area}$`));
}

test("登录身份仅由 URL 决定，失败时不缓存账号", async ({ page }) => {
  const logins = await mockApi(page, true);
  await page.addInitScript(() => sessionStorage.setItem("iot_area", "client"));
  for (const area of ["admin", "client"] as const) {
    await page.goto(`/${area}/login`);
    await expect(
      page.getByRole("heading", {
        name: area === "admin" ? "管理端登录" : "客户端登录",
      }),
    ).toBeVisible();
    await expect(
      page.getByRole("button", { name: /^(管理端|客户端)$/ }),
    ).toHaveCount(0);
    await expect(
      page.getByRole("checkbox", { name: "记住账号" }),
    ).not.toBeChecked();
    await page.getByLabel("登录账号", { exact: true }).fill("fixture");
    await page.getByLabel("登录密码", { exact: true }).fill("wrong-password");
    await page.getByRole("checkbox", { name: "记住账号" }).check();
    await page.getByRole("button", { name: "登录工作台" }).click();
    await expect(page.getByRole("alert")).toHaveText("账号或密码错误");
    expect(logins.at(-1)).toEqual({
      path: `/api/v1/${area}/auth/login`,
      body:
        area === "admin"
          ? { login_account: "fixture", password: "wrong-password" }
          : { account: "fixture", password: "wrong-password" },
    });
    expect(
      await page.evaluate(
        (area) => localStorage.getItem(`iot_saved_login_${area}`),
        area,
      ),
    ).toBeNull();
  }
  await page.goto("/login");
  await expect(page).toHaveURL(/\/admin\/login$/);
});

test("记住账号在刷新后回填，两端隔离且不存储密码，取消立即清除", async ({
  page,
}) => {
  await mockApi(page);
  await signIn(page, "admin", true);
  await page.goto("/client");
  await expect(page).toHaveURL(/\/client\/login$/);
  await expect(page.getByLabel("登录密码", { exact: true })).toHaveValue("");
  await expect(
    page.getByRole("checkbox", { name: "记住账号" }),
  ).not.toBeChecked();
  await signIn(page, "client", true);
  expect(
    await page.evaluate(() =>
      JSON.parse(localStorage.getItem("iot_saved_login_admin")!),
    ),
  ).toEqual({ account: "admin-test" });
  expect(
    await page.evaluate(() =>
      JSON.parse(localStorage.getItem("iot_saved_login_client")!),
    ),
  ).toEqual({ account: "client-test" });
  await page.goto("/admin/login");
  await page.reload();
  await expect(page.getByLabel("登录账号", { exact: true })).toHaveValue(
    "admin-test",
  );
  await expect(page.getByLabel("登录密码", { exact: true })).toHaveValue("");
  await expect(page.getByRole("checkbox", { name: "记住账号" })).toBeChecked();
  await page.screenshot({
    path: "test-artifacts/login-admin-saved.png",
    fullPage: true,
  });
  await page.getByRole("checkbox", { name: "记住账号" }).uncheck();
  expect(
    await page.evaluate(() => localStorage.getItem("iot_saved_login_admin")),
  ).toBeNull();
  await page.reload();
  await expect(page.getByLabel("登录密码", { exact: true })).toHaveValue("");
  await page.goto("/client/login");
  await expect(page.getByLabel("登录密码", { exact: true })).toHaveValue("");
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByRole("checkbox", { name: "记住账号" })).toBeVisible();
  await page.screenshot({
    path: "test-artifacts/login-client-mobile.png",
    fullPage: true,
  });
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBeTruthy();
});

test("不勾选不保存，缓存异常也不影响登录", async ({ page }) => {
  await mockApi(page);
  await signIn(page, "admin");
  expect(
    await page.evaluate(() => localStorage.getItem("iot_saved_login_admin")),
  ).toBeNull();
  await page.evaluate(() =>
    localStorage.setItem("iot_saved_login_client", "{broken"),
  );
  await page.goto("/client/login");
  await expect(page.getByLabel("登录密码", { exact: true })).toHaveValue("");
  expect(
    await page.evaluate(() => localStorage.getItem("iot_saved_login_client")),
  ).toBeNull();
  await page.addInitScript(() => {
    for (const name of ["getItem", "setItem", "removeItem"] as const) {
      const original = Storage.prototype[name];
      Object.defineProperty(Storage.prototype, name, {
        value: function (this: Storage, key: string, ...args: string[]) {
          if (this === localStorage && key.startsWith("iot_saved_login_"))
            throw new DOMException("Storage disabled", "SecurityError");
          return Reflect.apply(original, this, [key, ...args]);
        },
      });
    }
  });
  await signIn(page, "client", true);
});

test("修改密码成功后清除当前端保存的旧密码", async ({ page }) => {
  await mockApi(page);
  await signIn(page, "admin", true);
  await page.goto("/admin/settings");
  await page
    .getByLabel("当前密码", { exact: true })
    .fill("admin-fixture-password");
  await page.getByLabel(/^新密码/).fill("new-fixture-password");
  await page
    .getByLabel("确认新密码", { exact: true })
    .fill("new-fixture-password");
  await page.getByRole("button", { name: "保存新密码" }).click();
  await expect(page).toHaveURL(/\/admin\/login\?passwordChanged=1$/);
  await expect(page.getByLabel("登录密码", { exact: true })).toHaveValue("");
  await expect(
    page.getByRole("checkbox", { name: "记住账号" }),
  ).not.toBeChecked();
  expect(
    await page.evaluate(() => localStorage.getItem("iot_saved_login_admin")),
  ).toBeNull();
});

test("旧版两个入口保存的明文密码在应用启动时清除", async ({ page }) => {
  await mockApi(page);
  await page.addInitScript(() => {
    for (const area of ["admin", "client"]) {
      localStorage.setItem(
        `iot_saved_login_${area}`,
        JSON.stringify({
          account: `${area}-legacy`,
          password: "old-plaintext-password",
        }),
      );
    }
  });
  await page.goto("/admin/login");
  await expect(page.getByLabel("登录账号", { exact: true })).toHaveValue(
    "admin-legacy",
  );
  await expect(page.getByLabel("登录密码", { exact: true })).toHaveValue("");
  for (const area of ["admin", "client"]) {
    expect(
      await page.evaluate(
        (area) => JSON.parse(localStorage.getItem(`iot_saved_login_${area}`)!),
        area,
      ),
    ).toEqual({ account: `${area}-legacy` });
  }
});
