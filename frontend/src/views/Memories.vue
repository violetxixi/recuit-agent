<script setup lang="ts">
/**
 * 记忆管理页 —— 查看/修正/删除 Agent 自动记录的记忆。
 * <p>
 * 三层记忆（短期对话 / 长期偏好 / 关键信息）由对话链路自动捕获，
 * 这里提供人工兜底：修正错误记忆、删除噪声、标记重要记忆永久保留，
 * 以及一键导出 JSON 或清空全部记忆。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { clearMemories, deleteMemory, exportMemories, listMemories, updateMemory } from '@/api/memory'
import type { AgentMemoryItem } from '@/api/memory'

/** 记忆类型筛选项 */
const typeOptions = [
  { value: '', label: '全部类型' },
  { value: 'SHORT_TERM', label: '短期对话' },
  { value: 'LONG_TERM', label: '长期偏好' },
  { value: 'KEY_FACT', label: '关键信息' },
  { value: 'WORKING', label: '当前任务' },
]

/** 类型展示元信息（标签文案 + 颜色） */
const typeMeta: Record<string, { label: string; tag: 'info' | 'success' | 'warning' }> = {
  SHORT_TERM: { label: '短期对话', tag: 'info' },
  LONG_TERM: { label: '长期偏好', tag: 'success' },
  KEY_FACT: { label: '关键信息', tag: 'warning' },
  WORKING: { label: '当前任务', tag: 'primary' },
}

const loading = ref(false)
const records = ref<AgentMemoryItem[]>([])
const total = ref(0)
const query = reactive({ type: '', keyword: '', page: 1, size: 20 })

/** 编辑弹窗状态 */
const edit = reactive({
  visible: false,
  saving: false,
  form: { id: 0, content: '', importance: 3, permanent: 0 },
})

