# 授权 Wasm 模块构建说明

核心授权解密逻辑位于 `wasm/license-core/`（Rust），编译产物输出到 `public/wasm/`。

## 前置条件

1. 安装 [Rust](https://rustup.rs/)（国内建议用镜像，见下节）
2. 项目已安装 `wasm-pack`：`npm install`（devDependency）

## 国内镜像（任选其一）

### 1. RsProxy（推荐，Rust 官方生态代理，速度通常最快）

**PowerShell（当前终端生效）：**

```powershell
$env:RUSTUP_DIST_SERVER = "https://rsproxy.cn"
$env:RUSTUP_UPDATE_ROOT = "https://rsproxy.cn/rustup"
$env:Path = "$env:USERPROFILE\.cargo\bin;" + $env:Path
rustup toolchain install stable
rustup default stable
rustup target add wasm32-unknown-unknown
```

**Cargo 依赖镜像** — 写入 `%USERPROFILE%\.cargo\config.toml`：

```toml
[source.crates-io]
replace-with = "rsproxy-sparse"

[source.rsproxy-sparse]
registry = "sparse+https://rsproxy.cn/index/"

[net]
git-fetch-with-cli = true
```

安装器下载：https://rsproxy.cn/rustup-init.sh（Windows 用 https://rsproxy.cn/rustup-init.exe）

### 2. 清华大学

```powershell
$env:RUSTUP_DIST_SERVER = "https://mirrors.tuna.tsinghua.edu.cn/rustup"
$env:RUSTUP_UPDATE_ROOT = "https://mirrors.tuna.tsinghua.edu.cn/rustup/rustup"
rustup toolchain install stable
rustup default stable
rustup target add wasm32-unknown-unknown
```

Cargo：

```toml
[source.crates-io]
replace-with = "tuna"

[source.tuna]
registry = "sparse+https://mirrors.tuna.tsinghua.edu.cn/crates.io-index/"
```

### 3. 中国科学技术大学（USTC）

```powershell
$env:RUSTUP_DIST_SERVER = "https://mirrors.ustc.edu.cn/rust-static"
$env:RUSTUP_UPDATE_ROOT = "https://mirrors.ustc.edu.cn/rust-static/rustup"
rustup toolchain install stable
rustup default stable
rustup target add wasm32-unknown-unknown
```

Cargo：

```toml
[dist]
root = "https://mirrors.ustc.edu.cn/rust-static"

[source.crates-io]
replace-with = "ustc"

[source.ustc]
registry = "sparse+https://mirrors.ustc.edu.cn/crates.io-index/"
```

### 4. 上海交通大学（SJTUG）

```powershell
$env:RUSTUP_DIST_SERVER = "https://mirrors.sjtug.sjtu.edu.cn/rust-static"
$env:RUSTUP_UPDATE_ROOT = "https://mirrors.sjtug.sjtu.edu.cn/rust-static/rustup"
rustup toolchain install stable
rustup default stable
rustup target add wasm32-unknown-unknown
```

### 5. 阿里云（仅 Cargo crates，不含 rustup 工具链）

```toml
[source.crates-io]
replace-with = "aliyun"

[source.aliyun]
registry = "sparse+https://mirrors.aliyun.com/crates.io-index/"
```

### 切换镜像 / 修复半安装失败

若之前安装中断出现 `Missing manifest`，先清理再重装：

```powershell
rustup toolchain uninstall stable-x86_64-pc-windows-msvc
# 上面命令会提示确认，输入 y 回车
rustup toolchain install stable
rustup default stable
```

某个镜像慢或失败时，换另一个源重试即可；也可临时用官方源：

```powershell
$env:RUSTUP_DIST_SERVER = ""
$env:RUSTUP_UPDATE_ROOT = ""
rustup toolchain install stable
```

## 构建

```bash
npm run build:license-wasm
```

产物：

- `src/wasm/pkg/license_core_bg.wasm`（Vite 开发/构建 import 用）
- `src/wasm/pkg/license_core.js`
- `public/wasm/`（静态资源备份，Electron 等场景）

## 运行逻辑

- 前端 `src/wasm/licenseCoreLoader.js` **优先加载 Wasm**
- Wasm 不存在时（开发环境未编译）自动回退 `src/wasm/licenseCoreCrypto.js`（Web Crypto）
- **生产打包前务必执行 `npm run build:license-wasm`**

## 打包集成

```bash
npm run build:license-wasm
npm run build
```

Electron 打包同理，在 `build:electron:safe` 之前先构建 Wasm。

## 接口说明

见 `docs/OPEN_API.md` 与 `docs/DECRYPTION.md`。
