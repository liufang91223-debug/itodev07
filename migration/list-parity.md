# 管理端与客户端列表对照索引

本清单提取老项目源码中的列、控件和按钮，包含嵌套表；来源行号可复查。列名或路由匹配不代表功能已完成，联调状态另见 docs/list-parity.md。

## admin · 首页 · Dashboard
当前入口：dashboard；老源码：apps/admin/src/pages/Dashboard.tsx

列：订单号（id，L44）、客户（agentName，L45）、产品（productName，L46）、数量（quantity，L47）、金额（totalAmount，L48）、状态（status，L49）、时间（createdAt，L56）

页面控件：

页面按钮：查看全部（L175）、待审核订单（L180）、待审批充值（L192）、待审批续费（L203）、待审批加油包（L214）、待审批套餐变更（L225）、待确认关停（L238）、待处理复通（L251）

## admin · 供应商 · Suppliers
当前入口：suppliers；老源码：apps/admin/src/pages/Suppliers.tsx

列：供应商名称（name，L363）、供应商代码（code，L364）、签约主体（contracting_party_name，L365）、运营商账户数（account_count，L366）、创建时间（created_at，L367）、操作（action，L368）、运营商账户（name，L387）、运营商种类（carrier_type，L388）、卡号总数(不含销卡)（card_count，L389）、创建时间（created_at，L390）、操作（action，L391）

页面控件：供应商名称 / AgentID（L414）

页面按钮：编辑（L374）、删除（L377）、编辑（L397）、删除（L400）、新增供应商（L427）、新增运营商账户（L430）、刷新（L434）

## admin · 通用套餐(运营商) · BaseCarrierProducts
当前入口：base-carrier-products；老源码：apps/admin/src/pages/BaseCarrierProducts.tsx

列：通用套餐名称（name，L239）、标签（tags，L240）、共享属性（share_type，L241）、计费模式（billing_mode，L242）、计费规则（billing_rule，L243）、套餐容量(MB)（capacity，L244）、服务周期（service_cycle，L245）、有效性（status，L246）、关联卡数(不含销卡)（card_count，L256）、创建时间（created_at，L257）、操作（action，L258）

页面控件：套餐名称（L272）、共享属性（L282）、计费模式（L292）、计费规则（L302）、有效性（L312）

页面按钮：编辑（L261）、搜索（L323）、重置（L324）、新增（L333）、生效（L336）、失效（L337）、导出（L338）、刷新（L343）

## admin · 运营商流量池 · CarrierTrafficPools
当前入口：carrier-traffic-pools；老源码：apps/admin/src/pages/CarrierTrafficPools.tsx

列：供应商（supplier，L67）、运营商账户（carrier_account，L68）、流量池名称（pool_name，L69）、套餐容量(MB)（capacity，L70）、账面超卖比例（oversell_ratio，L71）、入池超卖比例（pool_oversell_ratio，L72）、运营商流量使用（operator_usage，L73）、运营商月化使用（operator_monthly_usage，L74）、扩容卡数（expansion_cards，L75）、客户流量使用（client_usage，L76）、客户月化使用（client_monthly_usage，L77）、使用率（usage_rate，L78）

页面控件：全部供应商（L92）、全部账户（L102）

页面按钮：重置（L110）、导出（L111）、刷新（L112）

## admin · 库存卡管理 · SimCardInventories
当前入口：sim-card-inventories；老源码：apps/admin/src/pages/SimCardInventories.tsx

列：ICCID（iccid，L860）、手机号码（msisdn，L862）、IMSI（imsi，L863）、供应商（supplier_name，L864）、运营商种类（carrier_type，L866）、运营商账户（carrier_account_name，L868）、VPDN分组ID（vpdn_group_id，L869）、计费模式（billing_mode，L870）、运营商套餐（carrier_product_name，L871）、APN参数（apn_params，L872）、运营商状态（carrier_status，L873）、卡片材质（card_material，L874）、卡片尺寸（card_size，L876）、超套停（overspeed_stop，L878）、入库时间（inbound_time，L880）、运营商测试期（test_period，L882）、运营商沉默期（silence_period，L884）、运营商激活时间（activation_time，L886）、数据更新时间（data_update_time，L888）

页面控件：ICCID / 手机号 / IMSI（L919）、全部状态（L929）、全部供应商（L945）、搜索批次号（L955）、{inboundTimeFilter ? [dayjs(inboundTimeFilter[0]), dayjs(inboundTimeFilter[1])] : null}（L964）、{['测试期起始', '测试期结束']}（L991）、{['沉默期起始', '沉默期结束']}（L1004）、{['激活时间起始', '激活时间结束']}（L1017）、运营商状态（L1030）

页面按钮：更多条件（L980）、入库（L1053）、批量输入（L1054）、数据更新（L1055）、删除SIM卡（L1056）、刷新（L1059）、导出（L1060）

## admin · 入库批次 · InventoryBatches
当前入口：sim-card-inventories；老源码：apps/admin/src/pages/InventoryBatches.tsx

列：批次号（batch_no，L108）、供应商（supplier_id，L110）、总数（total_count，L112）、成功数（success_count，L113）、失败数（fail_count，L114）、状态（status，L115）、入库人（operator，L117）、入库时间（created_at，L118）、操作（action，L120）、ICCID（iccid，L127）、手机号（msisdn，L128）、状态（status，L129）、入库时间（inbound_time，L131）

页面控件：批次号搜索（L139）、全部状态（L149）

页面按钮：刷新（L168）

## admin · 卡号列表 · SimCardList
当前入口：cards；老源码：apps/admin/src/pages/SimCardList.tsx

列：ICCID（iccid，L1754）、MSISDN（msisdn，L1755）、IMSI（imsi，L1756）、运营商（operator，L1757）、靓号（pretty_number，L1762）、运营商产品（g2_package，L1763）、运营商SIM卡状态（g2_status，L1764）、运营商状态变更时间（g2_status_changed_at，L1768）、管理停机（g2_frozen，L1776）、运营商开卡时间（open_card_date，L1801）、运营商激活时间（g2_activate，L1802）、测试期（test_period，L1803）、沉默期（silence_period，L1804）、APN 信息（g2_apn，L1805）、归属群组（g2_group，L1809）、关联单位（g2_group_unit，L1818）、PCCcode（pcc_code，L1824）、供应商（supplier，L1825）、网络状态（g2_comm_status，L1826）、关停处置（g2_disconnect_state，L1829）、复通处置（g2_reconnect_state，L1850）、已用数据（g2_flow，L1869）、客户名称（customer_name，L1874）、当前持有单位（current_holder_name，L1875）、业务套餐（g3_package，L1881）、客户SIM卡状态（g3_status，L1882）、客户开卡时间（g3_open，L1883）、客户卡激活时间（g3_activate，L1884）、客户测试期（g3_test，L1885）、客户沉默期（g3_silence，L1886）、客户联网状态（g3_online，L1887）、共享类型（g3_sharing，L1888）、客户流量池（g3_pool，L1889）、套餐流量（g3_pkg_cap，L1890）、客户已用数据（g3_flow，L1891）、套餐到期时间（g3_expire，L1892）、剩余周期（g3_remaining，L1893）、机卡分离状态（card_separate，L1897）、开关机状态（power_status，L1898）、运营商账户（account_name，L2666）、运营商（carrier_type，L2667）、待刷新(张)（card_count，L2668）、结构性不可查跳过（skipped_nocode，L2669）、保守估算（estimate_seconds，L2673）

页面控件：ICCID / MSISDN / IMSI（L1961）、靓号（模糊）（L1970）、客户SIM卡状态（L1979）、供应商（L1987）、客户名称（模糊）（L2007）、入库批次号（L2015）、{['入库起始', '入库结束']}（L2023）、运营商SIM卡状态（L2031）、关停处置（L2039）、复通处置（L2047）、管理停机（L2056）、{['运营商激活起始', '运营商激活结束']}（L2064）、{['客户激活起始', '客户激活结束']}（L2072）

