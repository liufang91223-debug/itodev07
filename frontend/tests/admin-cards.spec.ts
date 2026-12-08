import { test, expect, type Page } from "@playwright/test";
const titles =
  "ICCID,手机号码,IMSI,运营商,靓号,运营商产品,运营商SIM卡状态,运营商状态变更时间,运营商开卡时间,运营商激活时间,管理停机,测试期,沉默期,APN 信息,归属群组,管理单位,PCCcode,供应商,网络状态,关停处置,复通处置,已用数据,客户名称,当前持有单位,业务套餐,客户SIM卡状态,客户开通时间,客户卡激活时间,客户测试期,客户沉默期,客户联网状态,共享类型,客户流量池,套餐流量,本月已用流量,客户周期结束时间,剩余周期,机卡分离状态,开关机状态".split(
    ",",
  );
const keys =
  "iccid,msisdn,imsi,operator,pretty_number,g2_package,g2_status,g2_status_changed_at,open_card_date,g2_activate,g2_frozen,test_period,silence_period,g2_apn,g2_group,group_unit_name,pcc_code,supplier,g2_comm_status,g2_disconnect_state,g2_reconnect_state,g2_flow,customer_name,current_holder_name,g3_package,g3_status,g3_open,g3_activate,g3_test,g3_silence,g3_online,g3_sharing,g3_pool,g3_pkg_cap,g3_flow,g3_expire,g3_remaining,card_separate,power_status".split(
    ",",
  );
