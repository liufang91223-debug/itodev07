import { test, expect, type Page } from "@playwright/test";

async function setup(page: Page, fail = false) {
  const posts: { path: string; body: Record<string, unknown> }[] = [];
  let created = false,
    reads = 0;
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "fixture-token");
    sessionStorage.setItem("iot_area", "admin");
    // HTTP LAN pages do not provide crypto.randomUUID.
    Object.defineProperty(crypto, "randomUUID", { value: undefined });
  });
  const accounts = [
    {
      id: 653,
      name: "上海伊息-SHYYWL",
      account_type: "第三方API",
      external_api_category: "CUSTOM_YIXI",
      external_api_category_name: "伊息专用分类",
      supported: true,
      reason: "获取流量池列表 getPoolList",
    },
    {
      id: 20,
      name: "湖南常德移动",
      account_type: "运营商API",
      external_api_category: "CMCC",
      external_api_category_name: "中国移动直连",
      supported: true,
      reason: "移动直连：群组列表 + 套餐余量 + 本月用量 + 成员数",
    },
    {
      id: 30,
      name: "Jasper账户",
      account_type: "第三方API",
      external_api_category: "JASPER",
      external_api_category_name: "Jasper",
      supported: false,
      reason: "该外部分类尚未接入流量池列表接口",
    },
  ];
  await page.route("**/api/v1/**", async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname;
    let data: unknown = {};
    if (path.endsWith("/auth/me"))
      data = {
        user: { name: "池操作员", role_code: "OPERATOR" },
        permissions: {
          "/carrier_traffic_pools": { view: true, edit: true, export: true },
        },
      };
    else if (path.endsWith("/filter-options"))
      data = { suppliers: [], accounts };
    else if (path.endsWith("/sync-options")) data = accounts;
    else if (path.endsWith("/sync-jobs") && req.method() === "POST") {
      posts.push({ path, body: req.postDataJSON() });
      created = true;
      data = { id: 91 };
    } else if (path.endsWith("/sync-jobs"))
      data =
        created && path.includes("/653/")
          ? [{ id: 91, state: "running", created_at: "2026-12-04T10:00:00" }]
          : [];
    else if (path.endsWith("/sync-jobs/91")) {
      reads++;
      data = {
        id: 91,
        state: reads > 1 ? (fail ? "partial" : "succeeded") : "running",
        updated_at: "2026-12-04T10:01:00",
        items: [
          {
            state: reads > 1 ? (fail ? "failed" : "succeeded") : "running",
            attempts: 1,
            reading: fail ? {} : { received: 1, created: 1, updated: 0 },
            errors: fail ? { request: "SIGNATURE_INVALID" } : {},
          },
        ],
      };
    } else if (path.endsWith("/carrier-traffic-pools")) {
      await route.fulfill({ json: { code: 0, items: [], total: 0 } });
      return;
    }
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/carrier-traffic-pools");
  await page
    .getByRole("button", { name: "同步运营商流量池", exact: true })
    .click();
  return {
    posts,
    dialog: page.getByRole("dialog", { name: "同步运营商流量池" }),
  };
}

test("按外部分类提交真实同步任务协议，轮询结果且支持 HTTP 局域网", async ({
  page,
}) => {
  const { posts, dialog } = await setup(page);
  await expect(dialog.getByText("第三方API", { exact: true })).toBeVisible();
  await expect(dialog.getByText("伊息专用分类（CUSTOM_YIXI）")).toBeVisible();
  await dialog.getByRole("button", { name: "开始同步", exact: true }).click();
  await expect(
    dialog.getByText("获取 1 个流量池，新增 1 个，更新 0 个。"),
  ).toBeVisible();
  expect(posts).toHaveLength(1);
  expect(posts[0]!.path).toContain("/accounts/653/sync-jobs");
  expect(Object.keys(posts[0]!.body)).toEqual(["request_key"]);
  expect(posts[0]!.body.request_key).toMatch(/^[a-zA-Z0-9:_-]{8,100}$/);
  await dialog.getByRole("button", { name: "关闭弹窗" }).click();
  await page
    .getByRole("button", { name: "同步运营商流量池", exact: true })
    .click();
  await expect(
    dialog.getByText("获取 1 个流量池，新增 1 个，更新 0 个。"),
  ).toBeVisible();
  expect(posts).toHaveLength(1);
});

test("未接入的第三方分类明确说明并禁止错调", async ({ page }) => {
  const { posts, dialog } = await setup(page);
  await dialog.getByLabel("运营商账户", { exact: true }).selectOption("30");
  await expect(dialog.getByText("第三方API", { exact: true })).toBeVisible();
  await expect(
    dialog.getByText("该外部分类尚未接入流量池列表接口"),
  ).toBeVisible();
  await expect(
    dialog.getByRole("button", { name: "开始同步", exact: true }),
  ).toBeDisabled();
  expect(posts).toHaveLength(0);
});

test("后台接口失败时显示失败原因，允许重新同步", async ({ page }) => {
  const { posts, dialog } = await setup(page, true);
  await dialog.getByRole("button", { name: "开始同步", exact: true }).click();
  await expect(
    dialog.getByText("SIGNATURE_INVALID", { exact: true }),
  ).toBeVisible();
  await expect(dialog.getByText("任务状态：部分完成")).toBeVisible();
  await expect(
    dialog.getByRole("button", { name: "开始同步", exact: true }),
  ).toBeEnabled();
  expect(posts).toHaveLength(1);
});

test("移动直连账户显示组合查询并提交对应账户的后台任务", async ({ page }) => {
  const { posts, dialog } = await setup(page);
  await dialog.getByLabel("运营商账户", { exact: true }).selectOption("20");
  await expect(
    dialog.getByText("移动直连：群组列表 + 套餐余量 + 本月用量 + 成员数"),
  ).toBeVisible();
  await dialog.getByRole("button", { name: "开始同步", exact: true }).click();
  await expect(
    dialog.getByText("获取 1 个流量池，新增 1 个，更新 0 个。"),
  ).toBeVisible();
  expect(posts[0]!.path).toContain("/accounts/20/sync-jobs");
});