页面按钮：查询（L1997）、重置（L1998）、更多条件（L1999）、刷新（L2094）、导入靓号（L2095）、导入开卡时间（L2096）、导入激活时间（L2097）、刷新卡号（L2098）、刷新运营商状态及开卡时间（L2099）、刷新归属群组（L2100）、刷新APN信息（L2101）、刷新PCCcode（L2102）、列设置（L2115）、导出（L2116）、操作（L2118）、批量操作（L2123）

## admin · 客户列表 · AgentList
当前入口：agents；老源码：apps/admin/src/pages/AgentList.tsx

列：草稿ID（id，L1194）、客户名称（name，L1201）、手机号（phone，L1207）、联系人（contact_person，L1208）、创建时间（created_at，L1209）、操作（action，L1210）、客户ID（id，L1228）、客户名称（name，L1235）、手机号（phone，L1244）、级别（agent_level，L1245）、上级代理（parent_name，L1257）、状态（status，L1264）、城市（city，L1280）、登录账号（login_account，L1286）、联系人（contact_person，L1292）、邮箱（email，L1298）、销售（sales_person，L1305）、签约主体（signing_entity，L1311）、财务ID（finance_id，L1317）、服务热线（service_hotline，L1323）、信用额度（credit_limit，L1329）、余额（balance，L1336）、VPDN分组（vpdn_group_count，L1343）、后付（postpaid_permission，L1350）、企客数（enterprise_count，L1364）、超套不断网（overage_exempt，L1371）、卡号数（card_count，L1379）、备注（remark，L1387）、创建时间（created_at，L1394）、操作（action，L1400）

页面控件：客户名称 / 手机号（L1475）、客户ID精确搜索（L1486）、状态筛选（L1501）、城市（L1538）、联系人（L1547）、邮箱（L1556）、销售（L1565）、签约主体（L1574）、登录账号（L1583）、后付权限（L1592）、代理级别（L1606）、{
                  dateRange
                    ? [dayjs(dateRange[0]), dayjs(dateRange[1])]
                    : null
                }（L1617）、上级客户ID（L1639）

页面按钮：编辑草稿（L1217）、删除草稿（L1220）、编辑（L1407）、删除（L1415）、客户端登录（L1419）、更多条件（L1514）、确认上级ID（L1650）、新增客户（L1712）、批量生效（L1727）、批量冻结（L1734）、批量删除（L1741）、导出（L1750）、刷新（L1760）

## admin · 通用套餐 · BaseProducts
当前入口：base-products；老源码：apps/admin/src/pages/BaseProducts.tsx

列：通用套餐ID（id，L624）、通用套餐名称（name，L631）、运营商种类（carrier_type，L644）、流量属性（traffic_property，L652）、用户业务模式（user_business_type，L660）、附加功能（additional_function，L668）、计费模式（billing_mode，L685）、计费规则（billing_rule，L693）、是否零售（is_allow_retail，L701）、套餐周期（service_cycle，L709）、套餐容量（package_capacity，L717）、语音（voice，L729）、标准价(元)（standard_price，L739）、底价(元)（floor_price，L747）、套餐有效性（status，L755）、关联客户数（customer_count，L765）、关联卡数（card_count，L777）、操作（action，L785）、周期数（cycles，L1344）、标准价(元)（distributor_price，L1345）、底价(元)（floor_price，L1346）、材质名称（card_type_name，L1382）、启用（is_enabled，L1383）、标准价(元)（distributor_price，L1384）、底价(元)（floor_price，L1385）、客户ID（agent_id，L1433）、客户名称（agent_name，L1434）、状态（status，L1435）、价格（price，L1436）、创建时间（created_at，L1437）

页面控件：套餐名称（L830）、全部运营商（L840）、全部（L854）、{searchEffective}（L867）、全部（L875）、{searchBilling}（L889）、{searchRule}（L897）

页面按钮：新增套餐（L910）、批量生效（L913）、批量失效（L915）、批量删除（L917）、刷新（L923）

## admin · 加油包管理 · TopUpProducts
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/TopUpProducts.tsx

列：ID（id，L110）、加油包名称（name，L111）、运营商（carrier_type，L112）、容量（capacity，L113）、适用范围（topup_scope，L114）、默认价(元)（price，L116）、状态（status，L117）、操作（action，L119）、客户ID（agent_id，L199）、客户名称（agent_name，L200）、专属价(元)（price，L201）、标准价(元)（standard_price，L203）

页面控件：

页面按钮：编辑（L122）、客户定价（L130）、分配（L131）、新建加油包（L143）

## admin · 订单管理 · AgentPurchaseOrders
当前入口：orders；老源码：apps/admin/src/pages/AgentPurchaseOrders.tsx

列：产品名称（product_name，L166）、运营商类型（carrier_type，L167）、计费方式（billing_mode，L168）、计费规则（billing_rule，L172）、流量（capacity，L176）、卡类型（card_type_desc，L177）、周期数（period_count，L178）、数量（quantity，L179）、单价（unit_price，L180）、卡单价（card_price，L181）、功能费（function_fee，L182）、套包费（package_fee，L183）、卡费（card_fee，L184）、功能费合计（function_fee_total，L185）、小计（subtotal，L186）、项目编号（project_no，L190）、备注（remarks，L191）、创建时间（created_at，L192）、操作（action，L686）、订单号（order_no，L881）、客户名称（agent_name，L887）、责任销售（sales_person_name，L888）、状态（status，L889）、总金额（total_amount，L895）、总数量（total_quantity，L898）、发货方式（delivery_method，L901）、快递信息（tracking_no，L902）、创建时间（created_at，L913）、操作（ship，L914）、批次编号（sub_no，L1417）、源（source，L1420）、套餐（product_name，L1427）、数量（quantity，L1430）、已划拨（allocated_count，L1433）、状态（project_status，L1436）、操作（action，L1442）、产品名称（product_name，L1495）、运营商类型（carrier_type，L1496）、周期数（period_count，L1497）、数量（quantity，L1498）、单价（unit_price，L1499）、小计（subtotal，L1500）、卡价格（card_price，L1501）、功能费（function_fee，L1502）、套包费（package_fee，L1503）、卡费（card_fee，L1504）、备注（remarks，L1505）

页面控件：{placeholder}（L148）、搜索客户名称/订单号/项目号/卡号(ICCID·手机号·IMSI)（L769）、状态（L780）、客户名称（L790）、收货方式（L799）、{dateRange ? [dayjs(dateRange[0]), dayjs(dateRange[1])] : null}（L809）、订单编号（L823）、快递单号（L832）、项目编号（L841）、责任销售（L850）

页面按钮：编辑（L692）、查询（L860）、重置（L861）、新增（L862）、刷新（L865）、初始化项目（L949）、无 效（L963）

## admin · 划拨批次记录 · AllocationRecords
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AllocationRecords.tsx

列：ICCID（iccid，L17）、状态（status，L18）、失败原因（fail_reason，L26）、时间（created_at，L27）

页面控件：划拨批次号（L179）、订单编号（L187）、项目编号（L207）、划拨人（L216）、{
                  dateRange
                    ? [dayjs(dateRange[0]), dayjs(dateRange[1])]
                    : null
                }（L225）、{size}（L372）

页面按钮：更多条件（L194）、导出（L254）、刷新（L255）、上一页（L383）、下一页（L389）

## admin · 卡号划拨记录 · CardTransfers
当前入口：card-transfers；老源码：apps/admin/src/pages/CardTransfers.tsx

