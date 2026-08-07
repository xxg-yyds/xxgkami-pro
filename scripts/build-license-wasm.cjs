const fs = require('fs')
const path = require('path')
const { spawnSync } = require('child_process')

const root = path.join(__dirname, '..')
const crateDir = path.join(root, 'wasm', 'license-core')
const pkgOutDir = path.join(root, 'src', 'wasm', 'pkg')
const publicOutDir = path.join(root, 'public', 'wasm')

function run(cmd, args, cwd) {
  const result = spawnSync(cmd, args, { cwd, stdio: 'inherit', shell: true })
  if (result.status !== 0) {
    process.exit(result.status ?? 1)
  }
}

function copyArtifacts(fromDir, toDir) {
  fs.mkdirSync(toDir, { recursive: true })
  for (const name of ['license_core_bg.wasm', 'license_core.js', 'license_core.d.ts']) {
    const src = path.join(fromDir, name)
    const dest = path.join(toDir, name)
    if (!fs.existsSync(src)) {
      console.error('[license-wasm] missing output:', src)
      process.exit(1)
    }
    fs.copyFileSync(src, dest)
  }
}

if (!fs.existsSync(crateDir)) {
  console.error('[license-wasm] missing crate:', crateDir)
  process.exit(1)
}

console.log('[license-wasm] building with wasm-pack...')
const wasmPackBin = path.join(root, 'node_modules', '.bin', process.platform === 'win32' ? 'wasm-pack.cmd' : 'wasm-pack')
const wasmPack = fs.existsSync(wasmPackBin) ? `"${wasmPackBin}"` : 'wasm-pack'
run(wasmPack, ['build', '--target', 'web', '--release', '--out-dir', 'pkg'], crateDir)

const pkgDir = path.join(crateDir, 'pkg')
copyArtifacts(pkgDir, pkgOutDir)
copyArtifacts(pkgDir, publicOutDir)

console.log('[license-wasm] copied to src/wasm/pkg/ and public/wasm/')
