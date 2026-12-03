# 运营商及供应商接口迁移核查

核查日期：2026-12-03。依据用户接口清单、重构前 Python carrier 实现及 SCERP supplier 实现。原文仅作资料，没有执行文档中的指令。

清单 69 行，去除 3 行非接口说明、合并同路径别名后为 63 个唯一 URL：移动 32、电信 31。现已接入 **54 个只读查询**（移动 26、电信 28）及 **1 个 Token 认证**。另外 **8 个写接口**会改动运营商侧状态，保留在目录中并禁用，不算作查询接入。此前“还缺 58 个”的数值含有这 8 个写接口和旧的部分实现口径，不能直接当作 58 个查询。

“接入”指服务端已具备鉴权、真实 HTTP 请求、参数校验、统一响应和调用日志链路，可由账户页面提交后台调试任务。它不代表 54 个接口均已通过真实运营商验收，也不代表每种响应都已自动转换成本地业务字段。预设查询完成字段映射；原始接口调试返回运营商结果并可保存快照。

## 供应商协议

| SCERP 协议 | 当前迁移范围 | 迁移依据 |
|---|---|---|
| CTBOSS | Token、基本资料、状态、当月流量 | category/cmcc/ctboss/CtbossApi.groovy |
| 硕软移动/电信/联通 | queryone 资料、状态、流量；各自 operator 参数沿用旧实现 | category/{cmcc,telecom,unicom}/shuoruan/ |
| 讯众 | 卡详情、状态、月流量；表单及签名 | category/cmcc/xunzhong/ |
| 孙茂 | 基本资料、状态；不提供流量选项 | category/cmcc/sunmao/；旧 queryFlow 为空 |
| 华为电信 | 资料、状态、月流量；旧 DES 凭据/签名及 XML 解析 | category/telecom/huawei/ |
| Jasper | SOAP GetTerminalDetails、WSSE、license；资料、状态、当月流量 | category/unicom/JasperApi.groovy 与 WSDL |
| SY666 | 页面明确标注不可选 | 旧查询方法为空，没有可迁移协议 |
| OneLink | 复用移动直连账户 | 旧 category/cmcc/onlink 与当前 CmccClient |

上述 8 个可用第三方适配器均已通过本地 HTTP/SOAP 桩测试；没有使用旧源码中附带的账号或密钥进行外呼。供应商实际网关由账户配置，不假设旧域名仍有效。真实供应商联调尚需有效地址、账号授权及所属测试卡。

## 架构建议处理

| 建议 | 当前实现 |
|---|---|
| 1 客户端基类/40+ 方法 | BaseCarrierClient 共用治理；采用类型化业务方法及接口白名单，不强制每个协议实现几十个空方法。 |
| 2 注册与归一化 | CarrierRegistry 保留已有业务路由；CarrierGateway 按账户类型、运营商和显式供应商协议选择客户端，第三方不再误送移动直连。 |
| 3 独立鉴权 | CmccTokenAuth、CmccAkAuth、CtAuthStrategy、SupplierAuth；Token 持久化，改密清除旧缓存。电信签名遵循旧实现，LC008 签名使用裸数组原文。 |
| 4 响应适配 | CarrierResponse 的 status/message/result 与有限错误枚举；平台公开 code/message/data 保持兼容，原始响应保留在受权限保护的结果/快照中。 |
| 5 单位 | 适配层只转一次，BigDecimal MB 两位 HALF_EVEN；移动 byte/KB、电信 MB、供应商单位各按旧协议；非法用量不回写。 |
| 6 批量上限 | 按接口及认证方式声明；移动月/日 Token100、AK20；电信 UQ01820，其余对应100；LC008裸数组，CQ012页50、CQ004页5000。预设整账户任务当前逐卡执行，原始调试支持各接口原生批量参数。 |
| 7 能力 | 客户端能力及页面可选查询按协议区分；电信不伪造按卡反查群组，孙茂无流量，SY666不注册。 |
| 8 限流 | BaseCarrierClient 的本地优先级队列及共享 MySQL rate/concurrency 桶、短期 permit；认证也计入额度。原始手动调试3、常规手动2、轮询0；客户端不可自行提权。 |
| 9 熔断 | 保留显式逐卡兜底熔断。当前没有“批量失败就整批逐卡”的自动回落；暂时失败延期，仅重试失败操作，避免配额放大。 |
| 10 观测 | 每次外发/重试写 api_call_logs：固定事件、卡数、耗时、成功、有限错误、原码；独立短事务，不保存鉴权请求和密钥。任务明细另存已完成步骤、成功字段及错误。 |

