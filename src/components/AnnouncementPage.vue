<template>
  <div class="announcement-page">
    <div class="page-header">
      <h2 class="page-title">远程公告</h2>
      <p class="page-subtitle">编辑对外发布的公告内容，支持 Markdown 与插图，可配置接口返回格式并预览实际调用效果</p>
    </div>

    <div class="announcement-layout">
      <!-- 编辑区 -->
      <div class="announcement-card editor-card">
        <div class="status-section">
          <div class="status-info">
            <h3>启用公告</h3>
            <p class="status-desc">关闭后，对外接口仍可访问，但 enabled 为 false 且不返回标题/内容</p>
          </div>
          <label class="switch">
            <input type="checkbox" v-model="form.enabled">
            <span class="slider round"></span>
          </label>
        </div>

        <div class="form-section">
          <div class="form-group">
            <label>公告标题</label>
            <input type="text" v-model="form.title" maxlength="200" placeholder="请输入公告标题">
          </div>

          <div class="form-group">
            <div class="content-label-row">
              <label>公告内容（支持 Markdown 语法）</label>
              <div class="content-toolbar">
                <button type="button" class="btn-secondary btn-mini" @click="triggerImageUpload" :disabled="uploading">
                  <span v-if="uploading">上传中...</span>
                  <span v-else>插入图片</span>
                </button>
                <button type="button" class="btn-secondary btn-mini" @click="showPreview = !showPreview">
                  {{ showPreview ? '隐藏预览' : 'Markdown 预览' }}
                </button>
              </div>
              <input ref="imageInput" type="file" accept="image/png,image/jpeg,image/gif,image/webp" class="hidden-input" @change="handleImageSelected">
            </div>
            <textarea
              ref="contentTextarea"
              v-model="form.content"
              rows="12"
              placeholder="支持 Markdown：# 标题、**加粗**、- 列表、![图片](url) 等"
            ></textarea>
            <div v-if="showPreview" class="markdown-preview" v-html="renderedMarkdown"></div>
          </div>

          <div class="form-group">
            <label>接口返回格式</label>
            <div class="format-options">
              <label class="format-option" :class="{ active: form.responseFormat === 'json' }">
                <input type="radio" value="json" v-model="form.responseFormat">
                <span class="format-name">JSON</span>
                <span class="format-desc">结构化返回，含 title / content / enabled 等字段，适合程序解析</span>
              </label>
              <label class="format-option" :class="{ active: form.responseFormat === 'text' }">
                <input type="radio" value="text" v-model="form.responseFormat">
                <span class="format-name">纯文本 (TXT)</span>
                <span class="format-desc">直接返回「标题 + 内容」的纯文本，适合客户端直接展示</span>
              </label>
              <label class="format-option" :class="{ active: form.responseFormat === 'md' }">
                <input type="radio" value="md" v-model="form.responseFormat">
                <span class="format-name">Markdown (MD)</span>
                <span class="format-desc">返回「# 标题 + Markdown 正文」，适合客户端按 Markdown 语法直接渲染</span>
              </label>
            </div>
          </div>

          <div v-if="settings.updateTime" class="update-time-hint">最近更新时间：{{ settings.updateTime }}</div>

          <div class="form-actions">
            <button class="save-btn" @click="saveSettings" :disabled="loading">
              <span v-if="loading">保存中...</span>
              <span v-else>保存设置</span>
            </button>
          </div>
        </div>
      </div>

      <!-- 接口调用案例 -->
      <div class="announcement-card doc-card">
        <h3>接口调用案例</h3>
        <p class="doc-desc">其他系统/客户端可直接调用以下接口获取公告，无需鉴权。返回格式跟随左侧配置实时变化。</p>

        <div class="endpoint-box">
          <span class="method-badge get">GET</span>
          <code class="url">{{ publicEndpointUrl }}</code>
          <button type="button" class="btn-secondary btn-mini" @click="copyText(publicEndpointUrl)">复制</button>
        </div>

        <h4>cURL 示例</h4>
        <pre class="code-block">{{ curlExample }}</pre>

        <div class="preview-tabs">
          <button
            type="button"
            v-for="tab in ['json', 'text', 'md']"
            :key="tab"
            class="preview-tab"
            :class="{ active: previewTab === tab }"
            @click="previewTab = tab"
          >
            {{ previewTabLabel(tab) }}
            <span v-if="form.responseFormat === tab" class="current-format-badge">当前配置</span>
          </button>
        </div>

        <h4>当前内容下的实际返回内容</h4>
        <pre class="code-block">{{ localPreview }}</pre>
        <p class="doc-hint">以上内容根据当前编辑框的标题/正文/启用状态实时计算，保存后 <code class="url">{{ publicEndpointUrl }}</code> 接口将返回同样的内容。</p>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { marked } from 'marked'
