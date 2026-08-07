# 邮件发送配置教程

本系统的**注册验证码**和**找回密码**邮件通过 [Resend](https://resend.com) API 发送，可在 Cloudflare Workers 上直接调用，无需 SMTP。

---

## 重要说明：Cloudflare Email Routing ≠ 发信服务

你在 Cloudflare DNS 里看到的这些记录：

| 类型 | 内容 | 作用 |
|------|------|------|
| MX | `route1/2/3.mx.cloudflare.net` | **收信**（Email Routing 转发到个人邮箱） |
| TXT SPF | `include:_spf.mx.cloudflare.net` | 仅用于 Cloudflare 收信路由 |
| TXT DKIM | `cf2024-1._domainkey` | Cloudflare 收信路由的 DKIM |

这些配置**只能接收/转发邮件**，**不能**让 Worker 或网站主动给用户发验证码。

要发注册/找回密码邮件，需要单独的**事务性邮件服务**（Transactional Email）。本项目使用 **Resend**。

---

## 你需要准备什么

| 项目 | 说明 |
|------|------|
| Resend 账号 | 免费版约 100 封/天，[注册](https://resend.com/signup) |
| 已解析到 Cloudflare 的域名 | 如 `xxgkami.com` |
| 发信地址 | 建议 `noreply@xxgkami.com` |
| API Key | Resend 控制台 → API Keys → Create |
| Worker Secrets | `RESEND_API_KEY`、`MAIL_FROM` |

---

## 第一步：注册 Resend 并添加域名

1. 登录 [Resend Dashboard](https://resend.com/domains)
2. 点击 **Add Domain**，输入 `xxgkami.com`
3. Resend 会给出需要添加的 DNS 记录，通常包括：
   - **DKIM**：若干条 `TXT` 记录（如 `resend._domainkey`）
   - **SPF/MX**（若 Resend 要求）：按控制台提示添加

4. 到 **Cloudflare → DNS → Records**，添加上述记录（Proxy 状态选 **DNS only / 仅 DNS**）

### SPF 合并（若已有 Cloudflare Email Routing 的 SPF）

当前根域名可能已有：

```txt
v=spf1 include:_spf.mx.cloudflare.net ~all
```

Resend 验证域名时可能要求加入 `include:amazonses.com` 或 Resend 提供的 include。合并示例：

```txt
v=spf1 include:_spf.mx.cloudflare.net include:amazonses.com ~all
```

> 具体以 Resend 控制台显示的 TXT 为准，**同一域名只能有一条 SPF**，需要合并而不是重复添加。

5. 在 Resend 控制台点击 **Verify**，等待 DNS 生效（通常几分钟到几小时）

---

## 第二步：创建 API Key

1. Resend → **API Keys** → **Create API Key**
2. 权限选 **Sending access**（或 Full access）
3. 复制 Key（形如 `re_xxxxxxxx`），**只显示一次**

---

## 第三步：配置后端环境变量

在 `backend/.env` 中添加：

```env
RESEND_API_KEY=re_你的密钥
MAIL_FROM=小小怪卡密 <noreply@xxgkami.com>
```

`MAIL_FROM` 格式：`显示名 <邮箱@已验证域名>`，邮箱必须使用已在 Resend 验证通过的域名。

### 上传到 Cloudflare Worker Secrets（生产环境必做）

```powershell
cd backend
npm run secrets:upload
```

或手动：

```powershell
cd backend
npx wrangler secret put RESEND_API_KEY
npx wrangler secret put MAIL_FROM
```

---

## 第四步：数据库迁移（生产 D1）

新增 `users.email` 字段和 `email_codes` 表，需对 Cloudflare D1 执行迁移：

```powershell
cd backend
node src/scripts/migrate-d1.js 005_email_auth.sql
```

本地 SQLite 开发：删除 `backend/data/app.db` 后重启，或手动执行 `migrations/005_email_auth.sql`。

---

## 第五步：部署

```powershell
cd backend
npm run deploy

cd ../frontend
npm run deploy:worker
```

---

## 开发阶段快速测试（未验证域名）

Resend 未验证域名前，只能发到**你在 Resend 注册时使用的邮箱**。

1. 在 `.env` 里临时设置：
   ```env
   MAIL_FROM=Onboarding <onboarding@resend.dev>
   ```
2. 注册/找回密码时，收件邮箱填你在 Resend 账号绑定的邮箱

验证域名并配置 `noreply@xxgkami.com` 后，再改回正式发信地址。

---

## 邮件模板说明

模板位于 `backend/src/email/templates.js`：

| 场景 | 函数 | 邮件标题 |
|------|------|----------|
| 注册 | `registerCodeEmail` | 【小小怪卡密系统 Pro】注册验证码 |
| 找回密码 | `resetPasswordEmail` | 【小小怪卡密系统 Pro】找回密码验证码 |

验证码为 **6 位数字**，**10 分钟**有效；同一邮箱 **60 秒**内不可重复发送。

修改品牌名、样式或文案时，直接编辑该文件后重新部署 backend 即可。

---

## API 接口

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/auth/send-register-code` | `{ email, username }` 发送注册验证码 |
| POST | `/api/auth/register` | `{ username, password, email, code }` 注册 |
| POST | `/api/auth/send-reset-code` | `{ email }` 发送找回密码验证码 |
| POST | `/api/auth/reset-password` | `{ email, code, password }` 重置密码 |

---

## 常见问题

### 1. 提示「邮件服务未配置：请设置 RESEND_API_KEY」

生产 Worker 未上传 `RESEND_API_KEY`，执行 `npm run secrets:upload`。

### 2. 提示「邮件发送失败: Domain not verified」

Resend 中域名未验证，或 `MAIL_FROM` 使用了未验证域名的邮箱。

### 3. 邮件进垃圾箱

- 确保 DKIM、SPF 在 Resend 中全部 **Verified**
- 发信地址使用 `noreply@你的域名`，避免用免费邮箱域名

### 4. 老用户没有邮箱，无法找回密码

找回密码依赖注册时绑定的邮箱。管理员可在后台为用户补录邮箱，或用户重新注册新账号。

### 5. 能否只用 Cloudflare 不发 Resend？

Cloudflare **Email Routing 不支持**从 Worker 主动发信。可选替代：SendGrid、Mailgun、Amazon SES 等，需自行改 `backend/src/email/send.js` 中的 API 调用。

---

## 配置检查清单

- [ ] Resend 账号已创建
- [ ] 域名 `xxgkami.com` 在 Resend 中 **Verified**
- [ ] Cloudflare DNS 已添加 Resend 要求的 DKIM/SPF
- [ ] `backend/.env` 已配置 `RESEND_API_KEY`、`MAIL_FROM`
- [ ] Worker Secrets 已上传（生产）
- [ ] D1 已执行 `005_email_auth.sql` 迁移
- [ ] Backend / Frontend 已重新部署
- [ ] 测试：注册页发送验证码 → 收信 → 完成注册
- [ ] 测试：找回密码页发送验证码 → 重置密码 → 登录
