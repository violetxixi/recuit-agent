<script setup lang="ts">
/**
 * AI 面试邀约页。
 * 功能：
 * 1) 维护自动邀约开关与触发分数线（默认 85 分）；
 * 2) 查看邀约列表并实时刷新状态；
 * 3) 详情里查看候选时间段、确认结果、会议链接、失败原因与全链路操作日志；
 * 4) 支持重发邮件、取消邀约、失败重试。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  cancelInterview,
  getInterview,
  getInterviewSetting,
  listInterviewLogs,
  listInterviews,
  resendInterview,
  retryInterview,
  updateInterviewSetting,
} from '@/api/interviews'
import type { InterviewInvitation, InterviewLog, InterviewSetting } from '@/api/interviews'

const setting = ref<InterviewSetting>({ autoInviteEnabled: true, scoreThreshold: 85 })
const savingSetting = ref(false)

const loading = ref(false)
const list = ref<InterviewInvitation[]>([])
const statusFilter = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<InterviewInvitation | null>(null)
const logs = ref<InterviewLog[]>([])

/** 状态展示映射 */
const STATUS_META: Record<string, { label: string; type: 'success' | 'warning' | 'info' | 'danger' | 'primary' }> = {
  PENDING_CONFIRM: { label: '待确认', type: 'warning' },
  CONFIRMED: { label: '已确认', type: 'primary' },
  MEETING_CREATED: { label: '会议已创建', type: 'success' },
  REJECTED: { label: '候选人已拒绝', type: 'info' },
  EXPIRED: { label: '已过期', type: 'info' },
  CANCELLED: { label: '已取消', type: 'info' },
  FAILED: { label: '处理失败', type: 'danger' },
}

/** 操作日志动作映射 */
const ACTION_LABEL: Record<string, string> = {
  INVITE_CREATED: '创建邀约',
  INVITE_SENT: '邀约邮件已发送',
  INVITE_RESENT: '邀约邮件重发',
  CONFIRMED: '候选人确认',
  REJECTED: '候选人拒绝',
  MEETING_CREATED: '会议已创建',
  REMINDER_SENT: '会议提醒已发送',
  RETRY: '失败重试',
  FAILED: '执行失败',
  CANCELLED: '邀约取消',
  EXPIRED: '邀约过期',
}

function statusLabel(status: string) {
  return STATUS_META[status]?.label || status
}

function statusType(status: string) {
  return STATUS_META[status]?.type || 'info'
}

function actionLabel(action: string) {
  return ACTION_LABEL[action] || action
}

function canResend(row: InterviewInvitation) {
  return row.status === 'PENDING_CONFIRM'
}

function canCancel(row: InterviewInvitation) {
  return row.status === 'PENDING_CONFIRM' || row.status === 'CONFIRMED'
}

function canRetry(row: InterviewInvitation) {
  return row.status === 'FAILED'
}

async function loadSetting() {
  const res = await getInterviewSetting()
  if (res.data) {
    setting.value = res.data
  }
}

async function saveSetting() {
  savingSetting.value = true
  try {
    const res = await updateInterviewSetting(setting.value)
    if (res.data) {
      setting.value = res.data
    }
    ElMessage.success('邀约设置已保存')
  } finally {
    savingSetting.value = false
  }
}

async function loadList() {
  loading.value = true
  try {
    const res = await listInterviews({
      status: statusFilter.value || undefined,
      page: page.value,
      size: size.value,
    })
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    loading.value = false
  }
}

function onFilterChange() {
  page.value = 1
  loadList()
}

function onPageChange(p: number) {
  page.value = p
  loadList()
}

function onSizeChange(s: number) {
  size.value = s
  page.value = 1
  loadList()
}

async function openDetail(row: InterviewInvitation) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  logs.value = []
  try {
    const [detailRes, logRes] = await Promise.all([getInterview(row.id), listInterviewLogs(row.id)])
    detail.value = detailRes.data
    logs.value = logRes.data || []
  } finally {
    detailLoading.value = false
  }
}