列：卡号（iccid，L57）、操作类型（transfer_type，L59）、划出单位（from_agent_name，L61）、划入单位（to_agent_name，L63）、操作人（operator_name，L65）、次次级确认（deep_confirm，L67）、备注（remark，L69）、操作时间（created_at，L71）

页面控件：搜索卡号（L86）、操作类型（L95）

页面按钮：刷新（L81）

## admin · 到期管理 · ExpiryManagement
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/ExpiryManagement.tsx

列：客户名称（agent_name，L241）、套餐名称（base_product_name，L248）、到期数量（count，L255）、明细（detail，L266）

页面控件：筛选客户（全部客户）（L292）、筛选剩余月数（全部）（L302）

页面按钮：下载明细（L272）、确定（L315）、下载（L318）

## admin · 账户充值 · finance/AccountRecharge
当前入口：recharge-orders；老源码：apps/admin/src/pages/finance/AccountRecharge.tsx

列：订单时间（order_time，L93）、订单类型（order_type，L97）、客户名称（agent_name，L104）、订单号（order_no，L110）、订单金额（amount，L111）、账户余额（balance_after，L122）、记账备注（remark，L126）

页面控件：全部（L140）、搜索订单号/备注（L145）

页面按钮：搜索（L149）、重置（L150）、刷新（L152）

## admin · 客户套餐 · AgentDetail/AgentProducts
当前入口：agent-products；老源码：apps/admin/src/pages/AgentDetail/AgentProducts.tsx

列：套餐编号（id，L254）、套餐名称（product_name，L261）、通用套餐名称（base_product_name，L262）、运营商种类（carrier_type，L263）、流量属性（traffic_attribute，L264）、用户业务模式（user_business_type，L265）、附加功能（additional_features，L266）、计费模式（billing_mode，L267）、计费规则（billing_rule，L268）、套餐周期（service_cycle，L269）、套餐容量（capacity，L270）、语音（voice，L277）、套餐价格（price，L284）、零售价格（retail_price，L291）、是否零售（is_retail，L298）、套餐有效性（status，L305）、关联卡数（card_count，L314）、导入时间（imported_at，L321）、操作（action，L327）、套餐名称（name，L618）、运营商（carrier_type，L619）、计费模式（billing_mode_display，L620）、套餐容量（package_capacity，L621）、状态（status_display，L622）

页面控件：套餐名称（L351）、套餐有效性（L359）、运营商种类（L385）、计费模式（L398）

页面按钮：编辑（L333）、更多条件（L367）、导入通用套餐（L416）、生效（L419）、失效（L422）、刷新（L432）

## admin · VPDN分组管理 · AgentDetail/VpdnManage
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AgentDetail/VpdnManage.tsx

列：VPDN组名（name，L87）、APN（apn，L88）、描述（description，L89）、状态（status，L90）、操作（action，L97）

页面控件：

页面按钮：编辑（L103）、删除（L104）、新增（L113）、← 返回客户列表（L128）

## admin · 收货信息 · AgentDetail/ReceiveAddresses
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AgentDetail/ReceiveAddresses.tsx

列：收货人（consignee，L88）、手机号（phone，L89）、省份（province，L90）、城市（city，L91）、详细地址（address，L92）、默认（is_default，L93）、操作（action，L100）

页面控件：

页面按钮：编辑（L106）、删除（L107）、新增地址（L116）

## admin · 企业资质 · AgentDetail/EnterpriseQualification
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AgentDetail/EnterpriseQualification.tsx

列：文件名称（name，L55）、文件类型（file_type，L56）、上传时间（created_at，L57）、操作（action，L58）

页面控件：

页面按钮：下载（L63）

## admin · 文件资料 · AgentDetail/AgentFiles
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AgentDetail/AgentFiles.tsx

列：文件名（file_name，L45）、文件类型（category，L60）、上传时间（created_at，L61）、操作（action，L62）

页面控件：

页面按钮：下载（L68）、删除（L69）、上传文件（L92）

## admin · 运营商账户详情 · CarrierAccountDetail
当前入口：carrier-accounts；老源码：apps/admin/src/pages/CarrierAccountDetail.tsx

列：时间（created_at，L351）、操作人（operator，L352）、操作内容（action，L353）、详情（detail，L354）、套餐名称（name，L642）、标签（tags，L643）、共享类型（share_type，L644）、计费模式（billing_mode，L645）、计费规则（billing_rule，L646）、容量（capacity，L647）、套餐编号（seq，L778）、套餐名称（name，L779）、标签（tags，L780）、共享类型（share_type，L781）、计费模式（billing_mode，L782）、计费规则（billing_rule，L783）、容量（capacity，L784）、服务周期类型（service_cycle_type，L785）、服务周期值（service_cycle_value，L786）、流量属性（traffic_attribute，L787）、状态（status，L789）、创建时间（created_at，L795）、操作（actions，L796）、周期数（period_count，L1091）、价格(元)（price，L1103）、ICCID（iccid，L1262）、IMSI（imsi，L1263）、MSISDN（msisdn，L1264）、运营商套餐（carrier_product_name，L1265）、库存状态（status，L1267）、运营商状态（carrier_status，L1271）、激活时间（activation_time，L1275）、创建时间（created_at，L1276）、月份（month，L1397）、套餐费用(元)（plan_cost，L1398）、卡板费用(元)（card_cost，L1399）、功能费用(元)（feature_cost，L1400）、总费用(元)（total_cost，L1401）、状态（status，L1402）

页面控件：{a.auth_method}（L451）、套餐名称搜索（L816）、状态筛选（L824）、ICCID / IMSI / MSISDN 搜索（L1284）、库存状态（L1292）、卡状态（L1300）

页面按钮：刷新Token（L491）、更新密钥（L494）、刷新（L522）、搜索（L835）、刷新（L836）、导入通用套餐（L845）、生效（L848）、失效（L856）、导出（L871）、搜索（L1308）、刷新（L1309）、激活（L1319）、冻结（L1327）、解冻（L1334）、销卡（L1341）、导出CSV（L1349）、返回供应商列表（L1531）

## admin · 销售业绩 · SaleMonthlyPerformances
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/SaleMonthlyPerformances.tsx

列：月份（month，L58）、销售人员ID（sales_person_id，L69）、总金额（total_amount，L75）、新卡金额（new_card_amount，L83）、新套餐金额（new_package_amount，L90）、新功能金额（new_function_amount，L97）、存量套餐金额（existing_package_amount，L104）、存量流量金额（existing_traffic_amount，L111）、创建时间（created_at，L118）

页面控件：选择月份（L201）、输入ID搜索（L217）

页面按钮：导出报表（L149）、查询（L228）、重置（L231）

## admin · 营收成本 · MonthlyRevenueStatistics
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/MonthlyRevenueStatistics.tsx

列：ID（id，L107）、月份（month，L108）、创建时间（created_at，L132）

页面控件：月份/ID（L229）

页面按钮：刷新（L172）、导出（L175）

## admin · 客户付款记录 · AgentDepositTransfers
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AgentDepositTransfers.tsx

列：客户名称（agent_name，L75）、事件批次（event_batch，L79）、交易号（transaction_no，L80）、付款日期（transfer_date，L81）、客户付款类型（transfer_type，L82）、金额(元)（amount，L89）、账户余额(元)（balance_after，L90）、平台收款方式（payment_method，L91）、记录人（recorder，L92）、备注（remarks，L93）、记录时间（created_at，L94）、推送至Agent时间（push_to_agent_time，L95）、推送状态（push_status，L96）、推送参数（push_params，L103）、操作（action，L104）

页面控件：客户名称/事件批次/交易号（L111）、客户付款类型（L115）、{dateRange as any}（L123）

页面按钮：导出（L108）

