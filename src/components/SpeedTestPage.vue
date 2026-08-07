<template>
  <div class="speedtest-page">
    <div class="page-header">
      <div>
        <h2 class="page-title">测速</h2>
        <p class="page-subtitle">
          后台每 10 分钟自动检测 Gitee、GitHub、授权站、官方网站的可访问性与延迟，绿色/黄色/红色代表延迟等级
        </p>
      </div>
      <button class="check-now-btn" @click="handleCheckNow" :disabled="checking">
        <span v-if="checking">检测中...</span>
        <span v-else>立即检测</span>
      </button>
    </div>

    <div class="legend">
      <span class="legend-item"><i class="dot dot-green"></i>正常（≤150ms）</span>
      <span class="legend-item"><i class="dot dot-yellow"></i>较慢（150~400ms）</span>
      <span class="legend-item"><i class="dot dot-red"></i>异常 / 超时 / 无法访问</span>
      <span class="legend-item"><i class="dot dot-gray"></i>暂无数据</span>
    </div>

    <div class="target-grid">
      <div v-for="item in latestList" :key="item.target_key" class="target-card">
        <div class="target-card-header">
          <div class="target-name-row">
            <i class="dot" :class="`dot-${item.rating}`"></i>
            <span class="target-name">{{ item.target_name }}</span>
            <span class="status-text" :class="`status-${item.rating}`">{{ statusLabel(item) }}</span>
          </div>
          <a class="target-url" :href="item.target_url" target="_blank" rel="noopener">{{ item.target_url }}</a>
        </div>

        <div class="target-metrics">
          <div class="metric">
            <span class="metric-value">{{ latencyText(item) }}</span>
            <span class="metric-label">当前延迟</span>
          </div>
          <div class="metric">
            <span class="metric-value metric-value--time">{{ item.check_time || '未检测过' }}</span>
            <span class="metric-label">最近检测时间</span>
          </div>
        </div>

        <div class="history-section">
          <div class="history-title">
            <span>检测历史</span>
            <span class="history-count" v-if="historyMap[item.target_key]?.length">
              最近 {{ historyMap[item.target_key].length }} 次
            </span>
          </div>
          <div class="history-strip" v-if="historyMap[item.target_key]?.length">
            <div
              v-for="(h, idx) in historyMap[item.target_key]"
              :key="idx"
              class="history-bar"
              :class="`bar-${h.rating}`"
              :title="historyTooltip(h)"
            ></div>
          </div>
          <div class="history-empty" v-else>暂无历史记录，等待下一次自动检测</div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onUnmounted } from 'vue'
import { speedTestApi } from '../services/api.js'
import { ElMessage } from 'element-plus'

const HISTORY_LIMIT = 144 // 每 10 分钟一次，144 条约覆盖最近 24 小时
const AUTO_REFRESH_MS = 60 * 1000

const latestList = ref([])
const historyMap = reactive({})
const checking = ref(false)
let refreshTimer = null

function statusLabel(item) {
  if (item.rating === 'unknown') return '未检测'
  if (item.status === 'timeout') return '超时'
  if (item.status === 'error') return '无法访问'
  if (item.rating === 'green') return '正常'
  if (item.rating === 'yellow') return '较慢'
  return '异常'
}

function latencyText(item) {
  if (item.status === 'success' && item.latency_ms != null) {
    return `${item.latency_ms} ms`
  }
  if (item.status === 'timeout') return '超时'
  if (item.status === 'error') return '无法访问'
  return '未检测'
}

function historyTooltip(h) {
  const latency = h.status === 'success' && h.latency_ms != null ? `${h.latency_ms} ms` : statusLabel(h)
  return `${h.check_time || ''}  ${latency}`
}

async function loadLatest() {
  try {
    const res = await speedTestApi.getLatest()
    if (res.success) {
      latestList.value = res.data || []
    }
  } catch (error) {
    console.error('加载测速最新状态失败:', error)
  }
}

async function loadHistory(targetKey) {
  try {
    const res = await speedTestApi.getHistory(targetKey, HISTORY_LIMIT)
    if (res.success) {
      historyMap[targetKey] = res.data || []
    }
  } catch (error) {
    console.error(`加载 ${targetKey} 历史记录失败:`, error)
  }
}

async function loadAll() {
  await loadLatest()
  await Promise.all(latestList.value.map((item) => loadHistory(item.target_key)))
}

