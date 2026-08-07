<template>
  <div class="license-panel">
    <header v-if="!isAuthorized" class="license-panel-header">
      <h3>{{ title }}</h3>
    </header>

    <div v-if="isAuthorized && status" class="license-status is-valid">
      <div class="license-status-row">
        <span class="label">授权状态</span>
        <strong>{{ status.valid ? '已授权' : '未授权' }}</strong>
      </div>
      <div v-if="status.expiresAt" class="license-status-row">
        <span class="label">到期时间</span>
        <span>{{ formatDate(status.expiresAt) }}</span>
      </div>
      <div v-if="status.serverIp" class="license-status-row">
        <span class="label">绑定 IP</span>
        <code>{{ status.serverIp }}</code>
      </div>
      <div v-if="status.message" class="license-status-row">
        <span class="label">说明</span>
        <span>{{ status.message }}</span>
      </div>
    </div>

    <div v-if="isAuthorized && allowUnbind" class="license-unbind-row">
      <el-button type="danger" plain :loading="unbinding" @click="handleUnbind">
        解绑授权
      </el-button>
    </div>

    <template v-if="!isAuthorized">
      <el-form label-position="top" class="license-form" @submit.prevent>
        <el-form-item label="服务器 IP">
          <div class="license-ip-row">
            <el-input v-model="form.serverIp" placeholder="例如 101.201.236.197" />
            <el-button :loading="detectingIp" @click="detectIp">自动检测</el-button>
          </div>
        </el-form-item>
        <el-form-item label="授权码">
          <el-input v-model="form.code" placeholder="AAAA-BBBB-CCCC-DDDD" />
        </el-form-item>
        <el-form-item label="API Token">
          <el-input v-model="form.token" type="password" show-password placeholder="请输入 API Token" />
        </el-form-item>
      </el-form>

      <div class="license-actions">
        <el-button type="primary" :loading="verifying" @click="handleVerify">
          {{ verifying ? '验证中…' : '验证并激活' }}
        </el-button>
        <el-button v-if="allowSkip && !required" @click="$emit('skip')">稍后配置</el-button>
      </div>

      <p v-if="error" class="license-error">{{ error }}</p>
    </template>
  </div>
</template>

<script setup>
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  verifyAndPersistLicense,
  fetchServerIpHint,
  refreshLicenseState,
  normalizeLicenseCode,
  unbindLicense,
  isDecryptedLicenseValid
} from '../services/licenseService.js'

const props = defineProps({
  title: { type: String, default: '产品授权验证' },
  required: { type: Boolean, default: false },
  allowSkip: { type: Boolean, default: true },
  allowUnbind: { type: Boolean, default: true }
})

const emit = defineEmits(['verified', 'unbound', 'skip'])

const form = reactive({
  serverIp: '',
  code: '',
  token: ''
})
const verifying = ref(false)
const unbinding = ref(false)
const detectingIp = ref(false)
const error = ref('')
const status = ref(null)

const isAuthorized = computed(() => Boolean(status.value?.valid))

const formatDate = (v) => {
  if (!v) return '—'
  const d = new Date(v)
  return Number.isNaN(d.getTime()) ? v : d.toLocaleString()
}

const detectIp = async () => {
  detectingIp.value = true
  try {
    const ip = await fetchServerIpHint()
    if (ip) {
      form.serverIp = ip
      ElMessage.success(`已填入 IP：${ip}`)
    } else {
      ElMessage.warning('未能自动检测 IP，请手动填写')
    }
  } finally {
    detectingIp.value = false
  }
}

const handleVerify = async () => {
  error.value = ''
  if (!form.serverIp.trim() || !form.code.trim()) {
    error.value = '请填写服务器 IP 与授权码'
    return
  }
  if (!form.token.trim()) {
    error.value = '请填写 API Token'
    return
  }
  verifying.value = true
  try {
    form.code = await normalizeLicenseCode(form.code)
    const { decrypted, saved } = await verifyAndPersistLicense({
      serverIp: form.serverIp.trim(),
      code: form.code,
      token: form.token.trim(),
      mode: 'verify'
    })
    status.value = saved
    if (isDecryptedLicenseValid(decrypted)) {
      ElMessage.success(decrypted.message || '授权验证成功')
      emit('verified', saved)
    } else {
      error.value = decrypted.message || '授权无效'
      ElMessage.error(error.value)
    }
  } catch (e) {
    console.error('[license] 验证失败:', e)
    error.value = e?.message || String(e) || '授权验证失败'
    ElMessage.error(error.value)
  } finally {
    verifying.value = false
  }
}

const handleUnbind = async () => {
  try {
    await ElMessageBox.confirm(
      '解绑后本系统将失去授权，部分管理功能将不可用，需重新验证授权码才能恢复。确定解绑吗？',
      '解绑授权',
      {
        confirmButtonText: '确定解绑',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
  } catch {
    return
  }
  unbinding.value = true
  error.value = ''
  try {
    const cleared = await unbindLicense()
    status.value = cleared
    form.code = ''
    form.token = ''
    ElMessage.success('授权已解绑')
    emit('unbound', cleared)
  } catch (e) {
    ElMessage.error(e.message || '解绑失败')
  } finally {
    unbinding.value = false
  }
}

onMounted(async () => {
  status.value = await refreshLicenseState()
  if (status.value?.valid) {
    emit('verified', status.value)
    return
  }
  if (!form.serverIp && status.value?.serverIp) {
    form.serverIp = status.value.serverIp
  }
  if (!form.serverIp) {
    await detectIp()
  }
})
</script>

<style scoped>
.license-panel {
  border: 1px solid #e4e7ed;
  border-radius: 12px;
  padding: 20px;
  background: #fafcff;
}
.license-panel-header h3 {
  margin: 0 0 16px;
  font-size: 18px;
  color: #303133;
}
.license-status {
  margin-bottom: 0;
  padding: 12px 14px;
  border-radius: 8px;
  background: #fff;
  border: 1px solid #ebeef5;
}
.license-status.is-valid {
  border-color: #b3e19d;
  background: #f0f9eb;
}
.license-status.is-invalid {
  border-color: #fbc4c4;
  background: #fef0f0;
  margin-bottom: 16px;
}
.license-status-row {
  display: flex;
  gap: 12px;
  margin-bottom: 6px;
  font-size: 14px;
}
.license-status-row:last-child {
  margin-bottom: 0;
}
.license-status-row .label {
  min-width: 72px;
  color: #909399;
}
.license-ip-row {
  display: flex;
  gap: 8px;
  width: 100%;
}
.license-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 8px;
}
.license-error {
  margin-top: 12px;
  color: #f56c6c;
  font-size: 14px;
}
.license-unbind-row {
  margin-top: 12px;
}
</style>