## admin · 信用额度记录 · CreditRecord
当前入口：wallets；老源码：apps/admin/src/pages/CreditRecord.tsx

列：ID（id，L36）、客户ID（agent_id，L37）、推送额度（push_amount，L38）、信用额度（credit_limit，L45）、可用余额（available_balance，L52）、分配人（allocator，L59）、备注（remarks，L60）、创建时间（created_at，L61）

页面控件：客户名称（L71）

页面按钮：

## admin · 商务费报表 · BusinessReports
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/BusinessReports.tsx

列：报表编号（report_id，L38）、代理名称（agent_name，L39）、月份（month，L40）、营收总额（revenue_total，L41）、商务费（commission_fee，L42）、结算金额（settlement_amount，L43）、状态（status，L44）

页面控件：选择月份（L50）、代理名称/报表编号（L51）

页面按钮：导出（L48）

## admin · 销售业绩利润统计 · Profits
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/Profits.tsx

列：年份（year，L83）、销售总业绩(元)（total_sales，L95）、新增总业绩(元)（new_total，L103）、存量总业绩(元)（existing_total，L111）、销售总成本(元)（total_cost，L119）、新增业绩总成本(元)（new_cost，L127）、存量业绩总成本(元)（existing_cost，L135）、运营商流量池扩容总成本(元)（pool_expansion_cost，L143）、总利润(元)（total_profit，L151）、利润率（profit_rate，L162）

页面控件：请选择年份（L209）

页面按钮：搜索（L219）、刷新（L222）、导出（L225）

## admin · 注册账号审核 · RegisteredAgents
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/RegisteredAgents.tsx

列：客户名称（agent_name，L59）、企业名称（company，L60）、联系电话（phone，L61）、代理级别（agent_level，L62）、状态（status，L63）、创建时间（created_at，L64）、操作（action，L65）

页面控件：客户名称/企业名称（L79）、审核状态（L80）

页面按钮：通过（L68）、驳回（L69）、刷新（L84）

## admin · 公告管理 · Announcements
当前入口：announcements；老源码：apps/admin/src/pages/Announcements.tsx

列：标题（title，L72）、类型（type，L74）、优先级（priority，L75）、状态（status，L76）、发布人（created_by，L77）、创建时间（created_at，L78）、操作（action，L79）

页面控件：公告标题（L94）、状态（L95）

页面按钮：编辑（L82）、删除（L83）、新增公告（L92）

## admin · 销卡管理 · CancelCardManages
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/CancelCardManages.tsx

列：ICCID（iccid，L53）、手机号（msisdn，L54）、运营商（carrier_type，L55）、客户名称（agent_name，L56）、原因（cancel_reason，L57）、状态（status，L58）、操作人（operator，L59）、申请时间（created_at，L60）

页面控件：ICCID/手机号（L68）、运营商（L69）

页面按钮：申请销卡（L65）

## admin · 客户端服务周期管理 · ServiceCycleUnexpiredAll
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/ServiceCycleUnexpiredAll.tsx

列：客户名称（agent_name，L51）、联系电话（phone，L52）、ICCID（iccid，L53）、运营商（carrier_type，L55）、当前套餐（base_product_name，L56）、生命周期（lifecycle，L57）、联网状态（network_status，L58）、周期容量（cycle_capacity，L59）、已用量（cycle_used，L60）、剩余量（cycle_remaining，L61）、服务起始（service_start，L62）、服务结束（service_end，L63）、更新时间（data_update_time，L64）

页面控件：ICCID/客户名称/手机号（L71）、生命周期（L72）

页面按钮：导出（L69）

## admin · 续费审批 · RenewalOrders
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/RenewalOrders.tsx

列：续费单号（orderNo，L119）、客户名称（clientName，L133）、卡总数（cardTotal，L140）、总金额（totalAmount，L147）、状态（status，L154）、提交时间（createdAt，L164）、备注（remark，L171）

页面控件：{statusFilter || 'all'}（L221）、搜索续费单号/客户名称（L234）

页面按钮：通过（L188）、驳回（L198）、搜索（L244）

## admin · 续费详情 · RenewalOrderDetail
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/RenewalOrderDetail.tsx

列：套餐名称（product_name，L136）、月单价(元)（unit_price，L142）、套餐周期（service_cycle，L149）、采购周期数量（purchase_period_count，L155）、卡数（card_count，L161）、续费月数（renewal_months，L167）、续期总月数（added_months，L173）、续费卡号(ICCID)（iccid_list，L179）、小计（subtotal，L213）

页面控件：

页面按钮：返回列表（L122）、导出（L189）、返回续费审批列表（L226）、审批通过（L283）、驳回（L293）

## admin · 加油包审批 · TopUpOrders
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/TopUpOrders.tsx

列：单号（orderNo，L126）、客户名称（clientName，L142）、适用范围（scope，L149）、总金额（totalAmount，L160）、状态（status，L167）、提交时间（createdAt，L177）、备注（remark，L184）

页面控件：{statusFilter || 'all'}（L234）、{scopeFilter || 'all'}（L248）、搜索单号/客户名称（L258）

页面按钮：通过（L201）、驳回（L211）、搜索（L268）

## admin · 套餐变更审批 · PlanChangeOrders
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/PlanChangeOrders.tsx

列：ICCID（iccid，L248）、旧套餐（old_product_name，L255）、旧月单价(元)（old_unit_price，L262）、已用月数（old_used_months，L269）、剩余月数（old_unused_months，L275）、旧套餐退款（old_refund_amount，L281）、新套餐（new_product_name，L288）、新月单价(元)（new_unit_price，L295）、购买月数（new_purchase_months，L302）、新套餐费用（new_charge_amount，L308）、池处理（pool_handle_method，L315）、小计（subtotal，L335）、变更单号（orderNo，L345）、客户名称（clientName，L361）、旧套餐退款（oldPlanRefund，L368）、新套餐费用（newPlanFee，L375）、最终结算（finalAmount，L382）、卡数（cardCount，L389）、状态（status，L396）、提交时间（createdAt，L415）、备注（remark，L422）

页面控件：{statusFilter || 'all'}（L485）、搜索变更单号/客户名称（L499）

页面按钮：通过（L437）、驳回（L447）、取消（L461）、搜索（L509）

## admin · 批量操作查询 · BatchOperationRecords
当前入口：async-tasks；老源码：apps/admin/src/pages/BatchOperationRecords.tsx

列：事件（event_name，L63）、账户（account，L65）、卡数（card_count，L67）、更新（updated_count，L68）、耗时（duration，L69）、状态（status，L70）、失败原因（fail_reason，L72）、开始时间（actual_start_time，L74）、创建时间（created_at，L75）

页面控件：轮询事件（L85）、状态（L91）

页面按钮：刷新（L98）

## admin · 短信记录 · DownSmsRecords
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/DownSmsRecords.tsx

列：ID（id，L76）、手机号（phone_number，L77）、短信内容（content，L78）、发送状态（status，L79）、发送时间（send_time，L80）、运营商（carrier_type，L81）

页面控件：手机号（L91）、关键词（L94）

页面按钮：导出（L85）

## admin · 操作日志 · OperationLogs
当前入口：audit-events；老源码：apps/admin/src/pages/OperationLogs.tsx

列：时间（created_at，L109）、操作人（admin_name，L111）、角色（role_name，L117）、功能模块（module，L119）、动作（action_name，L121）、业务对象（target，L128）、结果（success，L133）、结果摘要（result_summary，L135）、耗时（duration_ms，L147）、操作（op，L149）

页面控件：动作 / 卡号 / 客户 / 操作人（L159）、功能模块（L169）、结果（L177）、操作人（L186）

页面按钮：详情（L151）、刷新（L212）、重置筛选（L214）、导出（L224）

