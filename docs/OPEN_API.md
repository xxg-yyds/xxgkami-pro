# 小小怪卡密系统 Pro — 开放 API 对接文档

> **后端 Base URL**：`https://xxg-backend.xxgkami.com`  
> **前端控制台**：`https://authorize.xxgkami.com`  
> **Content-Type**：`application/json`  
> **CORS**：已允许所有来源（`Access-Control-Allow-Origin: *`）  
> **解密密钥与完整代码**：见 [DECRYPTION.md](./DECRYPTION.md)（含 AES 密钥、RSA 公钥、各语言解密示例）

---

## 1. 接口总览

| 接口 | 方法 | 路径 | 响应 | 鉴权 | 用途 |
|------|------|------|------|------|------|
| 获取加密配置 | GET | `/api/open/crypto` | 明文 | 无 | 拉取 RSA 公钥、算法说明、各接口 URL |
| 公众查询 | POST | `/api/open/public-check` | 明文 | 无 | 仅凭 IP 判断是否为正版授权 |
| 私有查询 | POST | `/api/open/private-check` | **加密** | 需授权码 | 查询授权详情，**不更新**使用记录 |
| 授权验证 | POST | `/api/open/verify` | **加密** | 需 Token + 授权码 | **正式验权**，验证成功会记录使用状态 |
| 健康检查 | GET | `/api/health` | 明文 | 无 | 探测服务是否在线 |

> 管理员登录控制台 → **API 文档** 页可查看与线上一致的接口说明（`GET /api/admin/api-info`，需管理员 Token）。

---

## 2. 如何选择接口

```
                    ┌─────────────────────────────────────┐
                    │  你的程序需要做什么？                  │
                    └─────────────────────────────────────┘
                                      │
          ┌───────────────────────────┼───────────────────────────┐
          ▼                           ▼                           ▼
   只判断 IP 是否正版            查授权是否过期/封禁           程序启动时正式验权
   不暴露用户隐私                已有授权码，只读查询            需 Token，会写使用记录
          │                           │                           │
          ▼                           ▼                           ▼
   POST public-check            POST private-check            POST verify
   （明文，仅 server_ip）        （加密，IP + code）           （加密，IP + code + token + time）
```

| 场景 | 推荐接口 | 说明 |
|------|----------|------|
| 官网/插件展示「正版认证」徽章 | `public-check` | 最简单，无需 AES 解密 |
| 用户输入授权码后查询到期时间 | `private-check` | 需 AES 密钥解密，不消耗验权次数 |
| 软件启动、定时心跳、功能解锁 | `verify` | 标准对接接口，需用户在控制台创建 API Token |
| 获取公钥与算法参数 | `crypto` | 对接前首次调用，或定期同步公钥 |

### 三个查询/验证接口的区别

| 对比项 | public-check | private-check | verify |
|--------|--------------|---------------|--------|
| 必填参数 | `server_ip` | `server_ip`, `code` | `server_ip`, `code`, `token`, `time` |
| 需要 API Token | 否 | 否 | **是** |
| 需要 AES 密钥解密 | 否 | **是** | **是** |
| 校验授权码归属用户 | 否 | 否（仅校验 IP+码匹配） | **是**（码须属于 Token 对应用户） |
| 更新 `last_used_at` | 否 | 否 | **是** |
| 典型响应字段 | `authorized`, `genuine` | `valid`, `expires_at`, `is_expired`… | `valid`, `expires_at`, `used_at`… |

---

## 3. 对接流程概览（标准验权 verify）

```
┌─────────────┐     ① 获取 RSA 公钥      ┌──────────────────────┐
│  你的服务端  │ ────────────────────────► │ GET /api/open/crypto │
└─────────────┘                           └──────────────────────┘
       │
       │  ② 向管理员索取 AES 密钥（线下分发，不在公网接口返回）
       ▼
┌─────────────┐     ③ 携带 IP/授权码/Token   ┌──────────────────────┐
│  你的服务端  │ ────────────────────────► │ POST /api/open/verify │
└─────────────┘                           └──────────────────────┘
       │
       │  ④ 收到 { timestamp, data, sign }
       ▼
┌─────────────┐
│ 验签 + 解密  │ → 得到 { valid, message, ... }
└─────────────┘
```