async function resend(row: InterviewInvitation) {
  try {
    await ElMessageBox.confirm(`确认重新发送「${row.jdTitle || '该岗位'}」的面试邀约邮件？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  await resendInterview(row.id)
  ElMessage.success('邀约邮件已重新发送')
  await loadList()
}

async function cancel(row: InterviewInvitation) {
  try {
    await ElMessageBox.confirm(`确认取消「${row.candidateName || row.candidateEmail}」的面试邀约？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  await cancelInterview(row.id)
  ElMessage.success('邀约已取消')
  await loadList()
}

async function retry(row: InterviewInvitation) {
  try {
    await ElMessageBox.confirm('重试会立即重新排队会议创建与提醒任务，确认继续？', '提示', { type: 'warning' })
  } catch {
    return
  }
  await retryInterview(row.id)
  ElMessage.success('已重新排队，请稍后刷新查看结果')
  await loadList()
}

onMounted(async () => {
  await loadSetting()
  await loadList()
})
</script>

<template>
  <div class="page">
    <!-- 邀约设置：自动开关 + 触发分数线 -->
    <el-card class="setting-card" shadow="never">
      <div class="setting-line">
        <span class="setting-title">AI 面试邀约</span>
        <el-switch
          v-model="setting.autoInviteEnabled"
          active-text="自动邀约"
          inactive-text="手动邀约"
        />
        <span class="setting-label">触发分数线</span>
        <el-input-number v-model="setting.scoreThreshold" :min="0" :max="100" :step="1" />
        <span class="tip">
          简历匹配综合评分 ≥ 该分数时，系统自动发送面试邀约邮件（默认 {{ setting.defaultScoreThreshold ?? 85 }} 分）
        </span>
        <el-button type="primary" :loading="savingSetting" @click="saveSetting">保存设置</el-button>
      </div>
    </el-card>

    <div class="toolbar">
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width: 200px" @change="onFilterChange">
        <el-option v-for="(meta, key) in STATUS_META" :key="key" :label="meta.label" :value="key" />
      </el-select>
      <el-button @click="loadList">刷新</el-button>
      <span class="tip">邀约邮件包含 3 个可选时间段；候选人确认后，系统在面试开始前 10 分钟创建会议并发送提醒</span>
    </div>

    <el-table v-loading="loading" :data="list" border stripe>
      <el-table-column label="候选人" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.candidateName || row.resumeName }}</template>
      </el-table-column>
      <el-table-column label="邮箱" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">{{ row.candidateEmail }}</template>
      </el-table-column>
      <el-table-column label="岗位" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.jdTitle }}</template>
      </el-table-column>
      <el-table-column label="评分" width="90">
        <template #default="{ row }">
          <span class="score">{{ row.score }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <el-tag :type="statusType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="面试时间" min-width="170">
        <template #default="{ row }">
          {{ row.scheduledStart ? `${row.scheduledStart} ~ ${row.scheduledEnd || ''}` : '—' }}
        </template>
      </el-table-column>
      <el-table-column label="会议链接" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <a v-if="row.meetingUrl" :href="row.meetingUrl" target="_blank" class="meeting-link">{{ row.meetingUrl }}</a>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" width="170">
        <template #default="{ row }">{{ row.createTime }}</template>
      </el-table-column>
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button v-if="canResend(row)" link type="warning" @click="resend(row)">重发</el-button>
          <el-button v-if="canCancel(row)" link type="danger" @click="cancel(row)">取消</el-button>
          <el-button v-if="canRetry(row)" link type="success" @click="retry(row)">重试</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      class="pager"
      layout="total, prev, pager, next, sizes"
      :total="total"
      :current-page="page"
      :page-size="size"
      :page-sizes="[10, 20, 50]"
      @current-change="onPageChange"
      @size-change="onSizeChange"
    />

    <!-- 邀约详情 -->
    <el-drawer v-model="detailVisible" title="面试邀约详情" size="760px">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="候选人">{{ detail.candidateName || detail.resumeName }}</el-descriptions-item>
            <el-descriptions-item label="候选人邮箱">{{ detail.candidateEmail }}</el-descriptions-item>
            <el-descriptions-item label="岗位">{{ detail.jdTitle }}</el-descriptions-item>
            <el-descriptions-item label="Agent 评分">{{ detail.score }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="statusType(detail.status)" size="small">{{ statusLabel(detail.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="面试官邮箱">{{ detail.interviewerEmail || '—' }}</el-descriptions-item>
            <el-descriptions-item label="面试时间" :span="2">
              {{ detail.scheduledStart ? `${detail.scheduledStart} ~ ${detail.scheduledEnd || ''}` : '候选人尚未确认' }}
            </el-descriptions-item>
            <el-descriptions-item label="邀约发送时间">{{ detail.inviteSentAt || '—' }}</el-descriptions-item>
            <el-descriptions-item label="会议创建时间">{{ detail.meetingCreatedAt || '尚未创建' }}</el-descriptions-item>
            <el-descriptions-item label="会议链接" :span="2">
              <a v-if="detail.meetingUrl" :href="detail.meetingUrl" target="_blank" class="meeting-link">
                {{ detail.meetingUrl }}
              </a>
              <span v-else>—</span>
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.lastError" label="最近错误" :span="2">
              <span class="error-text">{{ detail.lastError }}</span>
            </el-descriptions-item>
          </el-descriptions>

          <h4>候选时间段</h4>
          <div v-if="detail.slots?.length" class="slots">
            <div
              v-for="slot in detail.slots"
              :key="slot.slotId"
              class="slot"
              :class="{ active: detail.confirmedSlot === slot.slotId }"
            >
              <span>{{ slot.label }}</span>
              <el-tag v-if="detail.confirmedSlot === slot.slotId" type="success" size="small">已选择</el-tag>
            </div>
          </div>
          <p v-else class="empty">无</p>

          <h4>操作日志</h4>
          <el-timeline v-if="logs.length">
            <el-timeline-item v-for="log in logs" :key="log.id" :timestamp="log.createTime" placement="top">
              <b>{{ actionLabel(log.action) }}</b>
              <div class="log-detail">{{ log.detail || '—' }}</div>
            </el-timeline-item>
          </el-timeline>
          <p v-else class="empty">暂无日志</p>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.page { display: flex; flex-direction: column; }
.setting-card { margin-bottom: 16px; }
.setting-line { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.setting-title { font-size: 16px; font-weight: 600; margin-right: 8px; }
.setting-label { color: #606266; }
.tip { color: #909399; font-size: 12px; }
.toolbar { display: flex; gap: 10px; margin-bottom: 16px; flex-wrap: wrap; align-items: center; }
.pager { margin-top: 16px; justify-content: flex-end; }
.score { font-weight: 700; font-size: 16px; color: #e6a23c; }
.meeting-link { color: #409eff; word-break: break-all; }
.slots { display: flex; flex-direction: column; gap: 8px; }
.slot {
  display: flex; align-items: center; justify-content: space-between;
  border: 1px solid #ebeef5; border-radius: 6px; padding: 8px 14px; color: #606266;
}
.slot.active { border-color: #67c23a; background: #f0f9eb; }
.error-text { color: #f56c6c; }
.log-detail { color: #909399; font-size: 12px; line-height: 1.6; }
.empty { color: #909399; }
h4 { margin: 20px 0 8px; }
</style>