const iccid = "89860893162690510000";
async function fixture(page: Page, rowCount = 1) {
  const calls: { path: string; method: string; body: any; url: URL }[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem("iot_token", "admin-card-fixture");
    sessionStorage.setItem("iot_area", "admin");
  });
  await page.route("**/api/v1/**", async (route) => {
    const r = route.request(),
      url = new URL(r.url()),
      path = url.pathname.replace("/api/v1/admin", "");
    let body: any = null;
    try {
      body = r.postDataJSON();
    } catch {}
    calls.push({ path, method: r.method(), body, url });
    let data: any = [];
    if (path === "/auth/me")
      data = { user: { role_code: "SUPER_ADMIN" }, permissions: {} };
    else if (path === "/cards/disconnect-manual/summary")
      data = {
        reminders: [
          {
            key: "disconnect",
            title: "2 张卡关停待人工确认",
            desc: "请核对实际处理结果",
            target_route: "/admin/cards?disconnect_state=pending",
          },
          {
            key: "reconnect",
            title: "1 张卡复通待人工处理",
            desc: "请核对实际处理结果",
            target_route: "/admin/cards?reconnect_state=pending",
          },
          {
            key: "carrier_status_missing",
            title: "1 张卡缺少运营商状态",
            target_route: "/admin/cards?carrier_status_missing=1",
          },
          {
            key: "pre_cancelled_matured",
            title: "1 张卡预销户已满三个月",
            desc: "请核对卡片并决定是否销户",
            target_route: "/admin/cards?pre_cancelled_matured=1",
          },
        ],
      };
    else if (path === "/cards/column-meta")
      data = keys.map((key, i) => ({
        key,
        title: titles[i],
        group: i < 4 ? "g1" : i < 22 ? "g2" : "g3",
        type: [
          "test_period",
          "silence_period",
          "g3_test",
          "g3_silence",
        ].includes(key)
          ? "months"
          : key === "g3_flow"
            ? "traffic"
            : "text",
        source: "来源 " + key,
      }));
    else if (path === "/cards/options")
      data = {
        suppliers: [{ id: 8, name: "测试供应商" }],
        statuses: { active: "已激活", pending: "待激活" },
        carrier_statuses: ["已激活", "待激活"],
      };
    else if (path === "/list-preferences") data = { columns: [] };
    else if (path === "/cards/actions/catalog")
      data = {
        customer_activate: "客户卡激活",
        disconnect_confirm: "确认关停（人工）",
        network_stop: "网络关停",
        network_resume: "网络复通",
        keep: "停机保号",
        cancel: "销户卡片",
      };
    else if (path === "/cards" && r.method() === "GET") {
      await route.fulfill({
        json: {
          code: 0,
          items: Array.from({ length: rowCount }, (_, index) => ({
              id: index + 1,
              iccid: index ? `${iccid}${index}` : iccid,
              msisdn: "1064823456789",
              imsi: "460130478058669",
              g2_package: "运营商30M",
              g3_package: "客户30M",
              g2_frozen: "未核查",
              g3_flow: 0,
              g3_test: 0,
              g3_pool: "客户池",
            })),
          total: rowCount,
        },
      });
      return;
    } else if (path === "/cards/export") {
      await route.fulfill({
        contentType:
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        body: Buffer.from("fixture"),
      });
      return;
    } else if (path.startsWith("/cards/import/"))
      data = {
        total: 2,
        matched: 1,
        success: body?.commit ? 1 : 0,
        invalid: [{ row: 2, identifier: "bad", reason: "号码格式不正确" }],
        duplicates: [],
        warnings: [],
        preview: [{ identifier: iccid, value: "888" }],
        committed: body?.commit,
      };
    else if (path === "/cards/refresh")
      data = {
        total: 1,
        jobs: [{ id: 99, account_id: 8, query: "apn", count: 1 }],
        skipped: [],
      };
    else if (path === "/cards/refresh-jobs/99")
      data = {
        id: 99,
        state: "completed",
        counts: [{ state: "succeeded", count: 1 }],
        items: [],
      };
    else if (path === "/cards/actions" && r.method() === "POST")
      data = { id: 77 };
    else if (path === "/cards/actions/77")
      data = {
        id: 77,
        counts: [{ state: "failed", count: 1 }],
        items: [{ iccid, state: "failed", message: "运营商拒绝，未自动重发" }],
      };
    await route.fulfill({ json: { code: 0, data } });
  });
  await page.goto("/admin/cards");
  await expect(page.locator(".card-table tbody tr")).toHaveCount(rowCount);
  return calls;
}
test("管理端卡号列表勾选高亮包含固定列", async ({ page }) => {
  await fixture(page, 2);
  const rows = page.locator(".card-table tbody tr");
  await rows.first().locator("input.row-selection").check();
  const colors = await rows.first().locator("td").evaluateAll(cells => cells.map(cell => getComputedStyle(cell).backgroundColor));
  expect(colors.every(color => color === "rgb(220, 238, 255)")).toBe(true);
  await page.getByLabel("全选本页").check();
  await expect.poll(() => rows.nth(1).locator("td").first().evaluate(cell => getComputedStyle(cell).backgroundColor)).toBe("rgb(220, 238, 255)");
  await page.getByLabel("全选本页").uncheck();
  await expect.poll(() => rows.first().locator("td").first().evaluate(cell => getComputedStyle(cell).backgroundColor)).not.toBe("rgb(220, 238, 255)");
});
test("管理端卡号列表默认紧凑显示 20 条，操作收纳在工具栏", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await fixture(page, 20);
  const heading = page.locator(".page-heading");
  await expect(heading.getByText("更多操作", { exact: true })).toBeVisible();
  await expect(heading.getByRole("button", { name: "列设置" })).toBeVisible();
  await expect(heading.getByRole("button", { name: "导出", exact: true })).toBeVisible();
  await expect(heading.getByLabel("批量操作")).toBeVisible();
  await expect(page.getByRole("button", { name: "更多查询 ▼" })).toHaveAttribute("aria-expanded", "false");
  await expect(page.getByRole("button", { name: "导入靓号" })).toBeHidden();
  const layout = await page.locator(".card-table tbody tr").evaluateAll(rows => ({
    firstHeight: rows[0]!.getBoundingClientRect().height,
    lastBottom: rows.at(-1)!.getBoundingClientRect().bottom,
    viewportHeight: window.innerHeight,
  }));
  expect(layout.firstHeight).toBeLessThanOrEqual(30);
  expect(layout.lastBottom).toBeLessThanOrEqual(layout.viewportHeight);
});
test("卡号列表使用统一分页栏并支持翻页和调整每页条数", async ({ page }) => {
  const calls = await fixture(page, 21);
  const pagination = page.locator(".pagination");
  await expect(pagination).toContainText("共 21 条记录");
  await expect(pagination.locator(".page-number")).toHaveText("1 / 2");
  await expect(pagination.getByRole("button", { name: "上一页" })).toBeDisabled();
  await pagination.getByRole("button", { name: "下一页" }).click();
  await expect(pagination.locator(".page-number")).toHaveText("2 / 2");
  await expect.poll(() => calls.filter(c => c.path === "/cards").at(-1)?.url.searchParams.get("page")).toBe("2");
  await pagination.getByLabel("每页条数").selectOption("50");
  await expect(pagination.locator(".page-number")).toHaveText("1 / 1");
  await expect.poll(() => calls.filter(c => c.path === "/cards").at(-1)?.url.searchParams.get("size")).toBe("50");
});
test("管理端39列顺序、客户零值、筛选、列设置和导出范围一致", async ({
  page,
}) => {
  const calls = await fixture(page);
  expect(
    (await page.locator(".card-table th").allTextContents()).slice(1),
  ).toEqual(titles);
  await expect(page.locator(".card-table tbody")).toContainText("0 MB");
  await expect(page.locator(".card-table tbody")).toContainText("0个月");
  await expect(page.getByLabel("操作", { exact: true })).toBeDisabled();
  await page.getByLabel("ICCID", { exact: true }).fill("898608");
  await page.getByLabel("靓号（模糊）", { exact: true }).fill("888");
  await page.getByLabel("供应商", { exact: true }).selectOption("8");
  await page.getByRole("button", { name: "更多查询 ▼", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "更多查询" });
  await dialog.getByLabel("客户名称", { exact: true }).fill("客户A");
  await dialog.getByLabel("运营商SIM卡状态", { exact: true }).selectOption("已激活");
  await dialog.getByRole("button", { name: "查询", exact: true }).click();
  await expect
    .poll(() =>
      calls
        .filter((c) => c.path === "/cards")
        .at(-1)
        ?.url.searchParams.get("customer_name"),
    )
    .toBe("客户A");
  const downloading = page.waitForEvent("download");
  await page.getByRole("button", { name: "导出", exact: true }).click();
  await downloading;
  const exp = calls.find((c) => c.path === "/cards/export")!;
  expect(exp.body.filters).toMatchObject({
    iccid: "898608",
    pretty_number: "888",
    supplier_id: 8,
    customer_name: "客户A",
    carrier_status: "已激活",
  });
  expect(exp.body.columns).toHaveLength(39);
  await page.getByRole("button", { name: "列设置", exact: true }).click();
  const settings = page.getByRole("dialog", { name: "列设置", exact: true });
  for (const title of titles.slice(1)) {
    await settings.getByRole("switch", { name: `显示列 ${title}`, exact: true }).uncheck();
  }
  await settings.getByRole("button", { name: "保存", exact: true }).click();
  await expect(page.locator(".card-table th")).toHaveCount(2);
  const layout = calls.find(c => c.path === "/list-preferences" && c.method === "PUT")!;
  expect(layout.url.searchParams.get("list_key")).toBe("/admin/cards|Cards-main");
  expect(layout.body.columns.filter((c: any) => c.visible)).toEqual([{ key: "key:iccid", visible: true }]);
  const visibleDownload = page.waitForEvent("download");
  await page.getByRole("button", { name: "导出", exact: true }).click();
  await visibleDownload;
  expect(calls.filter(c => c.path === "/cards/export").at(-1)?.body.columns).toEqual(keys);
  await page.getByRole("button", { name: "重置", exact: true }).click();
  await expect
    .poll(() =>
      calls
        .filter((c) => c.path === "/cards")
        .at(-1)
        ?.url.searchParams.has("customer_name"),
    )
    .toBe(false);
});
test("导入必须预览，选中刷新和运营商操作提交真实范围并展示失败", async ({
  page,
}) => {
  const calls = await fixture(page);
  await page.getByText("更多操作", { exact: true }).click();
  await page.getByRole("button", { name: "导入靓号", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "确认导入有效行" }),
  ).toBeDisabled();
  await page
    .getByLabel("粘贴数据", { exact: true })
    .fill(iccid + ",888\nbad,999");
  await page.getByRole("button", { name: "检查并预览" }).click();
  await expect(page.getByRole("dialog")).toContainText("号码格式不正确");
  expect(
    calls.filter((c) => c.path.startsWith("/cards/import/")).at(-1)?.body
      .commit,
  ).toBe(false);
  await page.getByRole("button", { name: "确认导入有效行" }).click();
  await expect(page.getByRole("dialog")).toContainText("成功 1 张");
  await page.getByRole("button", { name: "关闭弹窗" }).click();
  await page.getByLabel("选择 " + iccid, { exact: true }).check();
  await page.getByText("更多操作", { exact: true }).click();
  await page.getByRole("button", { name: "刷新APN信息", exact: true }).click();
  await page.getByRole("button", { name: "确认开始刷新" }).click();
  await expect(page.getByRole("dialog")).toContainText("已创建 1 个任务");
  expect(calls.find((c) => c.path === "/cards/refresh")?.body).toMatchObject({
    mode: "apn",
    iccids: [iccid],
  });
  await page.getByRole("button", { name: "关闭弹窗" }).click();
  await page.getByLabel("选择 " + iccid, { exact: true }).check();
  await page.getByLabel("操作", { exact: true }).selectOption("network_stop");
  await expect(
    page.getByRole("button", { name: "确认提交", exact: true }),
  ).toBeDisabled();
  await page.getByLabel("APN / 电信APN模块ID", { exact: true }).fill("cmiot");
  await page.getByRole("checkbox", { name: /我已核对/ }).check();
  await page.getByRole("button", { name: "确认提交", exact: true }).click();
  await expect(page.getByRole("dialog")).toContainText(
    "运营商拒绝，未自动重发",
  );
  expect(
    calls.find((c) => c.path === "/cards/actions" && c.method === "POST")?.body,
  ).toMatchObject({
    action: "network_stop",
    identifiers: [iccid],
    apn: "cmiot",
    confirmed: true,
  });
});
test("手机宽度页面不横向溢出，表格可独立滚动", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await fixture(page);
  await page.waitForTimeout(300);
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  expect(
    await page
      .locator(".card-table")
      .evaluate((e) => e.scrollWidth > e.clientWidth),
  ).toBe(true);
});