import { announcementApi } from '../services/api.js'
import { copyToClipboard } from '../utils/clipboard.js'
import { ElMessage } from 'element-plus'

const loading = ref(false)
const uploading = ref(false)
const showPreview = ref(false)
const previewTab = ref('json')
const imageInput = ref(null)
const contentTextarea = ref(null)

const settings = reactive({ updateTime: '' })

const form = reactive({
  title: '',
  content: '',
  responseFormat: 'json',
  enabled: false
})

marked.setOptions({ breaks: true })

const renderedMarkdown = computed(() => {
  try {
    return marked.parse(form.content || '')
  } catch (e) {
    return '<p style="color:#ef4444">Markdown 解析出错</p>'
  }
})

/** 无需鉴权的对外只读接口地址，用于文档展示 */
const publicEndpointUrl = computed(() => {
  const origin = window.location.origin
  return `${origin}/api/announcement/public`
})

const curlExample = computed(() => {
  return `curl "${publicEndpointUrl.value}"\n\n# 也可通过 ?format= 临时覆盖返回格式（json、text 或 md）\ncurl "${publicEndpointUrl.value}?format=text"\ncurl "${publicEndpointUrl.value}?format=md"`
})

function previewTabLabel(tab) {
  if (tab === 'json') return 'JSON 返回示例'
  if (tab === 'text') return 'TXT 返回示例'
  return 'MD 返回示例'
}

/** 根据当前表单实时状态本地计算「若立即保存后接口会返回什么」，无需请求后端 */
const localPreview = computed(() => {
  const enabled = !!form.enabled
  if (previewTab.value === 'text' || previewTab.value === 'md') {
    if (!enabled) return '(空字符串：公告未启用)'
    const parts = []
    if (form.title) parts.push(previewTab.value === 'md' ? `# ${form.title}` : form.title)
    parts.push(form.content || '')
    return parts.join('\n\n')
  }
  const data = {
    success: true,
    enabled,
    title: enabled ? (form.title || null) : null,
    content: enabled ? (form.content || null) : null,
    format: 'markdown',
    updated_at: settings.updateTime || '(保存后生成)'
  }
  return JSON.stringify(data, null, 2)
})

async function loadSettings() {
  try {
    const res = await announcementApi.getSettings()
    if (res.success && res.data) {
      form.title = res.data.title || ''
      form.content = res.data.content || ''
      form.responseFormat = res.data.responseFormat || 'json'
      form.enabled = Boolean(res.data.enabled)
      settings.updateTime = res.data.updateTime || ''
      previewTab.value = form.responseFormat
    }
  } catch (error) {
    console.error('加载公告设置失败:', error)
    ElMessage.error('加载公告设置失败')
  }
}

async function saveSettings() {
  loading.value = true
  try {
    const res = await announcementApi.saveSettings({
      title: form.title,
      content: form.content,
      responseFormat: form.responseFormat,
      enabled: form.enabled
    })
    if (res.success) {
      ElMessage.success('保存成功')
      if (res.data) {
        settings.updateTime = res.data.updateTime || ''
      }
    } else {
      ElMessage.error(res.message || '保存失败')
    }
  } catch (error) {
    console.error('保存公告失败:', error)
    ElMessage.error(error.message || '保存失败')
  } finally {
    loading.value = false
  }
}

