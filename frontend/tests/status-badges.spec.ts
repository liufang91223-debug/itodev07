import { test, expect, type Page } from "@playwright/test";

const cards = [
  { id: 1, iccid: "89860000000000000001", status: "active" },
  { id: 2, iccid: "89860000000000000002", status: "pending" },
  { id: 3, iccid: "89860000000000000003", status: "paused" },
  { id: 4, iccid: "89860000000000000004", status: "运营商自定义状态" },
  { id: 5, iccid: "89860000000000000005", status: null },
  { id: 6, iccid: "89860000000000000006", status: "停机保号" },
  { id: 7, iccid: "89860000000000000007", status: "沉默期" },
  { id: 8, iccid: "89860000000000000008", status: "可测试" },
];
const account = { id: 1, name: "测试移动账户", status: 1, api_enabled: 1 };
const jobs = ["queued", "running", "partial", "failed", "succeeded"].map(
  (state, i) => ({
    id: i + 1,
    state,
    mode: "info",
    total_count: 1,
    processed_count: 0,
  }),
);

async function mockApi(page: Page, area: "admin" | "client") {
  await page.addInitScript((area) => {
    sessionStorage.setItem("iot_token", "status-fixture-token");
    sessionStorage.setItem("iot_area", area);
  }, area);
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname.replace(
      `/api/v1/${area}`,
      "",
    );
    let data: unknown = [];
    let items: unknown[] | undefined;
    if (path === "/auth/me")
      data = {
        user: { role_code: "SUPER_ADMIN", agent_level: 1, name: "测试用户" },
        permissions: {},
      };
    else if (path === "/cards/column-meta")
      data = [
        {
          key: "iccid",
          title: "ICCID",
          group: "g1",
          type: "text",
          source: "cards.iccid",
        },
        {
          key: "g2_status",
          title: "运营商SIM卡状态",
          group: "g2",
          type: "text",
          source: "cards.carrier_card_status",
        },
        {
          key: "g3_status",
          title: "客户SIM卡状态",
          group: "g3",
          type: "text",
          source: "cards.status",
        },
      ];
    else if (path === "/cards")
      items = cards.map((c) => ({ ...c, g2_status: c.status, g3_status: c.status }));
    else if (path === "/cards/1") data = { ...cards[0], online_status: "正常" };
    else if (path === "/business-persons")
      items = [
        { id: 1, name: "商务甲", status: 1 },
        { id: 2, name: "商务乙", status: 0 },
      ];
    else if (path === "/base-carrier-products")
      items = [
        { id: 1, name: "有效套餐", status: 1 },
        { id: 2, name: "无效套餐", status: 0 },
      ];
    else if (path === "/monthly-bills")
      items = [{ id: 1, bill_status: "已出", payment_status: "待支付" }];
    else if (path === "/cmcc/accounts") data = [];
    else if (path === "/carrier-accounts") items = [account];
    else if (path.endsWith("/queries/modes")) data = ["info"];
    else if (path.endsWith("/queries/jobs")) data = jobs;
    else if (path.endsWith("/queries/jobs/3"))
      data = {
        ...jobs[2],
        items: [
          {
            id: 1,
            iccid: cards[0]!.iccid,
            state: "partial",
            attempts: 1,
            reading_json: {},
            errors_json: {},
          },
        ],
      };
    else if (path.endsWith("/sim-cards"))
      items = [
        {
          id: 1,
          iccid: cards[0]!.iccid,
          status: "已出库",
          card_status: "active",
          carrier_status: "停机",
        },
      ];
    else if (path.endsWith("/products"))
      items = [{ id: 1, name: "账户套餐", status: 0 }];
    await route.fulfill({
      json: items ? { code: 0, items, total: items.length } : { code: 0, data },
    });
  });
}

