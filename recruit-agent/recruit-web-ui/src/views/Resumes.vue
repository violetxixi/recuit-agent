<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">简历管理</h3>
      <span class="muted">共 {{ total }} 份</span>
    </div>
    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="候选人姓名" clearable style="width: 200px" @keyup.enter="search" />
      <el-select v-model="query.parseStatus" placeholder="解析状态" clearable style="width: 150px" @change="search">
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <el-button :disabled="!selectedIds.length" type="warning" :loading="batchLoading" @click="batchReparse">
        批量重新解析
      </el-button>
      <el-button @click="pickOcr">图片简历 OCR</el-button>
      <input ref="ocrInput" type="file" accept="image/*" style="display: none" @change="doOcr" />
    </div>

    <el-table :data="rows" v-loading="loading" border @selection-change="onSelectionChange">
      <el-table-column type="selection" width="46" />
      <el-table-column prop="candidateName" label="候选人" min-width="120" />
      <el-table-column prop="city" label="城市" width="100" />
      <el-table-column prop="jobIntention" label="求职意向" min-width="150" show-overflow-tooltip />
      <el-table-column prop="highestDegree" label="学历" width="90" />
      <el-table-column prop="yearsOfExperience" label="年限" width="80" />
      <el-table-column label="技能" min-width="160">
        <template #default="{ row }">
          <el-tag v-for="tag in row.skills || []" :key="tag" size="small" class="tag-item">{{ tag }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="parseStatus" label="解析状态" width="120">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.parseStatus)">{{ row.parseStatus }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="sourceType" label="来源" width="90" />
      <el-table-column prop="confidence" label="置信度" width="90" />
      <el-table-column prop="createTime" label="创建时间" width="165" />
      <el-table-column label="操作" width="190" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" :disabled="!row.mailId" @click="reparse(row)">重新解析</el-button>
          <el-button v-if="row.parseStatus === 'SUCCESS'" link type="success" @click="confirm(row)">确认</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pagination">
      <el-pagination
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>

    <el-drawer v-model="drawerVisible" title="简历详情" size="640px">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="候选人">{{ detail.name }}</el-descriptions-item>
          <el-descriptions-item label="手机">{{ detail.phoneMask || '-' }}</el-descriptions-item>
          <el-descriptions-item label="邮箱">{{ detail.emailMask || '-' }}</el-descriptions-item>
          <el-descriptions-item label="城市">{{ detail.city || '-' }}</el-descriptions-item>
          <el-descriptions-item label="学历">{{ detail.highestDegree || '-' }}</el-descriptions-item>
          <el-descriptions-item label="学校">{{ detail.school || '-' }}</el-descriptions-item>
          <el-descriptions-item label="求职意向">{{ detail.jobIntention || '-' }}</el-descriptions-item>
          <el-descriptions-item label="解析状态">{{ detail.parseStatus }}</el-descriptions-item>
          <el-descriptions-item label="模型">{{ detail.modelName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="提示词版本">{{ detail.promptVersion || '-' }}</el-descriptions-item>
        </el-descriptions>
        <div class="detail-block">
          <h4>技能</h4>
          <el-tag v-for="tag in detail.skills || []" :key="tag" size="small" class="tag-item">{{ tag }}</el-tag>
        </div>
        <div class="detail-block">
          <h4>工作经历</h4>
          <pre class="json-block">{{ formatJson(detail.work) }}</pre>
        </div>
        <div class="detail-block">
          <h4>项目经历</h4>
          <pre class="json-block">{{ formatJson(detail.project) }}</pre>
        </div>
        <div class="detail-block">
          <h4>原文</h4>
          <pre class="json-block">{{ detail.rawText || '（无原文）' }}</pre>
        </div>
      </template>
    </el-drawer>

    <el-dialog v-model="ocrVisible" title="OCR 识别结果" width="640px">
      <pre class="json-block">{{ ocrText || '（未识别到文本）' }}</pre>
      <template #footer>
        <el-button @click="ocrVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { resumeApi } from '../api'

const statusOptions = [
  { label: '待解析', value: 'PENDING' },
  { label: '解析中', value: 'PARSING' },
  { label: '解析成功', value: 'SUCCESS' },
  { label: '解析失败', value: 'FAILED' },
  { label: '人工录入', value: 'MANUAL' },
  { label: '已确认', value: 'CONFIRMED' },
  { label: '已被替代', value: 'SUPERSEDED' }
]

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const batchLoading = ref(false)
const selectedIds = ref([])
const query = reactive({ keyword: '', parseStatus: '', pageNum: 1, pageSize: 10 })
const drawerVisible = ref(false)
const detail = ref(null)
const ocrVisible = ref(false)
const ocrText = ref('')
const ocrInput = ref(null)

async function load() {
  loading.value = true
  try {
    const data = await resumeApi.page(query)
    rows.value = data.rows || []
    total.value = data.total || 0
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  query.keyword = ''
  query.parseStatus = ''
  query.pageNum = 1
  load()
}

function onSelectionChange(selection) {
  selectedIds.value = selection.map((item) => item.id)
}

async function openDetail(row) {
  detail.value = await resumeApi.detail(row.id)
  drawerVisible.value = true
}

async function reparse(row) {
  await resumeApi.reparse(row.id)
  ElMessage.success('已重新解析')
  load()
}

async function batchReparse() {
  try {
    await ElMessageBox.confirm(`确认重新解析选中的 ${selectedIds.value.length} 份简历？`, '批量重新解析', {
      type: 'warning'
    })
  } catch (e) {
    return
  }
  batchLoading.value = true
  try {
    const result = await resumeApi.batchReparse(selectedIds.value)
    ElMessage.success(`完成：成功 ${result.success}，失败 ${result.failed}`)
    load()
  } finally {
    batchLoading.value = false
  }
}

async function confirm(row) {
  await resumeApi.confirm(row.id)
  ElMessage.success('已确认')
  load()
}

function pickOcr() {
  ocrInput.value?.click()
}

async function doOcr(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) {
    return
  }
  const form = new FormData()
  form.append('file', file)
  try {
    const result = await resumeApi.ocr(form)
    ocrText.value = result.text || ''
    ocrVisible.value = true
  } catch (e) {
    ElMessage.error(e.message || 'OCR 识别失败')
  }
}

function statusTag(status) {
  if (status === 'SUCCESS' || status === 'CONFIRMED' || status === 'PARSED') return 'success'
  if (status === 'FAILED' || status === 'PARSE_FAILED') return 'danger'
  if (status === 'MANUAL') return 'warning'
  return 'info'
}

function formatJson(value) {
  if (!value) {
    return '[]'
  }
  try {
    return JSON.stringify(value, null, 2)
  } catch (e) {
    return String(value)
  }
}

onMounted(load)
</script>

<style scoped>
.tag-item {
  margin-right: 4px;
}
.detail-block {
  margin-top: 16px;
}
.json-block {
  white-space: pre-wrap;
  word-break: break-all;
  background: #f7f8fa;
  padding: 12px;
  border-radius: 6px;
  font-size: 12px;
  max-height: 260px;
  overflow: auto;
}
</style>