function triggerImageUpload() {
  imageInput.value?.click()
}

async function handleImageSelected(event) {
  const file = event.target.files?.[0]
  if (!file) return
  uploading.value = true
  try {
    const res = await announcementApi.uploadImage(file)
    if (res.success && res.data?.url) {
      insertAtCursor(`![图片](${res.data.url})`)
      ElMessage.success('图片上传成功，已插入正文')
    } else {
      ElMessage.error(res.message || '图片上传失败')
    }
  } catch (error) {
    console.error('图片上传失败:', error)
    ElMessage.error(error.message || '图片上传失败')
  } finally {
    uploading.value = false
    event.target.value = ''
  }
}

function insertAtCursor(text) {
  const textarea = contentTextarea.value
  if (!textarea) {
    form.content = `${form.content || ''}\n${text}\n`
    return
  }
  const start = textarea.selectionStart ?? form.content.length
  const end = textarea.selectionEnd ?? form.content.length
  const before = form.content.slice(0, start)
  const after = form.content.slice(end)
  form.content = `${before}\n${text}\n${after}`
}

async function copyText(text) {
  const ok = await copyToClipboard(text)
  ElMessage[ok ? 'success' : 'error'](ok ? '已复制' : '复制失败')
}

onMounted(() => {
  loadSettings()
})
</script>

<style scoped>
.announcement-page {
  width: 100%;
}

.page-header {
  margin-bottom: 2rem;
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

.announcement-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 1fr);
  gap: 1.5rem;
  align-items: start;
}

@media (max-width: 1200px) {
  .announcement-layout {
    grid-template-columns: 1fr;
  }
}

.announcement-card {
  background: white;
  border-radius: 8px;
  border: 1px solid #e5e7eb;
  padding: 2rem;
}

.announcement-card h3 {
  font-size: 1.1rem;
  color: #111827;
  margin: 0 0 0.5rem;
}

.doc-desc {
  color: #6b7280;
  font-size: 0.9rem;
  margin: 0 0 1.25rem;
}

.status-section {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-bottom: 2rem;
  border-bottom: 1px solid #e5e7eb;
  margin-bottom: 2rem;
}

.status-info h3 {
  font-size: 1.1rem;
  color: #111827;
  margin-bottom: 0.5rem;
}

.status-desc {
  color: #6b7280;
  font-size: 0.9rem;
}

.switch {
  position: relative;
  display: inline-block;
  width: 60px;
  height: 34px;
  flex-shrink: 0;
}

.switch input {
  opacity: 0;
  width: 0;
  height: 0;
}

.slider {
  position: absolute;
  cursor: pointer;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background-color: #ccc;
  transition: .4s;
}

.slider:before {
  position: absolute;
  content: "";
  height: 26px;
  width: 26px;
  left: 4px;
  bottom: 4px;
  background-color: white;
  transition: .4s;
}

input:checked + .slider {
  background-color: #4f46e5;
}

input:checked + .slider:before {
  transform: translateX(26px);
}

.slider.round {
  border-radius: 34px;
}

.slider.round:before {
  border-radius: 50%;
}

.form-group {
  margin-bottom: 1.5rem;
}

.form-group label {
  display: block;
  font-weight: 500;
  color: #374151;
  margin-bottom: 0.5rem;
}

.content-label-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.content-label-row label {
  margin-bottom: 0;
}

.content-toolbar {
  display: flex;
  gap: 0.5rem;
}

.hidden-input {
  display: none;
}

.form-group textarea,
.form-group input[type="text"] {
  width: 100%;
  padding: 0.75rem;
  border: 1px solid #d1d5db;
  border-radius: 4px;
  font-size: 0.95rem;
  transition: border-color 0.2s;
  color: #111827;
  background-color: #fff;
}

.form-group textarea {
  font-family: 'Consolas', 'Monaco', monospace;
  margin-top: 0.5rem;
}

