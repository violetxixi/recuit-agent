<script setup lang="ts">
/**
 * 邮件分类与人工审核页。
 * <p>
 * 数据来源：邮件同步完成后，后端自动对新增邮件做「规则预筛 + LLM 判定」；
 * 置信度不足或模型无法判定时进入「待人工审核」队列，在本页确认是简历 / 非简历。
 * 审核结果会写回分类表并回流为标注数据，用于后续优化分类准确率。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  backfillClassifications, getClassificationDetail, getClassifyStats, listClassifications, reviewClassification,
} from '@/api/mailClassify'
import type { ClassificationDetail, ClassificationRecord, ClassifyStats } from '@/api/mailClassify'

// ==================== 统计 ====================
const stats = ref<ClassifyStats | null>(null)

// ==================== 列表 ====================
const records = ref<ClassificationRecord[]>([])
const loading = ref(false)
const status = ref('PENDING_REVIEW')
const page = ref(1)
const size = ref(20)
const total = ref(0)

// ==================== 详情抽屉 ====================
const drawer = reactive({
  visible: false,
  loading: false,
  data: null as ClassificationDetail | null,
})

// ==================== 数据加载 ====================
async function loadStats() {
  try {
    const res = await getClassifyStats()
    stats.value = res.data || null
  } catch {
    /* request.ts 已统一提示 */
  }
}

async function loadRecords() {
  loading.value = true
  try {
    const res = await listClassifications({
      status: status.value || undefined,
      page: page.value,
      size: size.value,
    })
    records.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    loading.value = false
  }
}

async function refreshAll() {
  await Promise.all([loadStats(), loadRecords()])
}

/** 回溯补偿：补分类历史邮件 + 重试未导入的简历 */
async function handleBackfill() {
  try {
    await ElMessageBox.confirm(
      '将为尚未分类的历史邮件补做分类，并重试已判定为简历但未导入的记录。该操作在后台异步执行，是否继续？',
      '回溯处理',
      { type: 'warning' },
    )
  } catch {
    return
  }
  const res = await backfillClassifications()
  const data = res.data
  ElMessage.success(
    `已提交：补分类 ${data?.newlyClassified ?? 0} 封，重试导入 ${data?.importRetried ?? 0} 条`
      + (data?.rejected ? `，队列繁忙 ${data.rejected} 封已转人工审核` : ''),
  )
  await refreshAll()
}

function handleStatusChange() {
  page.value = 1
  loadRecords()
}

function handleSizeChange() {
  page.value = 1
  loadRecords()
}

// ==================== 详情 / 审核 ====================
async function openDetail(row: ClassificationRecord) {
  drawer.visible = true
  drawer.loading = true
  drawer.data = null
  try {
    const res = await getClassificationDetail(row.id)
    drawer.data = res.data
  } finally {
    drawer.loading = false
  }
}

async function handleReview(isResume: boolean) {
  const data = drawer.data
  if (!data) return
  try {
    await ElMessageBox.confirm(
      `确认将该邮件标记为「${isResume ? '简历' : '非简历'}」？审核结果会回流为标注数据。`,
      '审核确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    const res = await reviewClassification(data.id, isResume)
    drawer.data = res.data
    ElMessage.success('审核完成')
    await refreshAll()
  } catch {
    /* request.ts 已提示 */
  }
}

// ==================== 展示辅助 ====================
function fmt(value?: string | null) {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 19)
}

function percent(value?: number | null) {
  if (value == null) return '—'
  return `${(value * 100).toFixed(1)}%`
}

function confidenceType(value?: number | null): 'success' | 'warning' | 'danger' | 'info' {
  if (value == null) return 'info'
  if (value >= 0.75) return 'success'
  if (value >= 0.5) return 'warning'
  return 'danger'
}

function statusText(value?: string) {
  switch (value) {
    case 'AUTO_APPROVED': return '自动通过'
    case 'PENDING_REVIEW': return '待人工审核'
    case 'MANUAL_APPROVED': return '人工确认简历'
    case 'MANUAL_REJECTED': return '人工确认非简历'
    default: return value || '—'
  }
}

function statusType(value?: string): 'success' | 'warning' | 'danger' | 'info' {
  switch (value) {
    case 'AUTO_APPROVED': return 'success'
    case 'PENDING_REVIEW': return 'warning'
    case 'MANUAL_APPROVED': return 'success'
    case 'MANUAL_REJECTED': return 'info'
    default: return 'info'
  }
}

function importStatusText(value?: string) {
  switch (value) {
    case 'IMPORTED': return '已导入简历'
    case 'SKIPPED': return '已跳过'
    case 'FAILED': return '导入失败'
    case 'NOT_IMPORTED': return '未导入'
    default: return value || '未导入'
  }
}