## admin · 批量操作详情 · BatchOperationDetail
当前入口：async-tasks；老源码：apps/admin/src/pages/BatchOperationDetail.tsx

列：ICCID（iccid，L54）、状态（status，L55）、失败原因（fail_reason，L56）、重跑次数（retry_count，L57）、创建时间（created_at，L58）

页面控件：

页面按钮：返回列表（L38）

## admin · 角色与权限 · Roles
当前入口：roles；老源码：apps/admin/src/pages/Roles.tsx

列：角色名称（name，L304）、描述（description，L305）、用户数（user_count，L306）、状态（status，L307）、创建时间（created_at，L308）、操作（action，L309）

页面控件：

页面按钮：编辑（L313）、权限（L314）、删除（L315）、新增角色（L322）、刷新（L324）

## admin · 后台用户管理 · UserManagement
当前入口：admin-users；老源码：apps/admin/src/pages/UserManagement.tsx

列：登录账号（login_account，L161）、姓名（name，L167）、手机号（phone，L168）、邮箱（email，L169）、角色（role_id，L170）、状态（status，L174）、最后登录（last_login_time，L178）、操作（action，L182）

页面控件：账号/姓名/手机（L198）

页面按钮：编辑（L186）、重置密码（L187）、新增账号（L195）

## admin · 用户业务模式管理 · UserBusinessTypeStatistics
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/UserBusinessTypeStatistics.tsx

列：ID（id，L164）、业务类型名称（business_type，L165）、描述（description，L166）、状态（status，L167）、用户数（user_count，L171）、创建时间（created_at，L172）、操作（action，L173）

页面控件：业务类型名称（L189）

页面按钮：编辑（L176）、新增业务类型（L202）、刷新（L206）

## admin · 平台API管理 · ApiInterfaces
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/ApiInterfaces.tsx

列：接口名称（name，L83）、方法（method，L84）、API路径（path，L85）、状态（status，L86）、描述（description，L87）、创建时间（created_at，L88）、操作（action，L89）

页面控件：接口名称 / API路径（L104）

页面按钮：编辑（L93）、删除（L94）、新增API（L101）

## admin · 协议管理 · Agreements
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/Agreements.tsx

列：协议名称（name，L79）、协议类型（type，L80）、版本号（version，L81）、状态（status，L82）、创建时间（created_at，L83）、操作（action，L84）

页面控件：协议名称（L102）、状态（L103）

页面按钮：编辑（L88）、删除（L89）、新增协议（L100）

## admin · 签约主体 · ContractingParties
当前入口：contracting-parties；老源码：apps/admin/src/pages/ContractingParties.tsx

列：ID（id，L89）、签约主体名称（name，L90）、统一信用代码（credit_code，L91）、联系人（contact_person，L92）、联系电话（phone，L93）、关联供应商数（supplier_ref，L94）、关联运营商账户数（carrier_account_ref，L95）、关联客户数（customer_ref，L96）、状态（status，L97）、创建时间（created_at，L98）、操作（action，L99）

页面控件：主体名称（L107）、状态（L108）

页面按钮：编辑（L100）、删除（L100）、新增签约主体（L105）

## admin · 商务人员管理 · Businesses
当前入口：business-persons；老源码：apps/admin/src/pages/Businesses.tsx

列：姓名（name，L84）、手机号（phone，L85）、部门（department，L86）、状态（status，L87）、创建时间（created_at，L88）、操作（action，L89）

页面控件：搜索姓名（L98）

页面按钮：编辑（L90）、删除（L90）、搜索（L100）、重置（L101）、刷新（L104）、新增商务人员（L105）

## admin · 钱包管理 · Wallets
当前入口：wallets；老源码：apps/admin/src/pages/Wallets.tsx

列：客户名称（agent_name，L81）、客户ID（agent_id，L89）、可用金额（available，L90）、余额（balance，L95）、信用额度（credit_limit，L99）、已用额度（credit_used，L103）、冻结金额（frozen_amount，L107）、累计充值（total_recharged，L111）、状态（status，L113）、更新时间（created_at，L119）

页面控件：客户名称 / ID（L181）

页面按钮：搜索（L189）、重置（L190）、刷新（L194）

## admin · 服务周期 · ServiceCycles
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/ServiceCycles.tsx

列：ID（id，L55）、客户ID（agent_id，L56）、通用套餐ID（base_product_id，L60）、运营商套餐ID（carrier_product_id，L61）、价格（price，L62）、状态（status，L66）、导入时间（imported_at，L70）、创建时间（created_at，L71）、操作（action，L72）

页面控件：套餐名称搜索（L87）、状态筛选（L96）

页面按钮：详情（L75）、刷新（L104）

## admin · 客户月账单 · MonthlyBills
当前入口：monthly-bills；老源码：apps/admin/src/pages/MonthlyBills.tsx

列：ID（id，L271）、账单类型（bill_type，L272）、客户名称（agent_name，L273）、账单月份（bill_month，L274）、出账状态（bill_status，L275）、支付状态（payment_status，L276）、套餐费（postpaid_package_fee，L277）、功能费（postpaid_function_fee，L278）、超额费（postpaid_excess_fee，L279）、停机保号费（postpaid_suspend_fee，L281）、采购金额（purchase_amount，L282）、结算金额（total_amount，L283）、欠费月数（overdue_months，L287）、创建时间（created_at，L288）、操作（action，L289）、客户名称（agent_name，L310）、欠费月数（overdue_months，L311）、欠费金额（overdue_amount，L312）、操作（action，L313）、流量池（pool_name，L506）、池内卡数（card_count，L507）、池容量（capacity_mb，L508）、池已用（used_mb，L509）、池超套（excess_mb，L510）、池超额费(元)（excess_fee，L511）、订单号（order_no，L533）、卡号/MSISDN（msisdn，L534）、套餐费(元)（package_fee，L535）、容量MB（package_capacity_mb，L536）、卡号/MSISDN（msisdn，L538）、订单号（order_no，L539）、已用流量（flow_used_mb，L540）、套餐容量（package_capacity_mb，L541）、超额流量（excess_flow_mb，L542）、套餐费(元)（package_fee，L543）、功能费(元)（function_fee，L544）、超额费(元)（excess_fee，L545）、停机保号费(元)（suspend_fee，L547）、小计(元)（subtotal，L548）、账单ID（bill_id，L597）、账单月份（bill_month，L598）、欠费月数（overdue_months，L599）、涉及卡数（card_count，L600）、欠费金额（total_amount，L601）、操作（action，L602）

页面控件：选择客户（L338）、月份 YYYYMM（L349）、客户ID（L370）、账单月份 YYYYMM（L379）、状态筛选（L386）、账单类型（L399）

页面按钮：详情（L293）、PDF（L294）、Excel（L295）、确认扣款（L298）、详情（L317）、一键关停（L319）、生成账单（L356）、刷新（L412）

## admin · 企业客户 · EnterpriseClients
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/EnterpriseClients.tsx

列：ID（id，L47）、客户ID（agent_id，L48）、公司名称（company_name，L49）、自有域名（custom_domain，L50）、页面标题（page_title，L51）、主页链接（home_page_url，L52）、Logo（logo_url，L56）、创建时间（created_at，L57）、操作（action，L58）

页面控件：公司名/域名搜索（L73）

页面按钮：详情（L61）、刷新（L82）

## admin · AllocateCards · AllocateCards
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AllocateCards.tsx

列：ICCID（iccid，L339）、MSISDN（msisdn，L340）、IMSI（imsi，L341）、供应商（supplier_name，L342）、运营商账户（carrier_account_name，L343）、运营商套餐（carrier_product_name，L344）、状态（status，L345）、卡类型（card_type，L355）

页面控件：搜索 ICCID / MSISDN / IMSI（L415）、卡状态（L424）