test("人工处置提醒在同页切换时应用实际筛选", async ({ page }) => {
  const calls = await fixture(page);
  await page.getByRole("button", { name: "人工处置提醒" }).click();
  await page.getByText("2 张卡关停待人工确认").click();
  await expect
    .poll(() =>
      calls
        .filter((c) => c.path === "/cards")
        .at(-1)
        ?.url.searchParams.get("disconnect_state"),
    )
    .toBe("pending");
  await page.getByRole("button", { name: "更多查询 ▼" }).click();
  await expect(
    page
      .getByRole("dialog", { name: "更多查询" }).locator("label")
      .filter({ hasText: "关停处置" })
      .locator("select"),
  ).toHaveValue("pending");
  await page.getByRole("dialog", { name: "更多查询" }).getByRole("button", { name: "关闭弹窗" }).click();
  await page.getByRole("button", { name: "人工处置提醒" }).click();
  await page.getByText("1 张卡复通待人工处理").click();
  await expect
    .poll(() =>
      calls
        .filter((c) => c.path === "/cards")
        .at(-1)
        ?.url.searchParams.get("reconnect_state"),
    )
    .toBe("pending");
  expect(
    calls
      .filter((c) => c.path === "/cards")
      .at(-1)
      ?.url.searchParams.has("disconnect_state"),
  ).toBe(false);
  await page.getByRole("button", { name: "更多查询 ▼" }).click();
  await expect(
    page
      .getByRole("dialog", { name: "更多查询" }).locator("label")
      .filter({ hasText: "复通处置" })
      .locator("select"),
  ).toHaveValue("pending");
  await page.getByRole("dialog", { name: "更多查询" }).getByRole("button", { name: "关闭弹窗" }).click();
  await page.getByRole("button", { name: "人工处置提醒" }).click();
  await page.getByText("1 张卡预销户已满三个月").click();
  await expect
    .poll(() => calls.filter((c) => c.path === "/cards").at(-1)?.url.searchParams.get("pre_cancelled_matured"))
    .toBe("1");
  await page.getByRole("button", { name: "更多查询 ▼" }).click();
  await expect(page.getByRole("dialog", { name: "更多查询" }).getByLabel("预销户满期")).toHaveValue("1");
  await page.getByRole("dialog", { name: "更多查询" }).getByRole("button", { name: "关闭弹窗" }).click();
  await page.getByRole("button", { name: "人工处置提醒" }).click();
  await page.getByText("1 张卡缺少运营商状态").click();
  await expect.poll(() => calls.filter((c) => c.path === "/cards").at(-1)?.url.searchParams.get("carrier_status_missing")).toBe("1");
  await expect.poll(() => calls.filter((c) => c.path === "/cards").at(-1)?.url.searchParams.has("pre_cancelled_matured")).toBe(false);

});

