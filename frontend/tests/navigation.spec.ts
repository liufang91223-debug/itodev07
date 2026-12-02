import { test, expect, type Page } from "@playwright/test";

async function expectRegularTypography(page: Page) {
  const heavyText = await page.locator("body").evaluate((body) =>
    Array.from(body.querySelectorAll<HTMLElement>("*"))
      .filter((element) => {
        const style = getComputedStyle(element);
        return (
          element.getClientRects().length > 0 &&
          style.visibility === "visible" &&
          Array.from(element.childNodes).some(
            (node) =>
              node.nodeType === Node.TEXT_NODE && node.textContent?.trim(),
          ) &&
          Number(style.fontWeight) > 400
        );
      })
      .map((element) => ({
        text: element.textContent?.trim().slice(0, 40),
        weight: getComputedStyle(element).fontWeight,
      })),
  );
  expect(heavyText).toEqual([]);
}

test("菜单分组默认收起、随页面展开，桌面和手机列表保持黑色易读且全站使用常规字重", async ({
  page,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto("/admin/login");
  await expectRegularTypography(page);
  await page
    .getByLabel("登录账号", { exact: true })
    .fill(process.env.BOOTSTRAP_ACCOUNT!);
  await page
    .getByLabel("登录密码", { exact: true })
    .fill(process.env.BOOTSTRAP_PASSWORD!);
  await page.getByRole("button", { name: "登录工作台", exact: true }).click();
  await expect(page).toHaveURL(/\/admin$/);
  await expectRegularTypography(page);
  await page.screenshot({
    path: "test-artifacts/typography-dashboard.png",
    fullPage: true,
  });
  const nav = page.getByRole("navigation", { name: "主导航" });
  await expect(
    nav.locator(".nav-group-toggle[aria-expanded=true]"),
  ).toHaveCount(0);
  await expect(
    nav.getByRole("link", { name: "客户管理", exact: true }),
  ).toHaveCount(0);
  const business = nav.getByRole("button", { name: "业务管理", exact: true });
  const finance = nav.getByRole("button", { name: "财务中心", exact: true });
  await business.click();
  await expect(
    nav.getByRole("link", { name: "客户管理", exact: true }),
  ).toBeVisible();
  await finance.click();
  await expect(business).toHaveAttribute("aria-expanded", "false");
  await expect(finance).toHaveAttribute("aria-expanded", "true");
  await expect(
    nav.locator(".nav-group-toggle[aria-expanded=true]"),
  ).toHaveCount(1);
  await finance.press("Enter");
  await expect(finance).toHaveAttribute("aria-expanded", "false");
  await business.press("Space");
  await nav.getByRole("link", { name: "客户管理", exact: true }).click();
  await expect(page).toHaveURL(/\/admin\/agents$/);
  await expect(business).toHaveAttribute("aria-expanded", "true");
  await page.reload();
  await expect(business).toHaveAttribute("aria-expanded", "true");
  await expect(finance).toHaveAttribute("aria-expanded", "false");
  await page.getByRole("button", { name: "新增", exact: true }).click();
  const form = page.getByRole("dialog", { name: /客户管理/ });
  await expect(form).toBeVisible();
  await form.getByRole("switch", { name: "开启账号" }).click();
  await form.getByRole("button", { name: "添加联系人" }).click();
  await expectRegularTypography(page);
  await page.screenshot({
    path: "test-artifacts/typography-customer-form.png",
    fullPage: true,
  });
  await form.getByRole("button", { name: "取消", exact: true }).click();
  await page.goto("/admin/api-call-rules");
  await expect(page.locator(".page-heading h1")).toBeVisible();
  await expectRegularTypography(page);
  await page.goto("/admin/admin-users");
  const system = nav.getByRole("button", { name: "系统设置", exact: true });
  await expect(system).toHaveAttribute("aria-expanded", "true");
  const table = page.locator(".data-panel table");
  await expect(table.locator("tbody tr").first()).toBeVisible();
  for (const selector of [
    "th",
    "td",
    "td .cell-text",
    ".record-link",
    ".badge",
    ".text-button",
  ]) {
    const cells = table.locator(selector);
    expect(await cells.count()).toBeGreaterThan(0);
    for (const element of await cells.all()) {
      await expect(element).toHaveCSS("color", "rgb(0, 0, 0)");
    }
  }
  await expectRegularTypography(page);
  await expect(table.locator("td").first()).toHaveCSS("font-size", "14px");
  expect(
    (await table.locator("tbody tr").first().boundingBox())!.height,
  ).toBeGreaterThanOrEqual(66);
  await page.screenshot({
    path: "test-artifacts/navigation-list-desktop.png",
    fullPage: true,
  });
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(
    page.getByRole("button", { name: "打开导航", exact: true }),
  ).toBeVisible();
  await page.getByRole("button", { name: "打开导航", exact: true }).click();
  await expect(system).toBeVisible();
  await expect(system).toHaveAttribute("aria-expanded", "true");
  await business.click();
  await expect(system).toHaveAttribute("aria-expanded", "false");
  await page.screenshot({ path: "test-artifacts/navigation-mobile.png" });
  await nav.getByRole("link", { name: "通用套餐", exact: true }).click();
  await expect(page).toHaveURL(/\/admin\/base-products$/);
  await expect(page.locator(".sidebar")).not.toHaveClass(/\bopen\b/);
  await page.goto("/admin/admin-users");
  await expectRegularTypography(page);
  await expect(table.locator("td").first()).toHaveCSS("font-size", "14px");
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  await page.screenshot({
    path: "test-artifacts/navigation-list-mobile.png",
    fullPage: true,
  });
  expect(errors).toEqual([]);
});