页面按钮：返回订单列表（L367）、查 询（L438）、重 置（L439）、解析卡号（L471）、清空（L472）、取 消（L574）、确认划拨 ( )（L575）

## admin · 客户流量池 · AgentTrafficPools
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/AgentTrafficPools.tsx

列：ID（id，L653）、流量池名称（pool_name，L654）、所属客户（agent_name，L655）、关联套餐（product_name，L656）、容量（capacity，L657）、状态（status，L661）、池内卡数（total_cards，L666）、已激活（activated_cards，L670）、总流量（total_capacity，L674）、有效流量（actual_capacity，L678）、加油包流量（topup_capacity，L682）、已使用流量（used_capacity，L686）、剩余流量（remaining_capacity，L690）、使用率（used_percent，L695）、超套不断网（overage_exempt，L699）、操作（action，L709）、ICCID（iccid，L871）、MSISDN（msisdn，L872）、状态（customer_card_status，L873）、已用流量（flow_used，L882）、操作（action，L886）、ICCID（iccid，L1148）、MSISDN（msisdn，L1149）、IMSI（imsi，L1150）、状态（customer_card_status，L1151）、运营商（operator_name，L1159）、已用流量（flow_used，L1160）

页面控件：池名称/客户名称搜索（L729）、状态筛选（L737）

页面按钮：池内卡（L713）、编辑（L714）、删除（L716）、新建流量池（L748）、刷新（L749）、导出（L755）

## admin · 用量历史 · UsageHistory
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/UsageHistory.tsx

列：ICCID（iccid，L318）、客户名称（agent_name，L326）、套餐名称（package_name，L327）、月份（usage_month，L328）、月使用量(MB)（flow_used_mb，L333）、套餐容量(MB)（package_capacity_mb，L337）、采集来源（source，L341）、采集时间（collected_at，L342）、ICCID（iccid，L346）、客户名称（agent_name，L354）、套餐名称（package_name，L355）、日期（usage_date，L356）、日使用量(MB)（flow_used_mb，L357）、采集来源（source，L361）、采集时间（collected_at，L362）

页面控件：{year}（L462）、{dayMonth}（L469）、{collectMonth}（L479）、全部客户（L487）、{tab === 'daily' ? 'ICCID 筛选' : 'ICCID'}（L497）

页面按钮：刷新（L398）、立即采集（L401）、导出CSV（L410）、导出选中( )（L413）、导出全部（L416）、强制重采（L452）、导入卡（L505）

## admin · SaleMonthlyPerformancesByMonth · SaleMonthlyPerformancesByMonth
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/SaleMonthlyPerformancesByMonth.tsx

列：销售名称（sales_person_name，L48）、销售业绩总额(元)（total_amount，L62）、新增业绩-卡板(元)（new_card_amount，L70）、新增业绩-套餐(元)（new_package_amount，L77）、新增业绩-功能费(元)（new_function_amount，L84）、存量业绩-套餐(元)（existing_package_amount，L91）、存量业绩-流量超额费用(元)（existing_traffic_amount，L98）、存量业绩-语音超额费用(元)（existing_voice_amount，L105）、存量业绩-功能费(元)（existing_function_amount，L112）、新增卡量（new_card_count，L119）、新增客户数（new_customer_count，L125）、客户总数（total_customer_count，L131）、创建时间（created_at，L137）

页面控件：

页面按钮：导出报表（L158）

## admin · SaleMonthlyPerformanceDetail · SaleMonthlyPerformanceDetail
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/SaleMonthlyPerformanceDetail.tsx

列：客户名称（agent_name，L83）、账单类型（bill_type，L84）、项目批次（project_batch，L85）、账单金额(元)（total_amount，L86）、套餐费用(元)（purchase_amount，L93）、卡板费用(元)（card_amount，L100）、功能费用(元)（function_fee_amount，L107）、卡数（card_count，L114）、账单时间（bill_time，L115）

页面控件：

页面按钮：导出报表（L128）

## admin · ProfitsByYear · ProfitsByYear
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/ProfitsByYear.tsx

列：月份（month_display，L45）、销售总业绩(元)（total_sales，L59）、新增总业绩(元)（new_total，L67）、存量总业绩(元)（existing_total，L75）、销售总成本(元)（total_cost，L83）、总利润(元)（total_profit，L91）、利润率（profit_rate，L102）

页面控件：

页面按钮：导出报表（L124）

## admin · TopUpOrderDetail · TopUpOrderDetail
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/TopUpOrderDetail.tsx

列：加油包名称（product_name，L160）、流量(MB)（capacity，L167）、单价(元)（price，L174）、购买数量（count，L181）、小计（subtotal，L188）、卡号(ICCID)（iccid_list，L195）

页面控件：

页面按钮：返回列表（L124）、导出卡号（L202）、返回加油包审批列表（L221）、审批通过（L282）、驳回（L292）

## admin · ApiCallRules · ApiCallRules
当前入口：api-call-rules；老源码：apps/admin/src/pages/ApiCallRules.tsx

列：序号（index，L154）、状态（status，L160）、规则名称（rule_name，L179）、规则值（rule_value，L189）、单位（unit，L272）、开始时间（start_time，L296）、说明（description，L333）

页面控件：{currentUnit || undefined}（L285）、3-00:05（L309）、请选择运营商账号...（L383）

页面按钮：刷新（L455）、保存（L458）

## admin · SmsInterfaceRules · SmsInterfaceRules
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/SmsInterfaceRules.tsx

列：序号（index，L232）、状态（status，L238）、参数名称（rule_name，L256）、参数值（rule_value，L265）、说明（description，L272）

页面控件：{record.rule_name || '请输入'}（L207）、请选择运营商账号...（L294）

页面按钮：刷新（L363）、保存（L366）

## admin · AsyncTasks · AsyncTasks
当前入口：async-tasks；老源码：apps/admin/src/pages/AsyncTasks.tsx

列：ID（id，L366）、任务类型（task_type，L367）、状态（status，L374）、进度（progress，L381）、总数（total，L413）、失败（fail_count，L416）、开始时间（started_at，L417）、完成时间（finished_at，L418）、结果（result_message，L419）、操作（action，L427）、序（step_no，L608）、步骤（step_name，L610）、状态（status，L611）、处理进度（progress，L618）、补上/本步缺口（cnt，L624）、失败（fail_count，L632）、说明（result_message，L636）、操作（op，L647）

页面控件：

页面按钮：下载报错号码（L435）、下载失败明细（L444）、下载Excel（L453）、下载报错清单（L472）、导出缺口明细（L509）、刷新（L532）、同步运营商卡列表（L536）、导出缺口明细（L651）

## admin · sms/SmsReceive · sms/SmsReceive
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/sms/SmsReceive.tsx

列：ID（id，L42）、来源号码（msisdn，L43）、短信内容（content，L50）、关联卡ICCID（iccid，L72）、IMSI（imsi，L79）、接收时间（submit_time，L86）

页面控件：搜索来源号码（L100）、搜索关联卡ICCID（L108）、搜索短信内容（L116）

页面按钮：查询（L135）、导出（L142）

## admin · sms/SmsRecords · sms/SmsRecords
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/sms/SmsRecords.tsx

列：ID（id，L56）、手机号（msisdn，L57）、短信内容（content，L64）、提交状态（submit_status，L71）、回执状态（receipt_status，L79）、回执详情（receipt_detail，L87）、发送人（sender，L102）、提交时间（submit_time，L109）、回执时间（receipt_time，L116）

页面控件：搜索手机号（L130）、全部（L138）、全部（L147）

页面按钮：查询（L167）、导出（L174）

## admin · sms/SmsTemplates · sms/SmsTemplates
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/sms/SmsTemplates.tsx