/** 拉取当前页记忆 */
async function load() {
  loading.value = true
  try {
    const res = await listMemories({
      type: query.type || undefined,
      keyword: query.keyword.trim() || undefined,
      page: query.page,
      size: query.size,
    })
    records.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch {
    // request.ts 已统一提示错误
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  query.type = ''
  query.keyword = ''
  query.page = 1
  load()
}

function onPageChange(page: number) {
  query.page = page
  load()
}

/** 打开编辑弹窗（回填当前值） */
function openEdit(row: AgentMemoryItem) {
  edit.form.id = row.id
  edit.form.content = row.content || ''
  edit.form.importance = row.importance ?? 2
  edit.form.permanent = row.permanent ?? 0
  edit.visible = true
}

/** 保存编辑：内容必填，重要度 1-5，永久保留影响是否参与 90 天清理 */
async function saveEdit() {
  const content = edit.form.content.trim()
  if (!content) {
    ElMessage.warning('记忆内容不能为空')
    return
  }
  edit.saving = true
  try {
    await updateMemory(edit.form.id, {
      content,
      importance: edit.form.importance,
      permanent: edit.form.permanent,
    })
    ElMessage.success('记忆已更新')
    edit.visible = false
    load()
  } catch {
    // request.ts 已统一提示错误
  } finally {
    edit.saving = false
  }
}

/** 删除单条记忆 */
async function remove(row: AgentMemoryItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除这条记忆？\n${row.content}`,
      '删除记忆',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return // 用户取消
  }
  try {
    await deleteMemory(row.id)
    ElMessage.success('已删除')
    // 删掉当前页最后一条时回到上一页
    if (records.value.length === 1 && query.page > 1) {
      query.page -= 1
    }
    load()
  } catch {
    // request.ts 已统一提示错误
  }
}

/** 导出全部记忆为 JSON 文件（本地生成，后端只返回数据） */
async function exportAll() {
  try {
    const res = await exportMemories()
    const data = res.data || []
    if (data.length === 0) {
      ElMessage.info('暂无可导出的记忆')
      return
    }
    const payload = {
      exportedAt: new Date().toISOString(),
      total: data.length,
      memories: data,
    }
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    const stamp = new Date().toISOString().slice(0, 19).replace(/[-:T]/g, '')
    link.href = url
    link.download = `agent-memories-${stamp}.json`
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
    ElMessage.success(`已导出 ${data.length} 条记忆`)
  } catch {
    // request.ts 已统一提示错误
  }
}

/** 清空全部记忆（含永久保留项，不可恢复） */
async function clearAll() {
  try {
    await ElMessageBox.confirm(
      '将删除全部记忆（包括标记为永久保留的条目），且不可恢复，确认清空？',
      '危险操作',
      { type: 'warning', confirmButtonText: '确认清空', cancelButtonText: '取消' },
    )
  } catch {
    return // 用户取消
  }
  try {
    const res = await clearMemories()
    ElMessage.success(`已清空 ${res.data ?? 0} 条记忆`)
    query.page = 1
    load()
  } catch {
    // request.ts 已统一提示错误
  }
}

/** 时间展示：去掉 ISO 的 T 与毫秒 */
function fmtTime(raw?: string | null): string {
  return raw ? raw.replace('T', ' ').slice(0, 19) : '—'
}

onMounted(load)
</script>

<template>
  <div class="memory-page">
    <!-- 页头：说明 + 全局操作 -->
    <div class="page-head">
      <div>
        <div class="page-title">记忆管理</div>
        <div class="page-desc">
          Agent 会自动记录对话上下文、你的偏好和关键信息，并在生成回复前参考这些记忆。
          可在此修正错误记忆、删除噪声，或标记重要记忆永久保留。
        </div>
      </div>
      <div class="head-actions">
        <el-button @click="exportAll">导出全部</el-button>
        <el-button type="danger" plain @click="clearAll">清空全部</el-button>
      </div>
    </div>

    <!-- 筛选栏 -->
    <div class="filter-bar">
      <el-select v-model="query.type" class="type-select" @change="search">
        <el-option v-for="opt in typeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
      </el-select>
      <el-input
        v-model="query.keyword"
        class="keyword-input"
        placeholder="搜索记忆内容或关键词"
        clearable
        @keyup.enter="search"
      />
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
    </div>

    <!-- 记忆列表 -->
    <el-table v-loading="loading" :data="records" class="memory-table" stripe>
      <el-table-column label="类型" width="110">
        <template #default="{ row }">
          <el-tag :type="typeMeta[row.memoryType]?.tag || 'info'" size="small" effect="plain">
            {{ typeMeta[row.memoryType]?.label || row.memoryType }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="记忆内容" prop="content" min-width="320" show-overflow-tooltip />
      <el-table-column label="重要度" width="150">
        <template #default="{ row }">
          <el-rate :model-value="row.importance || 0" disabled />
        </template>
      </el-table-column>
      <el-table-column label="保留" width="90">
        <template #default="{ row }">
          <el-tag :type="row.permanent === 1 ? 'success' : 'info'" size="small">
            {{ row.permanent === 1 ? '永久' : '临时' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="最近访问" width="170">
        <template #default="{ row }">{{ fmtTime(row.lastAccessTime) }}</template>
      </el-table-column>
      <el-table-column label="更新时间" width="170">
        <template #default="{ row }">{{ fmtTime(row.updateTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无记忆，先去「智能对话」聊几句吧" :image-size="80" />
      </template>
    </el-table>

    <!-- 分页 -->
    <div class="pager">
      <el-pagination
        :current-page="query.page"
        :page-size="query.size"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="onPageChange"
      />
    </div>

    <!-- 编辑弹窗 -->
    <el-dialog v-model="edit.visible" title="编辑记忆" width="560px">
      <el-form label-width="80px">
        <el-form-item label="内容">
          <el-input
            v-model="edit.form.content"
            type="textarea"
            :rows="5"
            maxlength="1000"
            show-word-limit
            placeholder="修正这条记忆的内容"
          />
        </el-form-item>
        <el-form-item label="重要度">
          <el-rate v-model="edit.form.importance" />
        </el-form-item>
        <el-form-item label="永久保留">
          <el-switch
            v-model="edit.form.permanent"
            :active-value="1"
            :inactive-value="0"
            active-text="永久"
            inactive-text="临时"
          />
          <span class="switch-tip">临时记忆 90 天未访问会被自动清理</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="edit.visible = false">取消</el-button>
        <el-button type="primary" :loading="edit.saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.memory-page { display: flex; flex-direction: column; gap: 12px; }
.page-head {
  display: flex; align-items: flex-start; justify-content: space-between; gap: 16px;
  background: #fff; border-radius: 8px; padding: 16px 20px;
}
.page-title { font-size: 18px; font-weight: 600; color: #303133; }
.page-desc { margin-top: 6px; font-size: 12px; line-height: 1.7; color: #909399; max-width: 720px; }
.head-actions { display: flex; gap: 8px; flex-shrink: 0; }
.filter-bar {
  display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
  background: #fff; border-radius: 8px; padding: 12px 16px;
}
.type-select { width: 140px; }
.keyword-input { width: 260px; }
.memory-table { background: #fff; border-radius: 8px; }
.pager { display: flex; justify-content: flex-end; }
.switch-tip { margin-left: 12px; font-size: 12px; color: #909399; }

@media (max-width: 768px) {
  .page-head { flex-direction: column; }
  .keyword-input { width: 100%; }
}
</style>