async function handleCheckNow() {
  checking.value = true
  try {
    const res = await speedTestApi.checkNow()
    if (res.success) {
      latestList.value = res.data || []
      ElMessage.success('已完成一次检测')
      await Promise.all(latestList.value.map((item) => loadHistory(item.target_key)))
    } else {
      ElMessage.error(res.message || '检测失败')
    }
  } catch (error) {
    console.error('立即检测失败:', error)
    ElMessage.error(error.message || '检测失败')
  } finally {
    checking.value = false
  }
}

onMounted(() => {
  loadAll()
  refreshTimer = setInterval(loadAll, AUTO_REFRESH_MS)
})

onUnmounted(() => {
  if (refreshTimer) {
    clearInterval(refreshTimer)
    refreshTimer = null
  }
})
</script>

<style scoped>
.speedtest-page {
  width: 100%;
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 1rem;
  margin-bottom: 1.25rem;
}

.page-title {
  font-size: 1.5rem;
  font-weight: 700;
  color: #111827;
  margin-bottom: 0.5rem;
}

.page-subtitle {
  color: #6b7280;
  font-size: 0.9rem;
}

.check-now-btn {
  background: #4f46e5;
  color: white;
  border: none;
  padding: 0.65rem 1.5rem;
  border-radius: 6px;
  font-weight: 500;
  cursor: pointer;
  transition: background 0.2s;
  white-space: nowrap;
  flex-shrink: 0;
}

.check-now-btn:hover {
  background: #4338ca;
}

.check-now-btn:disabled {
  background: #a5b4fc;
  cursor: not-allowed;
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 1.25rem;
  background: white;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  padding: 0.85rem 1.25rem;
  margin-bottom: 1.5rem;
}

.legend-item {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  font-size: 0.82rem;
  color: #4b5563;
}

.dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  flex-shrink: 0;
}

.dot-green {
  background: #22c55e;
}

.dot-yellow {
  background: #f59e0b;
}

.dot-red {
  background: #ef4444;
}

.dot-gray,
.dot-unknown {
  background: #d1d5db;
}

.target-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(340px, 1fr));
  gap: 1.25rem;
}

.target-card {
  background: white;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  padding: 1.5rem;
}

.target-card-header {
  padding-bottom: 1rem;
  border-bottom: 1px solid #f3f4f6;
  margin-bottom: 1rem;
}

.target-name-row {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  margin-bottom: 0.4rem;
}

.target-name {
  font-size: 1.05rem;
  font-weight: 700;
  color: #111827;
}

.status-text {
  margin-left: auto;
  font-size: 0.78rem;
  font-weight: 600;
  padding: 0.15rem 0.6rem;
  border-radius: 10px;
  background: #f3f4f6;
  color: #6b7280;
}

.status-text.status-green {
  background: #dcfce7;
  color: #166534;
}

.status-text.status-yellow {
  background: #fef3c7;
  color: #92400e;
}

.status-text.status-red {
  background: #fee2e2;
  color: #991b1b;
}

.target-url {
  font-size: 0.8rem;
  color: #9ca3af;
  text-decoration: none;
  word-break: break-all;
}

.target-url:hover {
  color: #4f46e5;
  text-decoration: underline;
}

.target-metrics {
  display: flex;
  gap: 1.5rem;
  margin-bottom: 1.25rem;
}

.metric {
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
}

.metric-value {
  font-size: 1.4rem;
  font-weight: 700;
  color: #111827;
}

.metric-value--time {
  font-size: 0.9rem;
  font-weight: 500;
  color: #4b5563;
}

.metric-label {
  font-size: 0.75rem;
  color: #9ca3af;
}

.history-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 0.82rem;
  color: #6b7280;
  margin-bottom: 0.5rem;
}

.history-count {
  color: #9ca3af;
  font-size: 0.75rem;
}

.history-strip {
  display: flex;
  gap: 2px;
  height: 28px;
  align-items: stretch;
}

.history-bar {
  flex: 1 1 auto;
  min-width: 2px;
  border-radius: 2px;
  background: #d1d5db;
  cursor: pointer;
  transition: opacity 0.15s;
}

.history-bar:hover {
  opacity: 0.7;
}

.bar-green {
  background: #22c55e;
}

.bar-yellow {
  background: #f59e0b;
}

.bar-red {
  background: #ef4444;
}

.bar-unknown,
.bar-gray {
  background: #e5e7eb;
}

.history-empty {
  font-size: 0.8rem;
  color: #9ca3af;
  padding: 0.5rem 0;
}

@media (max-width: 768px) {
  .page-header {
    flex-direction: column;
  }

  .check-now-btn {
    align-self: flex-start;
  }
}
</style>