列：ID（id，L127）、模板名称（name，L128）、模板内容（content，L129）、关联签名（signature，L137）、状态（status，L146）、说明（description，L153）、操作（action，L161）

页面控件：

页面按钮：编辑（L167）、删除（L169）、新增模板（L180）

## admin · sms/SmsSignatures · sms/SmsSignatures
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/sms/SmsSignatures.tsx

列：ID（id，L113）、签名名称（name，L114）、签名内容（content，L115）、状态（status，L116）、说明（description，L123）、操作（action，L131）

页面控件：

页面按钮：编辑（L137）、删除（L139）、新增签名（L150）

## admin · WalletDetail · WalletDetail
当前入口：wallets；老源码：apps/admin/src/pages/WalletDetail.tsx

列：ID（id，L117）、类型（log_type，L118）、金额（amount，L125）、变动前余额（balance_before，L136）、变动后余额（balance_after，L138）、备注（remark，L140）、时间（created_at，L142）

页面控件：

页面按钮：返回钱包列表（L152）、清除筛选（L264）

## admin · Notifications · Notifications
当前入口：未迁移独立入口；老源码：apps/admin/src/pages/Notifications.tsx

列：类型（notify_type，L76）、内容（content，L77）、状态（is_read，L78）、时间（created_at，L80）、类型（type，L116）、内容（title，L122）、客户（agent_name，L123）、时间（created_at，L128）

页面控件：

页面按钮：标为已读（L83）、待审批 ( )（L177）、站内信（L184）、刷新（L192）

## client · 首页 · Dashboard
当前入口：dashboard；老源码：apps/client-desktop/src/pages/Dashboard.tsx

列：订单号（orderNo，L321）、产品（productName，L322）、数量（quantity，L323）、金额（totalAmount，L324）、状态（status，L325）、时间（createdAt，L326）

页面控件：

页面按钮：

## client · 套餐商城 · Products
当前入口：products；老源码：apps/client-desktop/src/pages/Products.tsx

列：周期（period_count，L195）、价格(元)（price，L198）

页面控件：搜索套餐名称 / ICCID / IMSI（L323）

页面按钮：搜索（L332）、刷新（L335）、购物车（L342）

## client · 套餐详情 · ProductDetail
当前入口：products；老源码：apps/client-desktop/src/pages/ProductDetail.tsx

列：采购周期数量（period_count，L294）、套餐价格(元)（price，L295）

页面控件：{sharingType}（L368）、{selectedPoolId}（L379）、输入池组名称（L390）

页面按钮：返回套餐列表（L313）、加入购物车（L565）

## client · Cart · Cart
当前入口：shopping-cart；老源码：apps/client-desktop/src/pages/Cart.tsx

列：套餐名称（name，L128）、运营商种类（carrier_type，L135）、用户业务模式（user_business_type，L138）、计费模式（billing_mode_display，L139）、套餐周期（service_cycle，L140）、采购周期数量（tier_period_count，L141）、套餐容量（capacity，L148）、卡品（card_type，L149）、服务周期（service_period，L150）、采购卡数(张)（quantity，L165）、套餐价格(元)（unit_price_yuan，L176）、卡板价格（card_price_yuan，L177）、功能费（function_fee_yuan，L178）、套餐费用(元)（package_total，L179）、卡板费用(元)（card_total，L181）、功能费用(元)（function_total，L182）、小计(元)（subtotal，L184）、操作（action，L187）

页面控件：

页面按钮：返回选购（L247）、去选购（L255）、清空（L284）、结算（L286）

## client · 确认采购 · ConfirmOrder
当前入口：shopping-cart；老源码：apps/client-desktop/src/pages/ConfirmOrder.tsx

列：套餐名称（name，L227）、卡品（card_type，L234）、周期数（period_count，L235）、采购卡数（quantity，L237）、套餐价(元)（unit_price，L238）、卡板价(元)（card_price，L239）、功能费(元)（function_fee，L240）、套餐费用(元)（package_total，L241）、卡板费用(元)（card_total，L243）、功能费用(元)（function_total，L244）、小计(元)（subtotal，L246）

页面控件：

页面按钮：返回购物车（L266）、新增收货地址（L272）、确认订单（L415）

## client · 采购订单 · Orders
当前入口：orders；老源码：apps/client-desktop/src/pages/Orders.tsx

列：套餐名称（product_name，L87）、运营商种类（carrier_type，L88）、用户业务模式（user_business_type，L89）、计费模式（billing_mode，L90）、计费规则（billing_rule，L91）、套餐周期（service_cycle，L92）、套餐容量（package_capacity，L93）、卡品（card_type_desc，L94）、周期数（period_count，L95）、采购卡数(张)（quantity，L96）、套餐价格(元)（unit_price，L97）、卡板价格（card_price，L98）、功能费（function_fee，L99）、套餐费用(元)（package_fee，L100）、卡板费用(元)（card_fee，L101）、功能费用(元)（function_fee_total，L102）、小计(元)（subtotal，L103）、备注（remarks，L107）、订单号（order_no，L346）、创建时间（created_at，L355）、状态（status，L359）、配送方式（delivery_method，L366）、快递信息（tracking_no，L370）、采购卡数（total_quantity，L383）、总金额(元)（total_amount，L387）

页面控件：订单状态（L418）、搜索订单号（L428）

页面按钮：查看详情（L284）、取消订单（L313）、放回购物车（L331）、查询（L441）、刷新（L446）

## client · 卡片管理 · SimCards
当前入口：cards；老源码：apps/client-desktop/src/pages/SimCards.tsx

列：ICCID（iccid，L366）、MSISDN（msisdn，L370）、IMSI（imsi，L372）、运营商（carrier，L374）、当前持有单位（current_holder_name，L376）、客户套餐（package_name，L381）、客户流量池（pool_name，L383）、套餐流量（package_capacity，L385）、加油包（current_topup，L387）、客户开卡时间（open_card_date，L389）、SIM卡状态（customer_card_status，L391）、联网状态（online_status，L393）、激活时间（activation_time，L395）、业务模式（user_business_type，L397）、套餐到期时间（expire_time，L399）、剩余周期（expire_time，L401）、客户已用数据（flow_used，L404）、当月剩余流量（cycle_remaining，L406）、设备名称（device_name，L408）、备注（remarks，L412）

页面控件：ICCID / MSISDN / IMSI（L456）、靓号（L466）、SIM卡状态（L475）、备注（L486）

页面按钮：查询（L494）、重置（L495）、划拨（L519）、备注批量修改（L539）

## client · AgentPools · AgentPools
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/AgentPools.tsx

列：ICCID（iccid，L291）、MSISDN（msisdn，L292）、状态（status，L293）、运营商（operator_name，L294）、已用流量（flow_used，L295）、有效期（expire_time，L297）

页面控件：搜索流量池名称（L154）

页面按钮：刷新（L162）

## client · 账户充值 · Recharge
当前入口：recharge-orders；老源码：apps/client-desktop/src/pages/Recharge.tsx

列：订单时间（order_time，L231）、订单类型（order_type，L239）、订单号（order_no，L249）、订单金额（order_amount，L259）、账户余额（balance，L274）、记账备注（remark，L284）、序号（id，L442）、交易流水号（trade_no，L449）、金额类型（amount_type，L459）、充值金额（amount，L470）、提交时间（created_at，L480）、状态（status，L488）、操作（action，L504）

页面控件：请输入订单编号（L389）

页面按钮：立即充值（L327）、搜索（L398）、导出（L401）、凭证（L511）

## client · MonthlyBills · MonthlyBills
当前入口：monthly-bills；老源码：apps/client-desktop/src/pages/MonthlyBills.tsx

