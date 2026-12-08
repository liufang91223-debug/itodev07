import { expect, test } from "@playwright/test";

test("客户端登记付款发送凭证和备注，并可拖动弹窗", async ({ page }) => {
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "payment-test");
    sessionStorage.setItem("iot_area", "client");
  });
  await page.route("**/api/v1/**", async (route) => {
    if (route.request().url().endsWith("/auth/me"))
      return route.fulfill({ json: { code: 0, data: {
        user: { id: 1, name: "付款单位", agent_level: 1 }, permissions: {},
      } } });
    if (route.request().method() === "POST" &&
        route.request().url().endsWith("/recharge-orders"))
      return route.fulfill({ json: { code: 0, data: { id: 1 } } });
    if (new URL(route.request().url()).pathname.endsWith("/recharge-orders"))
      return route.fulfill({ json: { code: 0, items: [
        { id: 1, trade_no: "SK001", agent_name: "付款单位", amount: 5 },
      ], total: 1 } });
    return route.fulfill({ json: { code: 0, items: [], total: 0 } });
  });
  await page.goto("/client/recharge-orders");
  await expect(page.getByRole("columnheader", { name: "付款单位", exact: true })).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "付款信息", exact: true })).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "确认人", exact: true })).toHaveCount(0);
  await page.getByRole("button", { name: "登记付款" }).click();
  const dialog = page.getByRole("dialog", { name: "登记付款" });
  const header = dialog.getByRole("heading", { name: "登记付款" });
  const before = await header.boundingBox();
  expect(before).not.toBeNull();
  await page.mouse.move(before!.x + 10, before!.y + 10);
  await page.mouse.down();
  await page.mouse.move(before!.x + 110, before!.y + 60);
  await page.mouse.up();
  expect((await header.boundingBox())!.x).toBeGreaterThan(before!.x + 50);
  await expect(dialog).toHaveClass(/modal-draggable/);
  await dialog.getByLabel(/登记金额/).fill("5.00");
  await dialog.getByLabel(/付款方式/).selectOption("bank_transfer");
  await dialog.getByLabel(/上传付款凭证/).setInputFiles({
    name: "receipt.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4"),
  });
  await dialog.getByLabel("备注", { exact: true }).fill("线下付款说明");
  const submitted = page.waitForRequest((req) =>
    req.method() === "POST" && req.url().endsWith("/recharge-orders"),
  );
  await dialog.getByRole("button", { name: "确认保存" }).click();
  const request = await submitted;
  expect(request.headers()["content-type"]).toContain("multipart/form-data");
  expect(request.postData()).toContain('name="voucher"; filename="receipt.pdf"');
  expect(request.postData()).toContain("线下付款说明");
  await expect(dialog).not.toBeVisible();
});