function importStatusType(value?: string): 'success' | 'warning' | 'danger' | 'info' {
  switch (value) {
    case 'IMPORTED': return 'success'
    case 'FAILED': return 'danger'
    case 'SKIPPED': return 'warning'
    default: return 'info'
  }
}

function labelText(value?: number | null) {
  if (value == null) return '无法判定'
  return value === 1 ? '简历' : '非简历'
}

function sourceText(value?: string) {
  switch (value) {
    case 'RULE': return '规则预筛'
    case 'LLM': return 'AI 模型'
    case 'NONE': return '降级处理'
    default: return value || '—'
  }
}

/** matchedRules 是 JSON 数组字符串，解析失败时原样展示 */
function parseRules(value?: string | null): string[] {
  if (!value) return []
  try {
    const parsed = JSON.parse(value)
    return Array.isArray(parsed) ? parsed.map((item) => String(item)) : [value]
  } catch {
    return [value]
  }
}

onMounted(refreshAll)
</script>

<template>
  <div class="page-header">
    <h3>邮件分类</h3>
  </div>

  <!-- 效果统计 -->
  <el-row :gutter="12" class="stats-row">
    <el-col :span="4">
      <el-card shadow="never" class="stat-card">
        <div class="stat-value">{{ stats?.total ?? 0 }}</div>
        <div class="stat-label">分类总数</div>
      </el-card>
    </el-col>
    <el-col :span="4">
      <el-card shadow="never" class="stat-card">
        <div class="stat-value success">{{ stats?.autoApproved ?? 0 }}</div>
        <div class="stat-label">自动通过</div>
      </el-card>
    </el-col>
    <el-col :span="4">
      <el-card shadow="never" class="stat-card">
        <div class="stat-value warning">{{ stats?.pendingReview ?? 0 }}</div>
        <div class="stat-label">待人工审核</div>
      </el-card>
    </el-col>
    <el-col :span="4">
      <el-card shadow="never" class="stat-card">
        <div class="stat-value">{{ stats?.manualReviewed ?? 0 }}</div>
        <div class="stat-label">已人工审核</div>
      </el-card>
    </el-col>
    <el-col :span="4">
      <el-card shadow="never" class="stat-card">
        <div class="stat-value">{{ stats?.resumeCount ?? 0 }}</div>
        <div class="stat-label">简历邮件</div>
      </el-card>
    </el-col>
    <el-col :span="4">
      <el-card shadow="never" class="stat-card">
        <div class="stat-value">
          {{ stats?.autoAccuracy == null ? '—' : percent(stats.autoAccuracy) }}
        </div>
        <div class="stat-label">
          自动分类准确率<template v-if="stats?.accuracySample">（{{ stats.accuracySample }} 样本）</template>
        </div>
      </el-card>
    </el-col>
  </el-row>

  <el-card shadow="never">
    <template #header>
      <div class="card-title header-wrap">
        <span>分类记录</span>
        <div class="toolbar">
          <el-select v-model="status" style="width: 160px" @change="handleStatusChange">
            <el-option label="待人工审核" value="PENDING_REVIEW" />
            <el-option label="自动通过" value="AUTO_APPROVED" />
            <el-option label="人工确认简历" value="MANUAL_APPROVED" />
            <el-option label="人工确认非简历" value="MANUAL_REJECTED" />
            <el-option label="全部" value="" />
          </el-select>
          <el-button @click="refreshAll">刷新</el-button>
          <el-button type="primary" plain @click="handleBackfill">回溯补分类/补导入</el-button>
        </div>
      </div>
    </template>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="tips"
      title="邮件同步完成后会自动分类；置信度不足或模型无法判定时进入待人工审核，审核结果将作为标注数据回流。"
    />

    <el-table v-loading="loading" :data="records" border @row-dblclick="openDetail">
      <el-table-column label="主题" min-width="240" show-overflow-tooltip>
        <template #default="{ row }">{{ row.subject || '（无主题）' }}</template>
      </el-table-column>
      <el-table-column label="发件人" min-width="170" show-overflow-tooltip>
        <template #default="{ row }">{{ row.fromName || row.fromAddr || '—' }}</template>
      </el-table-column>
      <el-table-column label="附件" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.attachmentNames || '—' }}</template>
      </el-table-column>
      <el-table-column label="置信度" width="100" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="confidenceType(row.confidence)">
            {{ percent(row.confidence) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="判定来源" width="100" align="center">
        <template #default="{ row }">{{ sourceText(row.judgeSource) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="130" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="简历导入" width="120" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="importStatusType(row.importStatus)">
            {{ importStatusText(row.importStatus) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="分类时间" width="170">
        <template #default="{ row }">{{ fmt(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">
            {{ row.status === 'PENDING_REVIEW' ? '审核' : '查看' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        background
        layout="total, prev, pager, next, sizes"
        :total="total"
        :page-sizes="[10, 20, 50, 100]"
        @current-change="loadRecords"
        @size-change="handleSizeChange"
      />
    </div>
  </el-card>

  <!-- 详情 / 审核抽屉 -->
  <el-drawer
    v-model="drawer.visible"
    :title="drawer.data?.subject || '分类详情'"
    size="55%"
  >
    <div v-loading="drawer.loading" class="detail-wrap">
      <template v-if="drawer.data">
        <el-descriptions title="分类结果" :column="2" border>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="statusType(drawer.data.status)">
              {{ statusText(drawer.data.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="最终结果">
            {{ labelText(drawer.data.isResume) }}
          </el-descriptions-item>
          <el-descriptions-item label="AI 初步判定">
            {{ labelText(drawer.data.aiIsResume) }}
          </el-descriptions-item>
          <el-descriptions-item label="置信度">
            <el-tag size="small" :type="confidenceType(drawer.data.confidence)">
              {{ percent(drawer.data.confidence) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="判定来源">
            {{ sourceText(drawer.data.judgeSource) }}
          </el-descriptions-item>
          <el-descriptions-item label="使用模型">
            {{ drawer.data.modelId || '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="分类耗时">
            {{ drawer.data.costMs != null ? drawer.data.costMs + ' ms' : '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="简历导入">
            <el-tag size="small" :type="importStatusType(drawer.data.importStatus)">
              {{ importStatusText(drawer.data.importStatus) }}
            </el-tag>
            <span v-if="drawer.data.resumeId" class="import-resume-id">（简历 id：{{ drawer.data.resumeId }}）</span>
          </el-descriptions-item>
          <el-descriptions-item v-if="drawer.data.importError" label="导入说明">
            {{ drawer.data.importError }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="section-label">判定依据</div>
        <div class="reason">{{ drawer.data.reason || '—' }}</div>
        <div v-if="parseRules(drawer.data.matchedRules).length" class="rules">
          <el-tag
            v-for="(rule, index) in parseRules(drawer.data.matchedRules)"
            :key="index"
            size="small"
            type="info"
            class="rule-tag"
          >
            {{ rule }}
          </el-tag>
        </div>

        <div class="section-label">邮件信息</div>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="发件人">
            {{ drawer.data.fromName || '—' }}
            <span v-if="drawer.data.fromAddr" class="sub">（{{ drawer.data.fromAddr }}）</span>
          </el-descriptions-item>
          <el-descriptions-item label="收件人">{{ drawer.data.toAddr || '—' }}</el-descriptions-item>
          <el-descriptions-item label="所属邮箱">{{ drawer.data.mailboxEmail || '—' }}</el-descriptions-item>
          <el-descriptions-item label="发送时间">{{ fmt(drawer.data.sentAt) }}</el-descriptions-item>
          <el-descriptions-item label="附件">{{ drawer.data.attachmentNames || '无' }}</el-descriptions-item>
        </el-descriptions>

        <div class="section-label">正文</div>
        <pre class="mail-body">{{ drawer.data.body || '（无正文）' }}</pre>
      </template>
    </div>

    <template v-if="drawer.data?.status === 'PENDING_REVIEW'" #footer>
      <el-button type="success" @click="handleReview(true)">确认简历</el-button>
      <el-button type="danger" @click="handleReview(false)">确认非简历</el-button>
    </template>
  </el-drawer>
</template>

<style scoped>
.stats-row {
  margin-bottom: 12px;
}
.stat-card {
  text-align: center;
}
.stat-value {
  font-size: 22px;
  font-weight: 600;
  line-height: 1.4;
}
.stat-value.success { color: #67c23a; }
.stat-value.warning { color: #e6a23c; }
.stat-label {
  font-size: 12px;
  color: #909399;
  margin-top: 4px;
}
.card-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}
.header-wrap {
  flex-wrap: wrap;
  gap: 8px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}
.tips {
  margin-bottom: 12px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
.detail-wrap {
  min-height: 200px;
}
.section-label {
  margin: 18px 0 8px;
  font-weight: 600;
}
.reason {
  padding: 10px 12px;
  background: #f5f7fa;
  border-radius: 6px;
  line-height: 1.6;
  word-break: break-word;
}
.rules {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.sub {
  color: #909399;
}
.mail-body {
  margin: 0;
  padding: 12px;
  background: #f5f7fa;
  border-radius: 6px;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
  line-height: 1.6;
  max-height: 50vh;
  overflow: auto;
}
</style>