列：账单月份（bill_month，L269）、出账状态（bill_status，L278）、支付状态（payment_status，L288）、账单类型（bill_type_cn，L298）、后付费套餐费用（postpaid_package_fee，L305）、后付费功能费用（postpaid_function_fee，L314）、停机保号费（postpaid_suspend_fee，L323）、账单合计（total_amount，L332）、操作（actions，L343）、卡号/MSISDN（msisdn，L634）、订单号（order_no，L635）、已用流量（flow_used_mb，L636）、套餐容量（package_capacity_mb，L637）、超额流量（excess_flow_mb，L638）、套餐费（package_fee，L639）、功能费（function_fee，L640）、超额费（excess_fee，L641）、小计（subtotal，L642）

页面控件：

页面按钮：生成账单（L357）、去支付（L373）、查看详情（L394）、刷新（L440）、生成当月账单（L473）、生成指定月份（L481）

## client · Consumption · Consumption
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/Consumption.tsx

列：ID（id，L55）、账单月份（bill_month，L56）、采购金额（purchase_amount，L60）、续期金额（renewal_amount，L62）、终端订购（terminal_order_amount，L64）、流量明细（traffic_detail_amount，L66）、合计（total_amount，L68）、创建时间（created_at，L74）

页面控件：选择月份（L83）

页面按钮：刷新（L91）

## client · 钱包 · Wallet
当前入口：wallets；老源码：apps/client-desktop/src/pages/Wallet.tsx

列：ID（id，L100）、类型（type，L101）、金额（amount，L110）、变动后余额（balance_after，L133）、备注（remark，L135）、时间（created_at，L137）

页面控件：类型筛选（L226）

页面按钮：刷新（L159）、充值（L160）、刷新（L242）

## client · 信用额度 · Credit
当前入口：wallets；老源码：apps/client-desktop/src/pages/Credit.tsx

列：ID（id，L111）、类型（type，L112）、金额（amount，L116）、变动后额度余额（balance_after，L124）、备注（remark，L126）、时间（created_at，L128）

页面控件：

页面按钮：刷新（L145）、立即还款（L201）、还款（L219）

## client · 余额流水 · BalanceLogs
当前入口：wallet-logs；老源码：apps/client-desktop/src/pages/BalanceLogs.tsx

列：ID（id，L48）、订单号（order_no，L49）、类型（order_type，L51）、金额（order_amount，L55）、变动后余额（balance，L63）、备注（remark，L65）、时间（order_time，L67）

页面控件：

页面按钮：刷新（L76）

## client · ExpiryManagement · ExpiryManagement
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/ExpiryManagement.tsx

列：客户名称（agent_name，L135）、套餐名称（base_product_name，L142）、到期数量（count，L149）、明细（detail，L158）

页面控件：选择剩余月数（全部）（L185）

页面按钮：下载明细（L163）、下载（L193）

## client · 续费订单 · RenewalOrders
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/RenewalOrders.tsx

列：套餐名（product_name，L240）、套餐价格(元)（unit_price，L244）、套餐周期（service_cycle，L249）、采购周期数量（purchase_period_count，L254）、卡数（card_count，L259）、续费服务周期（renewal_months，L264）、小计(元)（subtotal，L286）、订单号（order_no，L315）、续费卡数（card_count，L326）、总金额（total_amount，L331）、状态（status，L338）、创建时间（created_at，L346）

页面控件：

页面按钮：预览续费（L410）、提交续费（L504）、刷新（L522）

## client · RenewalOrderDetail · RenewalOrderDetail
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/RenewalOrderDetail.tsx

列：套餐名称（product_name，L86）、月单价(元)（unit_price，L89）、套餐周期（service_cycle，L93）、采购周期数量（purchase_period_count，L96）、卡数（card_count，L99）、续费月数（renewal_months，L102）、续费卡号(ICCID)（iccid_list，L105）、小计（subtotal，L137）

页面控件：

页面按钮：返回列表（L73）、导出（L113）、返回续费记录（L147）

## client · TopUpOrders · TopUpOrders
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/TopUpOrders.tsx

列：套餐名（product_name，L262）、套餐价格(元)（unit_price，L266）、套餐流量（capacity，L271）、加油包价格（topup_price，L276）、卡数（card_count，L283）、加油包数量（default_count，L288）、小计(元)（subtotal，L305）、订单号（order_no，L329）、总金额（total_amount，L335）、状态（status，L340）、创建时间（created_at，L348）

页面控件：

页面按钮：预览加油包（L414）、清空（L423）、提交加油包订单（L485）、刷新（L495）

## client · 套餐变更订单 · PlanChangeOrders
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/PlanChangeOrders.tsx

列：当前套餐（product_name，L452）、套餐价格(元)（unit_price，L456）、卡数（card_count，L461）、旧剩余价值（total_remaining_value，L466）、新套餐（new_product，L473）、新套餐价格(元)（new_price，L491）、变更周期（change_period，L501）、是否共享（sharing_type，L508）、共享池组（agent_pool，L529）、新套餐费用（new_cost，L559）、差额（difference，L569）、订单号（order_no，L590）、ICCID（iccid，L596）、原套餐（old_product_name，L600）、新套餐（new_product_name，L604）、退款金额（refund_amount，L608）、补费金额（charge_amount，L615）、状态（status，L622）、创建时间（created_at，L639）

页面控件：请选择（L476）、{record.sharing_type}（L512）、{record.selected_pool_id}（L535）、池组名（L547）、{poolHandling}（L782）

页面按钮：预览变更（L673）、提交变更（L793）、刷新（L817）

## client · SmsReceive · SmsReceive
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/SmsReceive.tsx

列：ID（id，L44）、来源号码（msisdn，L45）、短信内容（content，L52）、关联卡ICCID（iccid，L74）、IMSI（imsi，L81）、接收时间（submit_time，L88）

页面控件：搜索来源号码（L108）、搜索关联卡ICCID（L116）、搜索短信内容（L124）

页面按钮：查询（L143）

## client · SmsRecords · SmsRecords
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/SmsRecords.tsx

列：ID（id，L55）、手机号（msisdn，L56）、短信内容（content，L63）、提交状态（submit_status，L70）、回执状态（receipt_status，L78）、回执详情（receipt_detail，L86）、ICCID（iccid，L100）、提交时间（submit_time，L107）、回执时间（receipt_time，L114）

页面控件：搜索手机号（L134）、全部（L142）、全部（L151）

页面按钮：查询（L171）

## client · SmsTemplates · SmsTemplates
当前入口：未迁移独立入口；老源码：apps/client-desktop/src/pages/SmsTemplates.tsx

列：ID（id，L89）、模板名称（name，L90）、模板内容（content，L91）、说明（description，L92）、状态（status，L99）、创建时间（created_at，L106）、操作（action，L113）

页面控件：

页面按钮：编辑（L119）、删除（L124）、新建模板（L135）

## client · 下级单位 · SubUnits
当前入口：sub-units；老源码：apps/client-desktop/src/pages/SubUnits.tsx

列：单位名称（name，L71）、级别（agent_level_display，L73）、登录账号（login_account，L75）、联系电话（phone，L77）、卡数（card_count，L79）、状态（status_display，L81）、备注（remark，L84）、创建时间（created_at，L86）

页面控件：搜索单位名称 / 账号 / 手机号（L104）

页面按钮：申请开户（L97）、刷新（L98）

## client · CardTransfers · CardTransfers
当前入口：card-transfers；老源码：apps/client-desktop/src/pages/CardTransfers.tsx

列：卡号（iccid，L57）、操作类型（transfer_type_display，L59）、划出单位（from_agent_name，L62）、划入单位（to_agent_name，L64）、操作人（operator_name，L66）、备注（remark，L68）、操作时间（created_at，L70）

页面控件：搜索卡号 / 单位 / 操作人（L87）、操作类型（L96）

页面按钮：刷新（L81）
