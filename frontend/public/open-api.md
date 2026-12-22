# 客户开放查询 API v1

所有接口使用 POST，Content-Type: application/json。服务地址为平台域名 + /api/open/v1。
开发信息由管理端客户管理配置。客户只能查询授权范围内的卡片、流量池及套餐。
请求头：X-Api-Id、X-Timestamp（Unix 秒）、X-Nonce（每次唯一）、X-Sign。
服务器允许时间偏差 300 秒。签名使用 HMAC-SHA256，密钥为 API Secret，签名原文为 API ID、时间戳、nonce、请求原始字节的 SHA256 小写十六进制值，以换行连接。签名为小写十六进制。
示例 Python（替换配置与卡号）：

```python
import time, uuid, hashlib, hmac, json, requests
api_id, secret = "your-id", "your-secret"
body = json.dumps({"iccid":"89860000000000000000"}).encode()
timestamp, nonce = str(int(time.time())), uuid.uuid4().hex
payload = "\n".join([api_id,timestamp,nonce,hashlib.sha256(body).hexdigest()])
sig = hmac.new(secret.encode(),payload.encode(),hashlib.sha256).hexdigest()
r = requests.post("https://your-domain/api/open/v1/simcard/info",data=body,
    headers={"Content-Type":"application/json","X-Api-Id":api_id,"X-Timestamp":timestamp,"X-Nonce":nonce,"X-Sign":sig})
print(r.json())
```

| 路径 | 请求参数 |
|---|---|
| /account/info | {} |
| /simcard/info | iccid 或 msisdn |
| /simcard/info/batch | iccids 数组 |
| /simcard/list | page, size, status, lifecycle, pool_id, package_name, expire_start, expire_end, keyword |
| /simcard/flow | iccid |
| /simcard/flow/batch | iccids 数组 |
| /pool/list | page, size, status |
| /pool/usage | pool_id |
| /pool/members | pool_id, page, size |
| /package/list | page, size, carrier_type |

分页默认 page=1、size=20，最大 size=100，返回 data.items、page、size、total。批量返回 items 和 not_found_iccids。流量单位 MB；卡片状态 00 正使用、01 待激活、02 停机、03 预销号、04 销号、10 测试期、11 沉默期、12 停机保号、99 未知。

统一响应：{"code":0,"message":"success","request_id":"...","data":{...}}。
业务错误 HTTP 200；40001 参数错误；40101 鉴权失败；40102 签名错误；40103 时间戳错误；40104 重复请求；40105 IP 未授权；40301 接口未授权；40302 数据权限不足；40401 记录不存在；42901 限流；50000 系统异常。

## 飞书机器人

客户开发信息中启用机器人，填写企业自建应用 App ID、App Secret、Verification Token、指定群 Chat ID、机器人 Open ID。启用开放 API 并授权卡片详情及卡片流量查询。
在飞书开放平台配置事件订阅（HTTPS、Verification Token 明文模式，Encrypt Key 留空），回调地址为平台域名 + `/api/open/v1/feishu/events/{客户编号}`。订阅 `im.message.receive_v1`，开启机器人能力与接收群聊 @消息、发送消息权限，发布应用并添加机器人到指定群。群成员可 @机器人 输入 ICCID 查询状态、已用及剩余流量；查询范围与客户开放 API 相同。