test("销卡申请经确认后办结，站内信可标为已读", async ({ page }) => {
  await fixture(page);
  let approved = false;
  let read = false;
  await page.route("**/api/v1/admin/cards/followup/**", async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path.endsWith("/requests/17/approve") && request.method() === "POST")
      approved = true;
    if (path.endsWith("/notifications/19/read") && request.method() === "POST")
      read = true;
    const items = path.endsWith("/requests") && !approved
      ? [{ id: 17, iccid, precancel_started_at: "2026-09-01T10:00:00" }]
      : path.endsWith("/notifications")
        ? [{ id: 19, content: "连续 5 轮查不到运营商状态", notify_type: "carrier_status_missing", read_by_me: read }]
        : [];
    await route.fulfill({ json: { code: 0, data: { items, total: items.length } } });
  });
  await page.goto("/admin/card-followup");
  await page.getByRole("button", { name: "办结销户" }).click();
  expect(approved).toBe(false);
  await page.getByRole("group", { name: "确认处理销卡申请" })
    .getByRole("button", { name: "确认", exact: true }).click();
  await expect(page.getByText("暂无销卡申请")).toBeVisible();
  expect(approved).toBe(true);
  await page.getByRole("button", { name: "卡状态站内信" }).click();
  await expect(page.getByText("连续 5 轮查不到运营商状态")).toBeVisible();
  await page.getByRole("button", { name: "标为已读" }).click();
  await expect(page.getByText("已读", { exact: true })).toBeVisible();
  expect(read).toBe(true);
});