---

## 4. 前置准备

| 项目 | 说明 |
|------|------|
| **API Token** | 登录 [authorize.xxgkami.com](https://authorize.xxgkami.com) → **设置** → 创建 Token（格式 `xxgk_...`，**仅创建时显示完整值**，之后只能复制） |
| **授权码** | 在 **授权管理** 生成，格式 `AAAA-BBBB-CCCC-DDDD`（**大小写不敏感**，服务端统一转大写） |
| **绑定 IP** | 授权码必须绑定服务器 IP；`server_ip` 必须与绑定值**完全一致**（支持 IPv4 / IPv6） |
| **RSA 公钥** | 通过 `GET /api/open/crypto` 获取 PEM，或见 [DECRYPTION.md](./DECRYPTION.md) |
| **AES 密钥** | 64 位十六进制字符串，见 [DECRYPTION.md](./DECRYPTION.md)，与服务器 `AES_SECRET_KEY` 一致 |
| **系统时间** | 调用 `verify` / `private-check`（带 `time`）时，客户端时间与服务器相差不得超过 **±5 分钟** |

### 授权码格式

- 4 段，每段 4 位，字母或数字，段间用 `-` 连接
- 示例：`47HH-NIFK-NEYZ-YQT7`
- 请求时可传小写，服务端会自动转为大写匹配

---

## 5. 获取加密配置

### 接口

```
GET https://xxg-backend.xxgkami.com/api/open/crypto
```

无需鉴权。建议对接程序启动时拉取一次，并缓存 `public_key` 与 `endpoints`。

### 请求示例

```bash
curl https://xxg-backend.xxgkami.com/api/open/crypto
```

### 响应示例

```json
{
  "enabled": true,
  "endpoints": {
    "verify": "https://xxg-backend.xxgkami.com/api/open/verify",
    "public_check": "https://xxg-backend.xxgkami.com/api/open/public-check",
    "private_check": "https://xxg-backend.xxgkami.com/api/open/private-check"
  },
  "public_key": "-----BEGIN PUBLIC KEY-----\n...\n-----END PUBLIC KEY-----",
  "algorithm": {
    "sign": "RSA-SHA256",
    "encrypt": "AES-256-GCM",
    "iv_length": 12,
    "auth_tag_length": 16
  },
  "sign_content": "{timestamp}.{data}",
  "response_fields": ["timestamp", "data", "sign"],
  "decrypted_fields": [
    "valid", "message", "code", "server_ip", "username", "expires_at",
    "is_expired", "is_banned", "license_banned", "user_banned", "banned_at",
    "is_used", "last_used_at", "created_at", "used_at", "timestamp"
  ],
  "timestamp_skew_seconds": 300,
  "aes_key_note": "AES 密钥需由服务端管理员线下提供，与服务器 AES_SECRET_KEY 保持一致，用于解密 data 字段"
}
```

### 响应字段

| 字段 | 类型 | 说明 |
|------|------|------|
| `enabled` | boolean | 开放接口总开关；`false` 时各开放接口返回「开放接口已关闭」 |
| `endpoints` | object | 各开放接口完整 URL |
| `public_key` | string | RSA 公钥 PEM，用于验签 |
| `algorithm` | object | 签名与加密算法参数 |
| `timestamp_skew_seconds` | number | 时间戳允许误差（秒），默认 300 |

### 当前生产环境 RSA 公钥

> 完整 PEM、AES 密钥、指纹及可复制代码见 **[DECRYPTION.md](./DECRYPTION.md)**。  
> 也可随时通过 `GET /api/open/crypto` 拉取最新公钥。

**RSA 公钥 SHA256 指纹**：`db959ecc141c77ed68c07e3216c72843e1086dddb98de05c4d3d582a93baa186`

---

## 6. 公众查询（明文）

用于对外展示「该 IP 是否为正版授权」，**不返回**用户名、授权码等隐私信息。

### 接口

```
POST https://xxg-backend.xxgkami.com/api/open/public-check
Content-Type: application/json
```

### 请求参数

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `server_ip` | string | 是 | 待查询的服务器 IP（IPv4 或 IPv6） |

### 请求示例

```bash
curl -X POST https://xxg-backend.xxgkami.com/api/open/public-check \
  -H "Content-Type: application/json" \
  -d '{"server_ip": "192.168.10.1"}'
```

```javascript
const res = await fetch('https://xxg-backend.xxgkami.com/api/open/public-check', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ server_ip: '192.168.10.1' }),
});
const result = await res.json();
// result.authorized === true 表示该 IP 有未过期、未封禁的有效授权
```

### 响应示例

**正版（HTTP 200）**

```json
{
  "authorized": true,
  "genuine": true,
  "message": "该 IP 已绑定有效授权，为正版系统"
}
```

**非正版（HTTP 200）**

```json
{
  "authorized": false,
  "genuine": false,
  "message": "该 IP 未绑定有效授权，非正版"
}
```

### 响应字段

| 字段 | 类型 | 说明 |
|------|------|------|
| `authorized` | boolean | 该 IP 是否存在有效授权（未过期且未封禁） |
| `genuine` | boolean | 与 `authorized` 相同，表示是否为正版 |
| `message` | string | 人类可读结果描述 |

> **判定逻辑**：在数据库中查找 `server_ip` 匹配、未过期、授权与用户均未封禁的授权记录。找到即视为正版。

---

## 7. 私有查询（加密）

传入 IP + 授权码，返回授权详情（过期、封禁、使用时间等）。**只读**，不会更新 `last_used_at`。

### 接口

```
POST https://xxg-backend.xxgkami.com/api/open/private-check
Content-Type: application/json
```

### 请求参数

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `server_ip` | string | 是 | 授权绑定的服务器 IP |
| `code` | string | 是 | 授权码，格式 `AAAA-BBBB-CCCC-DDDD` |
| `time` | number | 否 | Unix 时间戳（**秒**或**毫秒**）；传入时校验 ±5 分钟 |

### 请求示例

```bash
curl -X POST https://xxg-backend.xxgkami.com/api/open/private-check \
  -H "Content-Type: application/json" \
  -d '{
    "server_ip": "192.168.10.1",
    "code": "47HH-NIFK-NEYZ-YQT7",
    "time": 1785067363
  }'
```

### 响应格式

与 `verify` 相同，均为加密结构 `{ timestamp, data, sign }`，需 AES 解密（见第 9、10 节）。

### 解密后字段（成功 / 失败均可能返回）

| 字段 | 类型 | 说明 |
|------|------|------|
| `valid` | boolean | 授权是否有效（未过期且用户/授权均未封禁） |
| `message` | string | 结果描述 |
| `code` | string | 授权码 |
| `server_ip` | string | 绑定 IP |
| `username` | string | 所属用户名 |
| `expires_at` | string | 过期时间（ISO 8601） |
| `is_expired` | boolean | 是否已过期 |
| `is_banned` | boolean | 用户或授权是否被封禁 |
| `license_banned` | boolean | 授权码是否被封禁 |
| `user_banned` | boolean | 用户是否被封禁 |
| `banned_at` | string \| null | 封禁时间 |
| `is_used` | boolean | 是否曾被 verify 验证使用 |
| `last_used_at` | string \| null | 最后一次 verify 时间 |
| `created_at` | string | 授权创建时间 |
| `timestamp` | number | 内层时间戳，需与外层 `timestamp` 一致 |

### 解密后示例（授权有效）

```json
{
  "valid": true,
  "message": "授权有效",
  "code": "47HH-NIFK-NEYZ-YQT7",
  "server_ip": "192.168.10.1",
  "username": "2456993017",
  "expires_at": "2026-08-26T00:00:00.000Z",
  "is_expired": false,
  "is_banned": false,
  "license_banned": false,
  "user_banned": false,
  "banned_at": null,
  "is_used": true,
  "last_used_at": "2026-07-27 12:00:00",
  "created_at": "2026-07-27 01:00:00",
  "timestamp": 1785067363
}
```

---

## 8. 授权验证（加密）

对接系统**正式验权**接口。需用户 API Token + 授权码 + IP，验证成功会更新授权使用记录。

### 接口

```
POST https://xxg-backend.xxgkami.com/api/open/verify
Content-Type: application/json
```

### 请求参数

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `server_ip` | string | 是 | 当前服务器 IP，必须与授权绑定的 IP 完全一致 |
| `code` | string | 是 | 授权码，格式 `AAAA-BBBB-CCCC-DDDD`（大小写不敏感） |
| `token` | string | 是 | 用户在设置页创建的 API Token（`xxgk_...`） |
| `time` | number | 是 | 当前 Unix 时间戳（**秒**或**毫秒**均可），允许 ±5 分钟误差 |

### 请求示例

```bash
curl -X POST https://xxg-backend.xxgkami.com/api/open/verify \
  -H "Content-Type: application/json" \
  -d '{
    "server_ip": "192.168.10.1",
    "code": "47HH-NIFK-NEYZ-YQT7",
    "token": "xxgk_你的Token",
    "time": 1785067363
  }'
```

```javascript
const res = await fetch('https://xxg-backend.xxgkami.com/api/open/verify', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({
    server_ip: '192.168.10.1',
    code: '47HH-NIFK-NEYZ-YQT7',
    token: 'xxgk_你的Token',
    time: Math.floor(Date.now() / 1000),
  }),
});
const encrypted = await res.json();
// 需 decryptApiResponse(encrypted) 解密，见下文
```

### 解密后字段（验证成功时）

| 字段 | 类型 | 说明 |
|------|------|------|
| `valid` | boolean | `true` 表示授权有效 |
| `message` | string | 人类可读结果描述 |
| `expires_at` | string | 授权过期时间（ISO 8601） |
| `username` | string | 所属用户名 |
| `used_at` | string | **本次**验证时间（写入数据库） |
| `is_banned` | boolean | 是否被封禁（成功时为 `false`） |
| `timestamp` | number | 内层时间戳，需与外层 `timestamp` 一致 |

### 解密后字段（验证失败时，额外可能出现）

| 字段 | 类型 | 说明 |
|------|------|------|
| `ban_type` | string | 封禁类型：`user`（用户封禁）或 `license`（授权封禁） |
| `banned_at` | string | 封禁时间 |

### 解密后示例（验证成功）

```json
{
  "valid": true,
  "message": "授权验证成功",
  "expires_at": "2026-08-26T00:00:00.000Z",
  "username": "2456993017",
  "used_at": "2026-07-27 12:00:00",
  "is_banned": false,
  "timestamp": 1785067363
}
```

---

## 9. 加密响应格式（verify / private-check 通用）

> **完整解密步骤、密钥、Node/Python/PHP/Go/Java 代码**见 **[DECRYPTION.md](./DECRYPTION.md)**。

**所有**加密接口的响应（含成功与失败）HTTP Body 固定三个字段：

```json
{
  "timestamp": 1785067363,
  "data": "Base64( IV(12字节) + AuthTag(16字节) + AES密文 )",
  "sign": "Base64( RSA-SHA256 签名 )"
}
```

| 字段 | 说明 |
|------|------|
| `timestamp` | 响应 Unix 时间戳（**秒**），用于防重放，允许与本地时间差 ±300 秒 |
| `data` | AES-256-GCM 加密后的 Base64 字符串 |
| `sign` | 对字符串 `{timestamp}.{data}` 做 RSA-SHA256 签名后的 Base64 |

> 注意：即使 HTTP 状态码为 400 / 503，Body 仍是上述加密结构（`public-check` 除外，其为明文）。

### 加密响应示例（Token 无效）

```json
{
  "timestamp": 1785067363,
  "data": "6JI6ZEU39dlOWuDLg7gntSbUdceG8OMBcmB2Zd9GY4ILzN66NdDDfVOWJDcuHFG6z82175a6oXQQiIg3Jzv4hy+5qHih1cIoczZ6aosmaiQ/yfPad44g/PmYG1A3QZzClXA=",
  "sign": "p6FX6zAmz/FeO2Di+27yQJGyl3diNTULKM1a0IYz8FGpCUmu++LuqRu1SZ0Za24CqDG3sVZPHKX2rtRgY5Lx2jSqzN88trkCxe5qdiL5Zva+q8afPYkoFkpc61rj9PagLHJhSiOt63DEeEtQQPxiFpzH7r3fdG6N+yRWEI8h86VTkX25KZSTgE1hUQa/0xtunFAOmhSTOiyzcCFR0Go+owTqU28c80/5DDZAwdl9Wx+ti6DhlOFM0tzSmFNVyX1PBIv2vYA4x4Yt060Tv4zfR81OUrf8eLXgleRy1aJZInR8m9LGU+1J/k64Q75HPd14afPOiDvpoNCWRXhgQg0prQ=="
}
```

解密后：

```json
{
  "valid": false,
  "message": "用户 Token 无效",
  "timestamp": 1785067363
}
```

### data 二进制布局

```
┌──────────┬─────────────┬────────────────┐
│ IV 12B   │ AuthTag 16B │ AES-GCM 密文    │
└──────────┴─────────────┴────────────────┘
         ↑ Base64 编码后即为 data 字段
```

---

## 10. 解密与验签步骤

详见 **[DECRYPTION.md](./DECRYPTION.md)** 第 4 节。简要流程：

```
1. 校验 |本地时间 - timestamp| ≤ 300 秒
2. 构造 signContent = `${timestamp}.${data}`
3. 用 RSA 公钥验证 sign（算法 RSA-SHA256）
4. Base64 解码 data → 拆分 IV(12B) + AuthTag(16B) + 密文
5. AES-256-GCM 解密 → JSON.parse
6. 检查 inner.timestamp === 外层 timestamp
7. 读取 valid 字段
```

---

## 11. 各语言解密示例

完整可复制代码（含生产密钥）见 **[DECRYPTION.md](./DECRYPTION.md)** 第 6–10 节。

### Node.js（摘要）

```javascript
// 密钥与完整函数见 DECRYPTION.md
import { decryptApiResponse, verifyLicense } from './your-module.js';

const result = await verifyLicense('192.168.10.1', 'YOUR-CODE', 'xxgk_YourToken');
console.log(result.valid, result.message);
```

### Python（摘要）

```python
# 密钥与完整函数见 DECRYPTION.md
result = verify_license("192.168.10.1", "YOUR-CODE", "xxgk_YourToken")
print(result["valid"], result["message"])
```

---

## 12. HTTP 状态码

| 状态码 | 接口 | 说明 |
|--------|------|------|
| 200 | 全部 | 请求已处理；**业务成败看 Body 内 `valid` / `authorized` 字段** |
| 400 | public-check / 加密接口 | 参数缺失或格式错误（加密接口 Body 仍为加密结构） |
| 503 | 全部开放接口 | 开放接口总开关关闭（`OPEN_API_ENABLED=false`） |
| 500 | 全部 | 服务器内部错误 |

> **重要**：加密接口即使返回 200，`valid: false` 仍表示授权无效。请务必解密后再判断，不要仅看 HTTP 状态码。

---

## 13. 常见错误 message

### public-check（明文）

| message | 原因 |
|---------|------|
| `请提供 server_ip` | 未传 `server_ip` |
| `IP 格式不正确` | server_ip 不是合法 IPv4/IPv6 |
| `该 IP 未绑定有效授权，非正版` | 无匹配的有效授权 |
| `开放接口已关闭` | 服务端关闭了开放接口 |
| `服务器内部错误` | 服务端异常 |

### private-check / verify（解密后 message）

| message | 原因 |
|---------|------|
| `缺少必要参数：server_ip、code` | private-check 参数不完整 |
| `缺少必要参数：server_ip、code、token、time` | verify 参数不完整 |
| `IP 格式不正确` | server_ip 不是合法 IPv4/IPv6 |
| `请求时间无效或已过期（允许 ±5 分钟误差）` | time 与服务器时间相差超过 5 分钟 |
| `用户 Token 无效` | token 不存在或已删除（仅 verify） |
| `用户已被封禁` | 账号被封禁 |
| `授权码不存在` | private-check：数据库中无此授权码 |
| `授权码不存在或不属于该用户` | verify：授权码不属于 Token 对应用户 |
| `授权未绑定 IP` | 授权尚未绑定服务器 IP |
| `IP 与授权绑定不一致` | server_ip 与授权绑定 IP 不同 |
| `授权已过期` | 超过 expires_at |
| `授权已被封禁` | 该授权码被封禁 |
| `授权有效` | private-check 成功时的 message |
| `授权验证成功` | verify 成功时的 message |
| `开放接口已关闭` | 服务端关闭了开放接口 |
| `服务器内部错误` | 服务端异常 |

---

## 14. 健康检查

```
GET https://xxg-backend.xxgkami.com/api/health
```

响应（明文，未加密）：

```json
{ "status": "ok", "name": "小小怪卡密系统 Pro" }
```

---

## 15. 对接检查清单

- [ ] 已从 [DECRYPTION.md](./DECRYPTION.md) 获取 **AES 密钥** 与 **RSA 公钥**
- [ ] 用户已在控制台 **生成授权码** 并 **绑定正确 IP**
- [ ] 用户已在 **设置** 页创建 **API Token**（仅 verify 需要）
- [ ] 客户端系统时间与 NTP 同步（误差 < 5 分钟）
- [ ] 已实现 **验签 + 解密 + timestamp 校验**（加密接口）
- [ ] 生产环境使用 **HTTPS**
- [ ] AES 密钥与 Token **不写入**前端或客户端安装包

---

## 16. 安全建议

1. **生产环境必须使用 HTTPS**（`https://xxg-backend.xxgkami.com`），防止 Token 与响应被中间人窃听。
2. **AES 密钥仅嵌入服务端**，不要写入前端、浏览器或客户端安装包。
3. 每次收到加密响应必须 **验签 + 校验 timestamp**，防止伪造与重放。
4. `server_ip` 应取本机真实 IP，与授权绑定值保持一致；内网部署时使用内网 IP。
5. API Token 泄露后，用户需在控制台 **删除并重新创建 Token**（每个账号 Token 仅可创建一次，需联系管理员或自行重置策略）。
6. `public-check` 适合公开展示，**不要**用其替代 `verify` 做付费功能解锁。
7. `private-check` 不会更新使用记录，适合查询；**正式鉴权请用 verify**。

---

## 17. 本地测试脚本

项目内置测试脚本（需配置 `backend/.env`、`backend/keys/` 或 Worker Secrets）：

```bash
cd backend

# 测试 verify（本地默认 http://localhost:3000）
node src/scripts/test-verify-request.js

# 测试 public-check + private-check（可指定线上地址、IP、授权码）
node src/scripts/test-open-check.js https://xxg-backend.xxgkami.com 192.168.10.1 47HH-NIFK-NEYZ-YQT7

# 测试加解密模块
node src/scripts/test-crypto.js
```

### test-open-check 参数

```bash
node src/scripts/test-open-check.js [baseUrl] [server_ip] [code]
```

| 参数 | 默认值 | 说明 |
|------|--------|------|
| baseUrl | `http://xxg-backend.xxgkami.com` | 后端地址 |
| server_ip | `192.168.10.1` | 测试 IP |
| code | `47HH-NIFK-NEYZ-YQT7` | 测试授权码 |

---

## 18. 附录：控制台 API 文档

管理员登录 [authorize.xxgkami.com](https://authorize.xxgkami.com) → **API 文档**，可查看：

- 各接口完整 URL、请求/响应示例
- 加密响应样例（含解密后明文）
- 一键复制 cURL 命令

对应后端接口：`GET /api/admin/api-info`（需管理员 Bearer Token）。

---

## 19. 修订记录

| 版本 | 说明 |
|------|------|
| v1.3 | 解密密钥与代码独立至 DECRYPTION.md |
| v1.2 | 校验并写入 RSA 指纹、生产 AES 密钥 |
| v1.1 | 补充 public-check、private-check；接口选型指南；HTTPS；HTTP 状态码；对接清单 |
| v1.0 | 初始版本，含 crypto、verify、加解密说明 |