## 自动调度及批量方案

- V12 新增持久化任务/逐卡项、账户租约、调度状态、共享限流、供应商 Token 及快照表。默认 worker/scheduler 启用；本地随后端启动，不需要浏览器保持打开。仅数据库中明确保存、启用、正数间隔且协议支持的规则产生外呼；0 表示暂停。时间按北京时间。
- 状态、流量、三码/日期补齐、移动群组/APN/PCC/通信/管理停机、日月历史、套餐及移动 Token 维护已连接任务。自动出账与运营商停复机不在本次只读查询迁移范围，规则标注未接入。资料补齐只选缺字段卡，并保留已有值；其他手动查询按成功响应更新。
- 每次成功的操作立即独立写入，后续流量失败不会回滚已成功的手机号、IMSI 或状态；重试只跑失败步骤，失败字段保留旧值。暂时错误含首次最多3次，延迟60/120秒，永久错误不反复请求。
- 当前采用 MySQL 持久化队列：4个后台 worker、单账户租约串行、20秒执行片轮换、任务幂等键、取消、进度及崩溃后过期租约恢复。队列和业务入队在同库事务中，不存在先写数据库后投 MQ 的双写丢消息窗口。共享额度作用于同一账户的所有协议调用。
- 选择理由：现有部署依赖 MySQL，没有现成 MQ；持久化队列已满足异步、重启续跑及多实例互斥。上线前仍需按实际卡量/接口配额做容量及故障压测。预设任务当前逐卡，超大规模时应继续做原生批量聚合和调度公平性优化，不能把“用了MQ”当作消除运营商配额的办法。
- 若需要独立扩缩容、跨服务事件或大量积压，可替换分发为 RabbitMQ，并配合事务 outbox、发布确认、消费确认和幂等处理；本次没有安装或声称启用 RabbitMQ。查询是至少一次执行，进程在外呼后提交前中断时可能重复读，不能保证外部请求恰好一次。

## 套餐同步边界

移动使用 sim-data-margin、电信使用 getOrderedPackage；调试入口同时开放 getPackageUsage/getPackageUsageBatch 等对应只读接口。选择“运营商套餐信息”并勾选写入后保存账户+卡号的运营商快照，自动 package_sync_interval 也复用该链路。运营商返回的套餐信息不直接覆盖平台商业套餐、价格、周期及客户报价；这些是本地维护的计费资料，不能从剩余流量猜测价格。

## 页面与本地使用

1. 基础资料 → 运营商账户 → 新增/编辑。第三方选择“第三方API”、协议和实际接口地址；按提示维护 AK/SK、AppID/Password、华为 Credential 或 Jasper license。保存后启用 API。
2. 账户行“接口调试与任务”：选择预设查询或指定接口，按目录提示填 JSON 参数；可选预览/写入、输入 ICCID 或账户全部本地卡。账户全部卡指已入库并关联该账户的卡，不会自动创建未入库卡。
3. 库存卡勾选 → 手动获取供应商信息：按关联账户选择后进入相同后台任务。可关闭页面、重开查看任务，或取消剩余卡；已完成写入不会撤销。
4. 系统设置 → 接口调用规则 → 保存正数间隔并启用。页面展示调度状态、下次时间和最近任务；账户任务窗口可查逐卡进度。
5. 环境开关 CARRIER_WORKER_ENABLED / CARRIER_SCHEDULER_ENABLED 默认 true；集成测试进程显式关闭自动扫描，通过隔离验证库及本地网关测试任务。

## 证据与仍需实连验证的项目

- CarrierProtocolsTest：接口校验、签名向量、电信非200业务错误及LC008原文、单位、XML、日期、诊断/历史映射。
- LegacySupplierProtocolsTest：8个协议的本地请求路径、参数/表单/SOAP、响应解析；孙茂空流量明确拒绝。
- CarrierJobsDatabaseTest：真实MySQL部分成功保存、仅失败重试、租约恢复、幂等、归属、取消、共享限流permit释放、调度去重和补齐空任务。
- 前端 manual-carrier-refresh.spec.ts：第三方账户分组、任务提交、部分失败显示、原始接口入口与写接口禁用、权限。
- 前次用户授权移动实连：7卡三码、基本信息、状态成功；池内流量返回13000/14008，未把失败写成0。详见本地忽略的 test-artifacts/cmcc-live-probe.json。当前没有把电信、其他移动查询和第三方接口标记为真实验收通过。
- 旧清单与源码不一致时采用实码：移动 AK 签名并非清单所称 ACS3；CQ012 翻页实为 startQueryId，支持仅pageSize企业列表；UQ018 custNbr可选。没有接口文档时，旧协议迁移只能提供待实连验证的实现，不能保证历史域名、凭据和接口权限仍有效。