.form-group textarea:focus,
.form-group input:focus {
  outline: none;
  border-color: #4f46e5;
  box-shadow: 0 0 0 3px rgba(79, 70, 229, 0.1);
}

.markdown-preview {
  margin-top: 0.75rem;
  padding: 1rem;
  border: 1px dashed #d1d5db;
  border-radius: 6px;
  background: #f9fafb;
  color: #111827;
  line-height: 1.7;
  max-height: 360px;
  overflow-y: auto;
}

.markdown-preview :deep(img) {
  max-width: 100%;
  border-radius: 4px;
}

.markdown-preview :deep(pre) {
  background: #1e293b;
  color: #e2e8f0;
  padding: 0.75rem;
  border-radius: 4px;
  overflow-x: auto;
}

.format-options {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.format-option {
  display: flex;
  flex-direction: column;
  gap: 0.15rem;
  padding: 0.85rem 1rem;
  border: 1px solid #d1d5db;
  border-radius: 6px;
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s;
}

.format-option input {
  margin-right: 0.4rem;
}

.format-option.active {
  border-color: #4f46e5;
  background: #eef2ff;
}

.format-name {
  font-weight: 600;
  color: #111827;
}

.format-desc {
  font-size: 0.82rem;
  color: #6b7280;
  margin-left: 1.4rem;
}

.update-time-hint {
  font-size: 0.85rem;
  color: #9ca3af;
  margin-bottom: 1rem;
}

.form-actions {
  margin-top: 2rem;
  display: flex;
  justify-content: flex-end;
}

.save-btn {
  background: #4f46e5;
  color: white;
  border: none;
  padding: 0.75rem 2rem;
  border-radius: 4px;
  font-weight: 500;
  cursor: pointer;
  transition: background 0.2s;
}

.save-btn:hover {
  background: #4338ca;
}

.save-btn:disabled {
  background: #a5b4fc;
  cursor: not-allowed;
}

.btn-secondary {
  background: #f3f4f6;
  color: #374151;
  border: 1px solid #d1d5db;
  border-radius: 4px;
  cursor: pointer;
  transition: background 0.2s;
}

.btn-secondary:hover {
  background: #e5e7eb;
}

.btn-secondary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.btn-mini {
  padding: 0.35rem 0.75rem;
  font-size: 0.82rem;
}

.endpoint-box {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 1rem;
  display: flex;
  align-items: center;
  gap: 0.8rem;
  margin: 1rem 0;
}

.method-badge {
  padding: 0.2rem 0.5rem;
  border-radius: 4px;
  font-size: 0.75rem;
  font-weight: bold;
  text-transform: uppercase;
}

.method-badge.get {
  background: #dcfce7;
  color: #166534;
}

.url {
  font-family: monospace;
  color: #475569;
  font-size: 0.9rem;
  word-break: break-all;
}

.doc-card h4 {
  margin: 1.25rem 0 0.65rem;
  font-size: 0.95rem;
  color: #374151;
}

.code-block {
  background: #1e293b;
  color: #e2e8f0;
  padding: 1rem;
  border-radius: 6px;
  overflow-x: auto;
  font-family: monospace;
  font-size: 0.85rem;
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.preview-tabs {
  display: flex;
  gap: 0.5rem;
  margin-top: 1.25rem;
}

.preview-tab {
  padding: 0.5rem 1rem;
  border: 1px solid #d1d5db;
  border-radius: 6px 6px 0 0;
  background: #f9fafb;
  color: #6b7280;
  cursor: pointer;
  font-size: 0.85rem;
  display: flex;
  align-items: center;
  gap: 0.4rem;
}

.preview-tab.active {
  background: #1e293b;
  color: #fff;
  border-color: #1e293b;
}

.current-format-badge {
  font-size: 0.7rem;
  background: #4f46e5;
  color: white;
  padding: 0.1rem 0.4rem;
  border-radius: 10px;
}

.doc-hint {
  margin-top: 0.75rem;
  font-size: 0.82rem;
  color: #9ca3af;
}
</style>