for (const area of ["admin", "client"] as const) {
  test(`${area} 列表和详情使用状态标签，保留状态文字和未知值`, async ({
    page,
  }) => {
    await mockApi(page, area);
    await page.goto(`/${area}/cards`);
    const table = page.locator(
      area === "admin" ? ".card-table table" : ".data-panel table",
    );
    await expect(
      table.getByRole("columnheader", {
        name: area === "client" ? "SIM卡状态" : "客户SIM卡状态",
        exact: true,
      }),
    ).toBeVisible();
    const statusIndex = (
      await table.locator("thead th").allTextContents()
    ).findIndex(
      (label) =>
        label.trim() === (area === "client" ? "SIM卡状态" : "客户SIM卡状态"),
    );
    const tags = table.locator(
      `tbody tr td:nth-child(${statusIndex + 1}) .status-badge`,
    );
    await expect(tags).toHaveText([
      "在用",
      "待处理",
      "停机",
      "运营商自定义状态",
      "—",
      "停机保号",
      "沉默期",
      "可测试",
    ]);
    for (const [i, tone] of (
      ["positive", "warning", "negative", "positive", "neutral", "negative", "warning", "positive"] as const
    ).entries()) {
      await expect(tags.nth(i)).toHaveClass(new RegExp(tone));
      const background = {
        positive: "rgb(239, 248, 235)",
        warning: "rgb(253, 246, 233)",
        negative: "rgb(253, 240, 240)",
        neutral: "rgb(242, 243, 245)",
      }[tone];
      await expect(tags.nth(i)).toHaveCSS("background-color", background);
      if (area === "admin") {
        await expect(table.locator("tbody tr").nth(i).locator(".status-badge").first())
          .toHaveCSS("background-color", background);
      }
      await expect(tags.nth(i)).toHaveCSS("font-weight", "400");
    }
    await table
      .getByRole("button", { name: cards[0]!.iccid, exact: true })
      .click();
    const dialog =
      area === "admin"
        ? page.getByRole("dialog")
        : page.locator(".client-card-detail");
    await expect(
      area === "admin"
        ? dialog.locator('dt:has-text("客户SIM卡状态") + dd .status-badge')
        : dialog.locator(".detail-hero .status-badge").first(),
    ).toHaveText("在用");
    await dialog
      .getByRole("button", {
        name: area === "admin" ? "关闭弹窗" : "返回卡片列表",
      })
      .click();
    await page.screenshot({
      path: `test-artifacts/status-${area}.png`,
      fullPage: true,
    });
    await page.goto(`/${area}/monthly-bills`);
    await expect(page.locator(".data-panel .status-badge")).toHaveText([
      "已出",
      "待支付",
    ]);
    if (area === "admin") {
      for (const [path, expected] of [
        ["base-carrier-products", ["有效", "无效"]],
        ["business-persons", ["在职", "离职"]],
      ] as const) {
        await page.goto(`/admin/${path}`);
        await expect(page.locator(".data-panel .status-badge")).toHaveText([
          ...expected,
        ]);
        await expect(
          page.locator(".data-panel .status-badge").first(),
        ).toHaveClass(/positive/);
        await expect(
          page.locator(".data-panel .status-badge").last(),
        ).toHaveClass(/negative/);
      }
    }
  });
}

test("账户套餐、卡片和后台任务的自定义表格与详情统一显示状态标签", async ({
  page,
}) => {
  await mockApi(page, "admin");
  await page.goto("/admin/carrier-accounts");
  await page
    .getByRole("button", { name: "账户套餐、卡片与历史", exact: true })
    .click();
  const products = page.getByRole("dialog");
  await expect(products.locator(".status-badge")).toHaveText("无效");
  await products.getByRole("button", { name: "账户卡片", exact: true }).click();
  await expect(products.locator(".status-badge")).toHaveText([
    "已出库",
    "已激活",
    "停机",
  ]);
  await expect(products.locator(".status-badge").nth(1)).toHaveClass(
    /positive/,
  );
  await expect(products.locator(".status-badge").nth(2)).toHaveClass(
    /negative/,
  );
  await products.getByRole("button", { name: "关闭弹窗" }).click();
  await page
    .getByRole("button", { name: "接口调试与任务", exact: true })
    .click();
  const tasks = page.getByRole("dialog");
  const tags = tasks.locator("table .status-badge");
  await expect(tags).toHaveText([
    "排队中",
    "执行中",
    "部分失败",
    "失败",
    "已完成",
  ]);
  for (const [i, tone] of [
    "warning",
    "info",
    "warning",
    "negative",
    "positive",
  ].entries())
    await expect(tags.nth(i)).toHaveClass(new RegExp(tone));
  await tasks
    .getByRole("button", { name: "查看结果", exact: true })
    .nth(2)
    .click();
  await expect(
    tasks.locator("section[aria-label='任务结果'] .status-badge"),
  ).toHaveText(["部分失败", "部分失败"]);
});