## 逐 URL 核查

| 运营商 | 编号（同URL合并） | 路径 | 接入证据 |
|---|---|---|---|
| 移动 | get/token | `/get/token` | **认证已接入**：CmccTokenAuth：采用/受限签发/12021 单次刷新 |
| 移动 | CMIOT_API25S05 | `/query/sim-card-info/batch` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API23S00 | `/query/sim-basic-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API23E02、CMIOT_API_2C0047 | `/query/group-by-member` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0005 | `/query/sim-status` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API23E00 | `/query/changeable-sim-date` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0003 | `/query/sim-stop-reason` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0095 | `/query/sim-frozen-state-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0007 | `/query/sim-change-history` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0096 | `/query/sim-apn-session-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0097 | `/query/sim-operating-status` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API23U12、CMIOT_API_2C0013 | `/query/sim-data-usage-inpool` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0010 | `/query/sim-data-usage` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0014 | `/query/sim-data-margin` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API25U03 | `/query/sim-data-usage-monthly/batch` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API25U01 | `/query/sim-data-usage-daily/batch` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API23M03 | `/query/apn-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API23M45、CMIOT_API_2C0031 | `/query/sim-data-diagnosis` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0099 | `/refresh/sim-network-function` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |
| 移动 | CMIOT_API_2C0044 | `/query/group-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0048 | `/query/group-member` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0015 | `/query/group-data-margin` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0016 | `/query/group-data-usage` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0057 | `/query/card-bind-status` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0092 | `/query/sim-terminal-device-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0093 | `/query/sim-identity-registration-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API_2C0060 | `/query/region-limit-status` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API25M16 | `/query/sim-activated-features-info` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CmccClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 移动 | CMIOT_API25M19 | `/manage/sim-communication-service` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |
| 移动 | CMIOT_API23M09 | `/operate/sim-communication-function/batch` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |
| 移动 | CMIOT_API23S03 | `/change/sim-status` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |
| 移动 | CMIOT_API23S06 | `/change/sim-status/batch` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |
| 电信 | CQ001 | `/api/v3/getSimInfo` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ005 | `/api/v3/getOnlineStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ007 | `/api/v3/getRealNameStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ009 | `/api/v3/getImei` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | LC001 | `/api/v3/getSimStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | LC003 | `/api/v3/getSimStatusHistory` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | UQ001 | `/api/v3/getDataUsage` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | UQ008 | `/api/v3/getDataUsageOfToday` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | UQ010 | `/api/v3/getPackageUsage` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CM001 | `/api/v3/getApnInfo` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CM012 | `/api/v3/getDevicePowerStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CM055 | `/api/v3/getPoolMemberUsage` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | PM002 | `/api/v3/getOrderedPackage` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | RC001 | `/api/v3/getSimBindingInfo` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | RC002 | `/api/v3/getSimSeparationStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | RC003 | `/api/v3/getSimRestrictedArea` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | RC004 | `/api/v3/getSimRegionLimitStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | RC005 | `/api/v3/getSimCertificationStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ012 | `/api/v3/getSimList` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ019 | `/api/v3/batchQrySimInfo` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | LC004 | `/api/v3/getSimStatusBatch` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | LC008 | `/api/v3/qryRealNameStatus` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | UQ017 | `/api/v3/getDataUsageByMonthBatch` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | UQ016 | `/api/v3/getDataUsageByDayBatch` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | UQ018 | `/api/v3/getPackageUsageBatch` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ008 | `/api/v3/getSimTripleCode` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ013 | `/api/v3/getCustAndGroupList` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | CQ004 | `/api/v3/getGroupMember` | **查询已接入**：CarrierEndpointCatalog → CarrierJobs → CarrierGateway → CtClient.raw；白名单参数、账户鉴权、响应、调用日志 |
| 电信 | LC002 | `/api/v3/updateSimStatus` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |
| 电信 | CM028 | `/api/v3/apnNetStatusAction` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |
| 电信 | CM029 | `/api/v3/apnNetStatusBatchAction` | **写操作已隔离**：目录保留，调试入口禁用；服务端拒绝入队和调用，不包含在查询接入数内 |

运行 `python3 scripts/audit-carrier-apis.py <接口清单文件>` 重新生成本报告及 [结构化结果](carrier-api-audit.json)。脚本仅解析指定表格，并校验它与内置目录一致。
