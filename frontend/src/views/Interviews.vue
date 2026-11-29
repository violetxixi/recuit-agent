<script setup lang="ts">
/**
 * 面试邀约页（真实业务版）。
 *
 * 设计目标：
 * 1) 一条链路完成「选对象 → 配时间地点 → 发送 → 跟进状态」；
 * 2) 桌面端表格 + 移动端卡片双布局，抽屉全屏适配；
 * 3) 发起前做重复邀约预校验，提交时后端唯一键兜底；
 * 4) 列表 30 秒静默轮询，状态变化用通知提示；
 * 5) 取消/重发/重试/发送均二次确认，按钮级 loading 防重复提交。
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, ElNotification } from 'element-plus'
import { listJobs } from '@/api/jobs'
import { listMatches } from '@/api/matching'
import { listResumes } from '@/api/resumes'
import { createAiInterview, getAiInterview } from '@/api/aiInterview'
import type { AiInterviewSession } from '@/api/aiInterview'
import {
  cancelInterview,
  checkInterview,
  createInterview,
  getInterview,
  getInterviewSetting,
  getInterviewStats,
  listInterviewLogs,
  listInterviews,
  resendInterview,
  retryInterview,
  updateInterviewSetting,
} from '@/api/interviews'
import type {
  InterviewCreateReq,
  InterviewDuplicate,
  InterviewInvitation,
  InterviewLog,
  InterviewSetting,
  InterviewStats,
} from '@/api/interviews'
import type { JobItem } from '@/api/jobs'
import type { ResumeItem } from '@/api/resumes'

// ==================== 基础状态 ====================

const loading = ref(false)
const list = ref<InterviewInvitation[]>([])
const stats = ref<InterviewStats>({})
const statusFilter = ref('')
const keyword = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const actionId = ref<number | null>(null)

const isMobile = ref(false)
let mediaQuery: MediaQueryList | null = null

// ==================== 邀约设置 ====================

const setting = ref<InterviewSetting>({ autoInviteEnabled: true, scoreThreshold: 85 })
const settingVisible = ref(false)
const savingSetting = ref(false)

// ==================== 详情 ====================

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<InterviewInvitation | null>(null)
const logs = ref<InterviewLog[]>([])

// ==================== AI 面试（场次 + 报告） ====================

/** 正在创建 AI 面试的邀约 id（按钮级 loading，防止重复点击） */
const aiLoadingId = ref<number | null>(null)
const aiDialogVisible = ref(false)
const aiSession = ref<AiInterviewSession | null>(null)
const aiReportVisible = ref(false)
const aiReport = ref<AiInterviewSession | null>(null)

/** AI 面试状态展示映射 */
const AI_STATUS_META: Record<string, { label: string; type: 'success' | 'warning' | 'info' | 'danger' | 'primary' }> = {
  CREATED: { label: '待开始', type: 'warning' },
  IN_PROGRESS: { label: '进行中', type: 'primary' },
  COMPLETED: { label: '已完成', type: 'success' },
  CANCELLED: { label: '已取消', type: 'info' },
  EXPIRED: { label: '已过期', type: 'info' },
}

function aiStatusLabel(status?: string) {
  return (status && AI_STATUS_META[status]?.label) || status || '未知'
}

function aiStatusType(status?: string) {
  return (status && AI_STATUS_META[status]?.type) || 'info'
}

/** 报告四维评分（各 0-25 分） */
interface AiDimension {
  label: string
  value: number
  color: string
}

const aiDimensions = computed<AiDimension[]>(() => {
  const report = aiReport.value?.report
  if (!report) return []
  return [
    { label: '专业能力', value: Number(report.technicalScore || 0), color: '#409eff' },
    { label: '项目经验', value: Number(report.projectScore || 0), color: '#67c23a' },
    { label: '沟通表达', value: Number(report.communicationScore || 0), color: '#e6a23c' },
    { label: '岗位匹配', value: Number(report.fitScore || 0), color: '#f56c6c' },
  ]
})

// ==================== 时间段表单 ====================

interface SlotForm {
  start: string
  end: string
}

// ==================== 重新邀约（已过期/已拒绝/已取消） ====================

const reinviteVisible = ref(false)
const reinviteTarget = ref<InterviewInvitation | null>(null)
const reinviteSlots = ref<SlotForm[]>([])
const reinviting = ref(false)
const reinviteError = ref('')

// ==================== 发起邀约 ====================

const createVisible = ref(false)
const createStep = ref(0)
const creating = ref(false)
const jobOptions = ref<JobItem[]>([])
const resumeOptions = ref<ResumeItem[]>([])
const matchScore = ref<number | null>(null)
const duplicate = ref<InterviewDuplicate | null>(null)
const checking = ref(false)
const slotError = ref('')
let checkSeq = 0

const createForm = reactive<{
  jdId?: number
  resumeId?: number
  interviewMode: 'ONLINE' | 'ONSITE'
  location: string
  note: string
  slots: SlotForm[]
}>({
  jdId: undefined,
  resumeId: undefined,
  interviewMode: 'ONLINE',
  location: '',
  note: '',
  slots: [],
})

const selectedJob = computed(() => jobOptions.value.find((job) => job.id === createForm.jdId) || null)
const selectedResume = computed(() => resumeOptions.value.find((resume) => resume.id === createForm.resumeId) || null)

// ==================== 状态与动作映射 ====================

const STATUS_META: Record<string, { label: string; type: 'success' | 'warning' | 'info' | 'danger' | 'primary' }> = {
  PENDING_CONFIRM: { label: '待确认', type: 'warning' },
  CONFIRMED: { label: '已接受', type: 'primary' },
  MEETING_CREATED: { label: '会议已创建', type: 'success' },
  REJECTED: { label: '已拒绝', type: 'info' },
  EXPIRED: { label: '已过期', type: 'info' },
  CANCELLED: { label: '已取消', type: 'info' },
  FAILED: { label: '处理失败', type: 'danger' },
}

const ACTION_LABEL: Record<string, string> = {
  INVITE_CREATED: '创建邀约',
  INVITE_SENT: '邀约邮件已发送',
  INVITE_RESENT: '邀约邮件重发/重新邀约',
  CONFIRMED: '候选人已接受',
  REJECTED: '候选人已拒绝',
  MEETING_CREATED: '会议已创建',
  REMINDER_SENT: '面试提醒已发送',
  RETRY: '失败重试',
  FAILED: '执行失败',
  CANCELLED: '邀约已取消',
  EXPIRED: '邀约已过期',
}

function statusLabel(status?: string) {
  return (status && STATUS_META[status]?.label) || status || '未知'
}

function statusType(status?: string) {
  return (status && STATUS_META[status]?.type) || 'info'
}

function actionLabel(action: string) {
  return ACTION_LABEL[action] || action
}

function canResend(row: InterviewInvitation) {
  return ['PENDING_CONFIRM', 'EXPIRED', 'REJECTED', 'CANCELLED'].includes(row.status)
}

function canCancel(row: InterviewInvitation) {
  return ['PENDING_CONFIRM', 'CONFIRMED', 'MEETING_CREATED'].includes(row.status)
}

function canRetry(row: InterviewInvitation) {
  return row.status === 'FAILED'
}

function resendLabel(row: InterviewInvitation) {
  return row.status === 'PENDING_CONFIRM' ? '重发' : '重新邀约'
}

/** 统计卡片：全部 + 待确认 + 已接受 + 已拒绝 + 已过期 */
const statCards = computed(() => [
  { key: '', label: '全部邀约', value: stats.value.TOTAL || 0, color: '#409eff' },
  { key: 'PENDING_CONFIRM', label: '待确认', value: stats.value.PENDING_CONFIRM || 0, color: '#e6a23c' },
  { key: 'CONFIRMED', label: '已接受', value: stats.value.CONFIRMED || 0, color: '#409eff' },
  { key: 'MEETING_CREATED', label: '会议已创建', value: stats.value.MEETING_CREATED || 0, color: '#67c23a' },
  { key: 'REJECTED', label: '已拒绝', value: stats.value.REJECTED || 0, color: '#909399' },
  { key: 'CANCELLED', label: '已取消', value: stats.value.CANCELLED || 0, color: '#909399' },
  { key: 'EXPIRED', label: '已过期', value: stats.value.EXPIRED || 0, color: '#f56c6c' },
])

const statusHint = computed(() => {
  const item = detail.value
  if (!item) return ''
  switch (item.status) {
    case 'PENDING_CONFIRM':
      return `等待候选人确认，确认截止时间：${item.expireAt || '—'}`
    case 'CONFIRMED':
      return `候选人已接受，面试时间：${item.scheduledStart || '—'}`
    case 'MEETING_CREATED':
      return `会议已创建，面试时间：${item.scheduledStart || '—'}`
    case 'REJECTED':
      return '候选人已拒绝本次邀约，可点击「重新邀约」再次发送'
    case 'CANCELLED':
      return '邀约已取消，可点击「重新邀约」再次发送'
    case 'EXPIRED':
      return '确认链接已过期，可点击「重新邀约」重新生成时间段与链接'
    case 'FAILED':
      return `会议创建或提醒发送失败：${item.lastError || '请点击「重试」'}`
    default:
      return ''
  }
})

const statusHintType = computed(() => {
  const status = detail.value?.status
  if (status === 'PENDING_CONFIRM' || status === 'EXPIRED') return 'warning'
  if (status === 'REJECTED' || status === 'CANCELLED') return 'info'
  if (status === 'FAILED') return 'error'
  return 'success'
})

// ==================== 数据加载 ====================

async function loadSetting() {
  try {
    const res = await getInterviewSetting()
    if (res.data) setting.value = res.data
  } catch {
    // 设置加载失败不阻塞主流程
  }
}

async function loadStats() {
  try {
    const res = await getInterviewStats()
    stats.value = res.data || {}
  } catch {
    // 统计失败忽略，卡片保持旧值
  }
}

async function loadList() {
  loading.value = true
  try {
    const res = await listInterviews({
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value,
    })
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
    syncStatusSnapshot()
  } catch {
    // 错误提示由请求拦截器统一处理，保留上一次列表数据
  } finally {
    loading.value = false
  }
}

async function loadAll() {
  await Promise.all([loadList(), loadStats()])
}

function onSearch() {
  page.value = 1
  loadList()
}

function selectStatus(key: string) {
  statusFilter.value = key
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

// ==================== 详情 ====================

async function openDetail(row: InterviewInvitation) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  logs.value = []
  try {
    const [detailRes, logRes] = await Promise.all([getInterview(row.id), listInterviewLogs(row.id)])
    detail.value = detailRes.data
    logs.value = logRes.data || []
  } catch {
    // 错误提示由请求拦截器统一处理
  } finally {
    detailLoading.value = false
  }
}

async function refreshDetailIfOpen(id: number) {
  const current = detail.value
  if (detailVisible.value && current && current.id === id) {
    await openDetail(current)
  }
}

// ==================== AI 面试操作 ====================

/**
 * 创建（或复用）AI 面试场次：后端按邀约唯一，已存在时直接返回现有链接。
 * 创建成功后弹窗展示候选人免登录链接，方便复制发送。
 */
async function openAiInterview(row: InterviewInvitation) {
  if (aiLoadingId.value) return
  aiLoadingId.value = row.id
  try {
    const res = await createAiInterview(row.id)
    aiSession.value = res.data || null
    aiDialogVisible.value = !!aiSession.value
  } catch {
    // 错误提示由请求拦截器统一处理（如未激活模型）
  } finally {
    aiLoadingId.value = null
  }
}

/** 复制候选人面试链接 */
async function copyAiLink() {
  const url = aiSession.value?.roomUrl
  if (!url) return
  try {
    await navigator.clipboard.writeText(url)
    ElMessage.success('候选人面试链接已复制')
  } catch {
    ElMessage.warning('自动复制失败，请手动选择链接复制')
  }
}

/** 查看 AI 面试评分报告（以最新的服务端数据为准） */
async function viewAiReport() {
  const target = aiSession.value
  if (!target) return
  aiDialogVisible.value = false
  aiReport.value = target
  aiReportVisible.value = true
  try {
    const res = await getAiInterview(target.invitationId)
    if (res.data) aiReport.value = res.data
  } catch {
    // 拉取失败时保留已有数据，抽屉照常展示
  }
}

// ==================== 管理操作（二次确认 + 防重复提交） ====================

/** 重新邀约：先让招聘方重新选择时间段，再提交 */
function openReinvite(row: InterviewInvitation) {
  reinviteTarget.value = row
  reinviteSlots.value = defaultSlots()
  reinviteError.value = ''
  reinviteVisible.value = true
}

function addReinviteSlot() {
  if (reinviteSlots.value.length >= 5) return
  const last = reinviteSlots.value[reinviteSlots.value.length - 1]
  if (last?.start) {
    const start = new Date(last.start)
    start.setDate(start.getDate() + 1)
    const end = new Date(start.getTime() + 60 * 60 * 1000)
    reinviteSlots.value.push({ start: isoLocal(start), end: isoLocal(end) })
  } else {
    reinviteSlots.value.push({ start: '', end: '' })
  }
}

function removeReinviteSlot(index: number) {
  if (reinviteSlots.value.length <= 1) return
  reinviteSlots.value.splice(index, 1)
}

function onReinviteSlotStartChange(index: number) {
  const slot = reinviteSlots.value[index]
  if (!slot?.start) return
  const start = new Date(slot.start).getTime()
  if (!slot.end || new Date(slot.end).getTime() <= start) {
    slot.end = isoLocal(new Date(start + 60 * 60 * 1000))
  }
}

async function submitReinvite() {
  const target = reinviteTarget.value
  if (!target || reinviting.value) return
  const error = validateSlots(reinviteSlots.value)
  if (error) {
    reinviteError.value = error
    ElMessage.warning(error)
    return
  }
  reinviting.value = true
  try {
    await resendInterview(target.id, {
      slots: reinviteSlots.value.map((slot) => ({ start: slot.start, end: slot.end })),
    })
    reinviteVisible.value = false
    ElMessage.success('已重新发起邀约')
    await loadAll()
    await refreshDetailIfOpen(target.id)
  } catch {
    // 错误提示由请求拦截器统一处理
  } finally {
    reinviting.value = false
  }
}

async function handleResend(row: InterviewInvitation) {
  // 待确认只做重发；其他状态需要重新选择时间段
  if (row.status !== 'PENDING_CONFIRM') {
    openReinvite(row)
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认重新发送「${row.jdTitle || '该岗位'}」的面试邀约邮件？`,
      '重发邀约',
      { type: 'warning', confirmButtonText: '确认重发' },
    )
  } catch {
    return
  }
  actionId.value = row.id
  try {
    await resendInterview(row.id)
    ElMessage.success('邀约邮件已重新发送')
    await loadAll()
    await refreshDetailIfOpen(row.id)
  } catch {
    // 错误提示由请求拦截器统一处理
  } finally {
    actionId.value = null
  }
}

async function handleCancel(row: InterviewInvitation) {
  try {
    await ElMessageBox.confirm(
      `确认取消「${row.candidateName || row.candidateEmail}」的面试邀约？取消后候选人链接立即失效。`,
      '取消邀约',
      { type: 'warning', confirmButtonText: '确认取消' },
    )
  } catch {
    return
  }
  actionId.value = row.id
  try {
    await cancelInterview(row.id)
    ElMessage.success('邀约已取消')
    await loadAll()
    await refreshDetailIfOpen(row.id)
  } catch {
    // 错误提示由请求拦截器统一处理
  } finally {
    actionId.value = null
  }
}

async function handleRetry(row: InterviewInvitation) {
  try {
    await ElMessageBox.confirm('重试会立即重新排队会议创建与提醒任务，确认继续？', '失败重试', { type: 'warning' })
  } catch {
    return
  }
  actionId.value = row.id
  try {
    await retryInterview(row.id)
    ElMessage.success('已重新排队，请稍后刷新查看结果')
    await loadAll()
    await refreshDetailIfOpen(row.id)
  } catch {
    // 错误提示由请求拦截器统一处理
  } finally {
    actionId.value = null
  }
}

// ==================== 设置 ====================

async function saveSetting() {
  savingSetting.value = true
  try {
    const res = await updateInterviewSetting(setting.value)
    if (res.data) setting.value = res.data
    ElMessage.success('邀约设置已保存')
    settingVisible.value = false
  } catch {
    // 错误提示由请求拦截器统一处理
  } finally {
    savingSetting.value = false
  }
}

// ==================== 发起邀约：选项加载 ====================

async function searchJobs(query: string) {
  try {
    const res = await listJobs({ keyword: query || undefined, page: 1, size: 20 })
    jobOptions.value = res.data?.records || []
  } catch {
    jobOptions.value = []
  }
}

async function searchResumes(query: string) {
  try {
    const res = await listResumes({ keyword: query || undefined, parseStatus: 'SUCCESS', page: 1, size: 20 })
    // 只展示已解析且有邮箱的简历，避免发出无法投递的邀约
    resumeOptions.value = (res.data?.records || []).filter((item) => !!item.email)
  } catch {
    resumeOptions.value = []
  }
}

function pad(value: number) {
  return value < 10 ? `0${value}` : `${value}`
}

/** Date → 后端可直接解析的 ISO 本地时间 */
function isoLocal(date: Date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:00`
}

/** 默认 3 个候选时间段：未来 3 天 10:00 / 14:00 / 16:00，每次 1 小时 */
function defaultSlots(): SlotForm[] {
  return [10, 14, 16].map((hour, index) => {
    const start = new Date()
    start.setDate(start.getDate() + index + 1)
    start.setHours(hour, 0, 0, 0)
    const end = new Date(start.getTime() + 60 * 60 * 1000)
    return { start: isoLocal(start), end: isoLocal(end) }
  })
}

function openCreate() {
  createVisible.value = true
  createStep.value = 0
  createForm.jdId = undefined
  createForm.resumeId = undefined
  createForm.interviewMode = 'ONLINE'
  createForm.location = ''
  createForm.note = ''
  createForm.slots = defaultSlots()
  checkSeq += 1
  matchScore.value = null
  duplicate.value = null
  checking.value = false
  jobOptions.value = []
  resumeOptions.value = []
  void searchJobs('')
  void searchResumes('')
}

/** 选择岗位/候选人后：查询匹配评分 + 重复邀约预校验 */
async function refreshCandidateCheck() {
  // 先递增序号，确保清空选择后，之前仍在途的请求不会回填旧结果
  const seq = ++checkSeq
  duplicate.value = null
  matchScore.value = null
  if (!createForm.jdId || !createForm.resumeId) {
    checking.value = false
    return
  }
  checking.value = true
  try {
    const [matchRes, checkRes] = await Promise.all([
      listMatches({ jdId: createForm.jdId, page: 1, size: 100 }),
      checkInterview(createForm.resumeId, createForm.jdId),
    ])
    if (seq !== checkSeq) return
    const found = (matchRes.data?.records || []).find((item) => item.resumeId === createForm.resumeId)
    matchScore.value = found ? Number(found.totalScore) : null
    duplicate.value = checkRes.data || null
  } catch {
    // 预校验失败不阻塞用户继续填写，最终由后端唯一键兜底
  } finally {
    if (seq === checkSeq) checking.value = false
  }
}

watch(() => [createForm.jdId, createForm.resumeId], () => {
  void refreshCandidateCheck()
})

// 时间段被修改后清空错误提示，避免提示与实际输入不一致
watch(createForm.slots, () => { slotError.value = '' }, { deep: true })

function addSlot() {
  if (createForm.slots.length >= 5) return
  const last = createForm.slots[createForm.slots.length - 1]
  if (last?.start) {
    const start = new Date(last.start)
    start.setDate(start.getDate() + 1)
    const end = new Date(start.getTime() + 60 * 60 * 1000)
    createForm.slots.push({ start: isoLocal(start), end: isoLocal(end) })
  } else {
    createForm.slots.push({ start: '', end: '' })
  }
}

function removeSlot(index: number) {
  if (createForm.slots.length <= 1) return
  createForm.slots.splice(index, 1)
}

function onSlotStartChange(index: number) {
  const slot = createForm.slots[index]
  if (!slot?.start) return
  const start = new Date(slot.start).getTime()
  if (!slot.end || new Date(slot.end).getTime() <= start) {
    slot.end = isoLocal(new Date(start + 60 * 60 * 1000))
  }
}

/** 时间段前端校验；返回 null 表示通过 */
function validateSlots(slots: SlotForm[] = createForm.slots): string | null {
  if (!slots.length) return '请至少添加一个候选时间段'
  if (slots.length > 5) return '最多配置 5 个候选时间段'
  const seen = new Set<string>()
  for (const slot of slots) {
    if (!slot.start || !slot.end) return '请完整填写每个时间段的开始与结束时间'
    const start = new Date(slot.start).getTime()
    const end = new Date(slot.end).getTime()
    if (Number.isNaN(start) || Number.isNaN(end)) return '时间格式不正确'
    if (end <= start) return '结束时间必须晚于开始时间'
    if (start < Date.now()) return '面试时间段必须晚于当前时间'
    if (seen.has(slot.start)) return '存在重复的开始时间'
    seen.add(slot.start)
  }
  return null
}

function nextStep() {
  slotError.value = ''
  if (createStep.value === 0) {
    if (!createForm.jdId) {
      ElMessage.warning('请选择招聘岗位')
      return
    }
    if (!createForm.resumeId) {
      ElMessage.warning('请选择候选人')
      return
    }
    if (!selectedResume.value?.email) {
      ElMessage.warning('该候选人简历缺少邮箱，无法发送邀约')
      return
    }
    if (duplicate.value?.exists) {
      ElMessage.warning('该候选人已存在该岗位的邀约，请勿重复发送')
      return
    }
  }
  createStep.value += 1
}

function prevStep() {
  if (createStep.value > 0) createStep.value -= 1
}

async function submitCreate() {
  if (creating.value) return
  const jdId = createForm.jdId
  const resumeId = createForm.resumeId
  if (!jdId || !resumeId) {
    createStep.value = 0
    ElMessage.warning('请先选择岗位与候选人')
    return
  }
  const slotValidation = validateSlots()
  if (slotValidation) {
    createStep.value = 1
    slotError.value = slotValidation
    ElMessage.warning(slotValidation)
    return
  }
  if (createForm.interviewMode === 'ONSITE' && !createForm.location.trim()) {
    createStep.value = 1
    ElMessage.warning('现场面试请填写面试地点')
    return
  }
  if (duplicate.value?.exists) {
    ElMessage.warning('该候选人已存在该岗位的邀约，请勿重复提交')
    return
  }

  const resume = selectedResume.value
  const candidate = resume?.name || resume?.fileName || '候选人'
  try {
    await ElMessageBox.confirm(
      `将向「${candidate}（${resume?.email}）」发送面试邀约，面试方式：${
        createForm.interviewMode === 'ONSITE' ? `现场（${createForm.location}）` : '视频面试'
      }，确认发送？`,
      '发送确认',
      { type: 'info', confirmButtonText: '确认发送' },
    )
  } catch {
    return
  }

  const payload: InterviewCreateReq = {
    jdId,
    resumeId,
    interviewMode: createForm.interviewMode,
    location: createForm.interviewMode === 'ONSITE' ? createForm.location.trim() : undefined,
    note: createForm.note.trim() || undefined,
    slots: createForm.slots.map((slot) => ({ start: slot.start, end: slot.end })),
  }

  creating.value = true
  try {
    const res = await createInterview(payload)
    createVisible.value = false
    ElNotification.success({
      title: '邀约已发送',
      message: `已向 ${candidate} 发送面试邀约，等待候选人确认`,
    })
    await loadAll()
    if (res.data) await openDetail(res.data)
  } catch {
    // 后端可能返回「邀约已创建但邮件发送失败」，刷新列表让用户可直接重发
    await loadAll()
  } finally {
    creating.value = false
  }
}

// ==================== 状态轮询 ====================

let pollTimer: number | undefined
let statusSnapshot = new Map<number, string>()

function syncStatusSnapshot() {
  statusSnapshot = new Map(list.value.map((item) => [item.id, item.status]))
}

async function pollSilently() {
  if (document.visibilityState !== 'visible' || loading.value || detailVisible.value || createVisible.value) return
  try {
    const res = await listInterviews({
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value,
    })
    const next = res.data?.records || []
    const changed = next.filter((item) => statusSnapshot.has(item.id) && statusSnapshot.get(item.id) !== item.status)
    // 状态变更后可能不再命中当前筛选条件（如「待确认」→「已接受」），单独提示
    const vanished = [...statusSnapshot.keys()].filter((id) => !next.some((item) => item.id === id))
    list.value = next
    total.value = res.data?.total || 0
    syncStatusSnapshot()
    if (changed.length || vanished.length) {
      const parts = changed
        .slice(0, 3)
        .map((item) => `${item.candidateName || item.candidateEmail}：${statusLabel(item.status)}`)
      if (vanished.length) {
        parts.push(`${vanished.length} 条邀约状态已变更并移出当前筛选`)
      }
      ElNotification({
        title: '邀约状态已更新',
        message: parts.join('；'),
        type: 'info',
      })
      void loadStats()
    }
  } catch {
    // 静默轮询失败不打扰用户，下一次继续
  }
}

// ==================== 生命周期 ====================

function handleMediaChange(event: MediaQueryList | MediaQueryListEvent) {
  isMobile.value = event.matches
}

onMounted(async () => {
  mediaQuery = window.matchMedia('(max-width: 768px)')
  isMobile.value = mediaQuery.matches
  mediaQuery.addEventListener('change', handleMediaChange)
  await Promise.all([loadSetting(), loadAll()])
  pollTimer = window.setInterval(pollSilently, 30_000)
})

onBeforeUnmount(() => {
  if (pollTimer) window.clearInterval(pollTimer)
  mediaQuery?.removeEventListener('change', handleMediaChange)
})
</script>

<template>
  <div class="page">
    <!-- 页头 -->
    <div class="page-head">
      <div class="page-title">
        <h2>面试邀约</h2>
        <p>选择候选人、配置时间与地点、发送邀约并跟进候选人反馈</p>
      </div>
      <div class="head-actions">
        <el-button @click="settingVisible = true">邀约设置</el-button>
        <el-button type="primary" @click="openCreate">发起邀约</el-button>
      </div>
    </div>

    <!-- 状态统计 -->
    <div class="stat-grid">
      <div
        v-for="card in statCards"
        :key="card.key"
        class="stat-card"
        :class="{ active: statusFilter === card.key }"
        :style="{ '--stat-color': card.color }"
        @click="selectStatus(card.key)"
      >
        <span class="stat-value">{{ card.value }}</span>
        <span class="stat-label">{{ card.label }}</span>
      </div>
    </div>

    <!-- 工具栏 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        class="search-input"
        placeholder="搜索候选人姓名 / 邮箱"
        clearable
        @keyup.enter="onSearch"
        @clear="onSearch"
      />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable class="status-select" @change="onSearch">
        <el-option v-for="(meta, key) in STATUS_META" :key="key" :label="meta.label" :value="key" />
      </el-select>
      <el-button :loading="loading" @click="loadAll">刷新</el-button>
      <span class="toolbar-tip">每 30 秒自动刷新状态</span>
    </div>

    <!-- 桌面端表格 -->
    <el-table v-if="!isMobile" v-loading="loading" :data="list" border stripe class="desktop-table">
      <el-table-column label="候选人" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <div class="cell-main">{{ row.candidateName || row.resumeName || '未命名候选人' }}</div>
          <div class="cell-sub">{{ row.candidateEmail }}</div>
        </template>
      </el-table-column>
      <el-table-column label="岗位" prop="jdTitle" min-width="140" show-overflow-tooltip />
      <el-table-column label="形式" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="row.interviewMode === 'ONSITE' ? 'info' : 'primary'">
            {{ row.interviewMode === 'ONSITE' ? '现场' : '视频' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="statusType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="面试时间" min-width="180">
        <template #default="{ row }">
          <span v-if="row.scheduledStart">{{ row.scheduledStart }} ~ {{ row.scheduledEnd || '' }}</span>
          <span v-else class="muted">待候选人确认</span>
        </template>
      </el-table-column>
      <el-table-column label="确认截止" width="170">
        <template #default="{ row }">{{ row.expireAt || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="250" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" :loading="aiLoadingId === row.id" @click="openAiInterview(row)">
            AI 面试
          </el-button>
          <el-button
            v-if="canResend(row)"
            link
            type="warning"
            :loading="actionId === row.id"
            @click="handleResend(row)"
          >
            {{ resendLabel(row) }}
          </el-button>
          <el-button
            v-if="canCancel(row)"
            link
            type="danger"
            :loading="actionId === row.id"
            @click="handleCancel(row)"
          >
            取消
          </el-button>
          <el-button
            v-if="canRetry(row)"
            link
            type="success"
            :loading="actionId === row.id"
            @click="handleRetry(row)"
          >
            重试
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 移动端卡片 -->
    <div v-else v-loading="loading" class="mobile-list">
      <el-empty v-if="!list.length" description="暂无邀约" />
      <div v-for="row in list" :key="row.id" class="invite-card" @click="openDetail(row)">
        <div class="card-head">
          <div>
            <div class="cell-main">{{ row.candidateName || row.resumeName || '未命名候选人' }}</div>
            <div class="cell-sub">{{ row.candidateEmail }}</div>
          </div>
          <el-tag :type="statusType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
        </div>
        <div class="card-row">
          <span class="card-label">岗位</span>
          <span>{{ row.jdTitle || '—' }}</span>
        </div>
        <div class="card-row">
          <span class="card-label">形式</span>
          <span>{{ row.interviewMode === 'ONSITE' ? '现场面试' : '视频面试' }}</span>
        </div>
        <div class="card-row">
          <span class="card-label">时间</span>
          <span>{{ row.scheduledStart ? `${row.scheduledStart} ~ ${row.scheduledEnd || ''}` : '待候选人确认' }}</span>
        </div>
        <div class="card-actions" @click.stop>
          <el-button size="small" link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button
            size="small"
            link
            type="primary"
            :loading="aiLoadingId === row.id"
            @click="openAiInterview(row)"
          >
            AI 面试
          </el-button>
          <el-button
            v-if="canResend(row)"
            size="small"
            link
            type="warning"
            :loading="actionId === row.id"
            @click="handleResend(row)"
          >
            {{ resendLabel(row) }}
          </el-button>
          <el-button
            v-if="canCancel(row)"
            size="small"
            link
            type="danger"
            :loading="actionId === row.id"
            @click="handleCancel(row)"
          >
            取消
          </el-button>
          <el-button
            v-if="canRetry(row)"
            size="small"
            link
            type="success"
            :loading="actionId === row.id"
            @click="handleRetry(row)"
          >
            重试
          </el-button>
        </div>
      </div>
    </div>

    <el-pagination
      class="pager"
      :layout="isMobile ? 'prev, pager, next' : 'total, prev, pager, next, sizes'"
      :total="total"
      :current-page="page"
      :page-size="size"
      :page-sizes="[10, 20, 50]"
      :small="isMobile"
      @current-change="onPageChange"
      @size-change="onSizeChange"
    />

    <!-- 邀约设置 -->
    <el-dialog v-model="settingVisible" title="邀约设置" :width="isMobile ? '92%' : '480px'">
      <el-form label-width="96px">
        <el-form-item label="自动邀约">
          <el-switch v-model="setting.autoInviteEnabled" active-text="开启" inactive-text="关闭" />
        </el-form-item>
        <el-form-item label="触发分数线">
          <el-input-number v-model="setting.scoreThreshold" :min="0" :max="100" :step="1" />
          <div class="tip">
            简历匹配综合评分 ≥ 该分数时自动发送邀约（系统默认 {{ setting.defaultScoreThreshold ?? 85 }} 分）
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="settingVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingSetting" @click="saveSetting">保存设置</el-button>
      </template>
    </el-dialog>

    <!-- 发起邀约（两步） -->
    <el-drawer v-model="createVisible" title="发起面试邀约" :size="isMobile ? '100%' : '720px'" destroy-on-close>
      <el-steps :active="createStep" simple class="create-steps">
        <el-step title="选择对象" />
        <el-step title="时间与地点" />
      </el-steps>

      <!-- 第一步：对象选择 -->
      <div v-show="createStep === 0" class="step-body">
        <el-form label-width="84px" label-position="top">
          <el-form-item label="招聘岗位" required>
            <el-select
              v-model="createForm.jdId"
              filterable
              remote
              reserve-keyword
              placeholder="搜索并选择岗位"
              :remote-method="searchJobs"
              class="full"
            >
              <el-option
                v-for="job in jobOptions"
                :key="job.id"
                :label="job.department ? `${job.title} · ${job.department}` : job.title"
                :value="job.id"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="候选人" required>
            <el-select
              v-model="createForm.resumeId"
              filterable
              remote
              reserve-keyword
              placeholder="搜索已解析简历（需含邮箱）"
              :remote-method="searchResumes"
              class="full"
            >
              <el-option
                v-for="resume in resumeOptions"
                :key="resume.id"
                :label="`${resume.name || resume.fileName}（${resume.email}）`"
                :value="resume.id"
              />
            </el-select>
            <div class="tip">仅展示解析成功且识别到邮箱的简历；未识别到邮箱请在简历管理中补齐。</div>
          </el-form-item>

          <el-form-item v-if="selectedResume || matchScore !== null" label="匹配信息">
            <div class="match-info">
              <el-tag v-if="matchScore !== null && matchScore > 0" type="warning" effect="plain">
                匹配评分 {{ matchScore }}
              </el-tag>
              <span class="cell-sub">{{ selectedResume?.school || '' }} {{ selectedResume?.major || '' }}</span>
            </div>
          </el-form-item>

          <div v-if="checking" class="tip">正在校验邀约状态…</div>
          <el-alert
            v-if="duplicate?.exists"
            type="warning"
            show-icon
            :closable="false"
            title="该候选人已存在该岗位的邀约"
            :description="`当前状态：${statusLabel(duplicate.status)}。请勿重复发送；如需调整时间，可在列表中对该邀约使用「重发 / 重新邀约」。`"
          />
        </el-form>
      </div>

      <!-- 第二步：时间与地点 -->
      <div v-show="createStep === 1" class="step-body">
        <div class="picked-summary">
          <span class="cell-main">{{ selectedResume?.name || selectedResume?.fileName }}</span>
          <span class="cell-sub">{{ selectedResume?.email }}</span>
          <el-tag size="small" type="info">{{ selectedJob?.title || '未选择岗位' }}</el-tag>
        </div>
        <el-form label-position="top">
          <el-form-item label="面试方式" required>
            <el-radio-group v-model="createForm.interviewMode">
              <el-radio-button value="ONLINE">视频面试</el-radio-button>
              <el-radio-button value="ONSITE">现场面试</el-radio-button>
            </el-radio-group>
            <div class="tip">
              {{ createForm.interviewMode === 'ONLINE'
                ? '系统自动生成 Jitsi 视频会议链接，随邀约邮件一起发送'
                : '请填写现场地址，邀约邮件与日历文件中都会展示该地址' }}
            </div>
          </el-form-item>

          <el-form-item v-if="createForm.interviewMode === 'ONSITE'" label="面试地点" required>
            <el-input v-model="createForm.location" maxlength="200" show-word-limit placeholder="如：上海市浦东新区 xx 大厦 12 层会议室" />
          </el-form-item>

          <el-form-item label="候选时间段" required>
            <div class="slot-editor" v-for="(slot, index) in createForm.slots" :key="index">
              <span class="slot-index">{{ index + 1 }}</span>
              <el-date-picker
                v-model="slot.start"
                type="datetime"
                value-format="YYYY-MM-DD[T]HH:mm:ss"
                placeholder="开始时间"
                class="slot-picker"
                @change="onSlotStartChange(index)"
              />
              <span class="slot-sep">至</span>
              <el-date-picker
                v-model="slot.end"
                type="datetime"
                value-format="YYYY-MM-DD[T]HH:mm:ss"
                placeholder="结束时间"
                class="slot-picker"
              />
              <el-button v-if="createForm.slots.length > 1" link type="danger" @click="removeSlot(index)">删除</el-button>
            </div>
            <el-button link type="primary" :disabled="createForm.slots.length >= 5" @click="addSlot">
              + 添加时间段（最多 5 个）
            </el-button>
            <div v-if="slotError" class="field-error">{{ slotError }}</div>
            <div class="tip">候选人会收到全部时间段，任选其一确认；确认后系统自动安排提醒。</div>
          </el-form-item>

          <el-form-item label="补充说明">
            <el-input
              v-model="createForm.note"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              placeholder="选填：面试须知、需携带材料、联系人电话等"
            />
          </el-form-item>
        </el-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <el-button v-if="createStep === 0" @click="createVisible = false">取消</el-button>
          <el-button v-else @click="prevStep">上一步</el-button>
          <el-button v-if="createStep === 0" type="primary" @click="nextStep">下一步</el-button>
          <el-button v-else type="primary" :loading="creating" @click="submitCreate">确认发送</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 重新邀约：已过期 / 已拒绝 / 已取消 -->
    <el-dialog v-model="reinviteVisible" title="重新邀约" :width="isMobile ? '92%' : '560px'">
      <div v-if="reinviteTarget" class="reinvite-head">
        <div class="cell-main">{{ reinviteTarget.candidateName || reinviteTarget.candidateEmail }}</div>
        <div class="cell-sub">
          {{ reinviteTarget.candidateEmail }} · {{ reinviteTarget.jdTitle || '招聘岗位' }}
        </div>
      </div>

      <div v-for="(slot, index) in reinviteSlots" :key="index" class="slot-editor">
        <span class="slot-index">{{ index + 1 }}</span>
        <el-date-picker
          v-model="slot.start"
          type="datetime"
          value-format="YYYY-MM-DD[T]HH:mm:ss"
          placeholder="开始时间"
          class="slot-picker"
          @change="onReinviteSlotStartChange(index)"
        />
        <span class="slot-sep">至</span>
        <el-date-picker
          v-model="slot.end"
          type="datetime"
          value-format="YYYY-MM-DD[T]HH:mm:ss"
          placeholder="结束时间"
          class="slot-picker"
        />
        <el-button v-if="reinviteSlots.length > 1" link type="danger" @click="removeReinviteSlot(index)">
          删除
        </el-button>
      </div>
      <el-button link type="primary" :disabled="reinviteSlots.length >= 5" @click="addReinviteSlot">
        + 添加时间段（最多 5 个）
      </el-button>
      <div v-if="reinviteError" class="field-error">{{ reinviteError }}</div>
      <div class="tip">确认后将重新生成确认链接并向候选人发送邮件，旧链接立即失效。</div>

      <template #footer>
        <el-button @click="reinviteVisible = false">取消</el-button>
        <el-button type="primary" :loading="reinviting" @click="submitReinvite">确认重新邀约</el-button>
      </template>
    </el-dialog>

    <!-- 邀约详情 -->
    <el-drawer v-model="detailVisible" title="邀约详情" :size="isMobile ? '100%' : '760px'">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div class="detail-head">
            <div>
              <div class="detail-name">{{ detail.candidateName || detail.resumeName || '未命名候选人' }}</div>
              <div class="cell-sub">{{ detail.candidateEmail }}</div>
            </div>
            <el-tag :type="statusType(detail.status)">{{ statusLabel(detail.status) }}</el-tag>
          </div>

          <el-alert v-if="statusHint" :type="statusHintType" :title="statusHint" :closable="false" show-icon class="mb" />

          <el-descriptions :column="isMobile ? 1 : 2" border>
            <el-descriptions-item label="岗位">{{ detail.jdTitle || '—' }}</el-descriptions-item>
            <el-descriptions-item label="匹配评分">{{ detail.score > 0 ? detail.score : '—' }}</el-descriptions-item>
            <el-descriptions-item label="面试方式">
              {{ detail.interviewMode === 'ONSITE' ? '现场面试' : '视频面试' }}
            </el-descriptions-item>
            <el-descriptions-item label="确认截止">{{ detail.expireAt || '—' }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.interviewMode === 'ONSITE'" label="面试地点" :span="isMobile ? 1 : 2">
              {{ detail.location || '—' }}
            </el-descriptions-item>
            <el-descriptions-item v-else label="会议链接" :span="isMobile ? 1 : 2">
              <a v-if="detail.meetingUrl" :href="detail.meetingUrl" target="_blank" class="meeting-link">
                {{ detail.meetingUrl }}
              </a>
              <span v-else>—</span>
            </el-descriptions-item>
            <el-descriptions-item label="面试时间" :span="isMobile ? 1 : 2">
              {{ detail.scheduledStart ? `${detail.scheduledStart} ~ ${detail.scheduledEnd || ''}` : '候选人尚未确认' }}
            </el-descriptions-item>
            <el-descriptions-item label="面试官邮箱">{{ detail.interviewerEmail || '—' }}</el-descriptions-item>
            <el-descriptions-item label="邀约发送时间">{{ detail.inviteSentAt || '—' }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.note" label="补充说明" :span="isMobile ? 1 : 2">
              {{ detail.note }}
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.lastError" label="最近错误" :span="isMobile ? 1 : 2">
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
              <el-tag v-if="detail.confirmedSlot === slot.slotId" type="success" size="small">候选人已选择</el-tag>
            </div>
          </div>
          <p v-else class="muted">无</p>

          <h4>操作日志</h4>
          <el-timeline v-if="logs.length">
            <el-timeline-item v-for="log in logs" :key="log.id" :timestamp="log.createTime" placement="top">
              <b>{{ actionLabel(log.action) }}</b>
              <div class="log-detail">{{ log.detail || '—' }}</div>
            </el-timeline-item>
          </el-timeline>
          <p v-else class="muted">暂无日志</p>
        </template>
      </div>

      <template #footer>
        <div v-if="detail" class="drawer-footer">
          <el-button :loading="aiLoadingId === detail.id" @click="openAiInterview(detail)">AI 面试</el-button>
          <el-button
            v-if="canResend(detail)"
            :loading="actionId === detail.id"
            @click="handleResend(detail)"
          >
            {{ detail.status === 'PENDING_CONFIRM' ? '重发邮件' : '重新邀约' }}
          </el-button>
          <el-button
            v-if="canCancel(detail)"
            type="danger"
            plain
            :loading="actionId === detail.id"
            @click="handleCancel(detail)"
          >
            取消邀约
          </el-button>
          <el-button
            v-if="canRetry(detail)"
            type="success"
            :loading="actionId === detail.id"
            @click="handleRetry(detail)"
          >
            重试
          </el-button>
        </div>
      </template>
    </el-drawer>

    <!-- AI 面试：场次信息 + 候选人免登录链接 -->
    <el-dialog
      v-model="aiDialogVisible"
      title="AI 面试"
      :width="isMobile ? '92%' : '560px'"
      destroy-on-close
    >
      <template v-if="aiSession">
        <div class="ai-session-head">
          <div>
            <div class="cell-main">{{ aiSession.candidateName || '候选人' }}</div>
            <div class="cell-sub">{{ aiSession.jdTitle || 'AI 面试' }}</div>
          </div>
          <el-tag :type="aiStatusType(aiSession.status)" size="small">
            {{ aiStatusLabel(aiSession.status) }}
          </el-tag>
        </div>

        <el-descriptions :column="1" border size="small" class="ai-desc">
          <el-descriptions-item label="面试进度">
            {{ aiSession.answeredRounds }} / {{ aiSession.totalRounds }} 轮
          </el-descriptions-item>
          <el-descriptions-item label="链接有效期">{{ aiSession.expireAt || '—' }}</el-descriptions-item>
          <el-descriptions-item v-if="aiSession.startedAt" label="开始时间">
            {{ aiSession.startedAt }}
          </el-descriptions-item>
          <el-descriptions-item v-if="aiSession.finishedAt" label="完成时间">
            {{ aiSession.finishedAt }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="ai-link-title">候选人免登录面试链接</div>
        <div class="ai-link-row">
          <el-input :model-value="aiSession.roomUrl" readonly />
          <el-button type="primary" @click="copyAiLink">复制链接</el-button>
        </div>
        <div class="tip">
          将链接发送给候选人，对方无需登录即可进入 AI 面试房间；共 {{ aiSession.totalRounds }} 轮问答，
          链接到期或招聘方取消后自动失效。
        </div>
      </template>

      <template #footer>
        <el-button @click="aiDialogVisible = false">关闭</el-button>
        <el-button v-if="aiSession?.status === 'COMPLETED'" type="primary" @click="viewAiReport">
          查看报告
        </el-button>
      </template>
    </el-dialog>

    <!-- AI 面试评分报告 -->
    <el-drawer v-model="aiReportVisible" title="AI 面试报告" :size="isMobile ? '100%' : '680px'">
      <template v-if="aiReport && aiReport.report">
        <div class="ai-report-head">
          <div>
            <div class="detail-name">{{ aiReport.candidateName || '候选人' }}</div>
            <div class="cell-sub">
              {{ aiReport.jdTitle || 'AI 面试' }}
              <span v-if="aiReport.finishedAt"> · 完成于 {{ aiReport.finishedAt }}</span>
            </div>
          </div>
          <div class="ai-score">{{ aiReport.report.score }}</div>
        </div>

        <div class="ai-dimensions">
          <div v-for="dim in aiDimensions" :key="dim.label" class="ai-dimension">
            <div class="ai-dimension-head">
              <span>{{ dim.label }}</span>
              <span class="ai-dimension-value">{{ dim.value }} / 25</span>
            </div>
            <el-progress
              :percentage="Math.round((dim.value / 25) * 100)"
              :color="dim.color"
              :stroke-width="8"
              :show-text="false"
            />
          </div>
        </div>

        <el-alert
          v-if="Number(aiReport.report.score) === 0"
          type="warning"
          show-icon
          :closable="false"
          title="评分服务暂不可用"
          description="问答记录已完整保留，请结合记录进行人工评估。"
          class="mb"
        />

        <template v-if="aiReport.report.summary">
          <h4>总体评价</h4>
          <p class="ai-report-text">{{ aiReport.report.summary }}</p>
        </template>
        <template v-if="aiReport.report.strengths">
          <h4>候选人亮点</h4>
          <p class="ai-report-text">{{ aiReport.report.strengths }}</p>
        </template>
        <template v-if="aiReport.report.risks">
          <h4>风险与不足</h4>
          <p class="ai-report-text">{{ aiReport.report.risks }}</p>
        </template>
        <template v-if="aiReport.report.suggestion">
          <h4>后续建议</h4>
          <p class="ai-report-text">{{ aiReport.report.suggestion }}</p>
        </template>

        <h4>问答记录</h4>
        <el-collapse v-if="aiReport.qaList?.length">
          <el-collapse-item
            v-for="qa in aiReport.qaList"
            :key="qa.roundNo"
            :title="`第 ${qa.roundNo} 轮：${qa.question}`"
          >
            <p class="ai-report-text">{{ qa.answer || '（未作答）' }}</p>
          </el-collapse-item>
        </el-collapse>
        <p v-else class="muted">暂无问答记录</p>
      </template>
      <el-empty v-else description="该场次暂无评分报告" />
    </el-drawer>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* ---------- 页头 ---------- */
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.page-title h2 {
  margin: 0 0 4px;
  font-size: 20px;
}
.page-title p {
  margin: 0;
  color: #909399;
  font-size: 13px;
}
.head-actions {
  display: flex;
  gap: 8px;
}

/* ---------- 统计卡片 ---------- */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(130px, 1fr));
  gap: 12px;
}
.stat-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 16px;
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.2s;
}
.stat-card:hover {
  border-color: var(--stat-color);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
}
.stat-card.active {
  border-color: var(--stat-color);
  background: #f5f9ff;
}
.stat-value {
  font-size: 22px;
  font-weight: 700;
  color: var(--stat-color);
}
.stat-label {
  font-size: 12px;
  color: #909399;
}

/* ---------- 工具栏 ---------- */
.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.search-input {
  width: 240px;
}
.status-select {
  width: 150px;
}
.toolbar-tip {
  color: #c0c4cc;
  font-size: 12px;
}

/* ---------- 表格 / 卡片通用 ---------- */
.cell-main {
  font-weight: 600;
  color: #303133;
}
.cell-sub {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
  word-break: break-all;
}
.muted {
  color: #909399;
}
.meeting-link {
  color: #409eff;
  word-break: break-all;
}
.error-text {
  color: #f56c6c;
}
.pager {
  justify-content: flex-end;
}

/* ---------- 移动端卡片 ---------- */
.mobile-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.invite-card {
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 14px;
  cursor: pointer;
}
.card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 10px;
}
.card-row {
  display: flex;
  gap: 8px;
  font-size: 13px;
  color: #606266;
  line-height: 1.9;
}
.card-label {
  color: #909399;
  min-width: 32px;
}
.card-actions {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
}

/* ---------- 发起邀约 ---------- */
.create-steps {
  margin-bottom: 20px;
}
.step-body {
  padding-bottom: 8px;
}
.full {
  width: 100%;
}
.match-info {
  display: flex;
  align-items: center;
  gap: 10px;
}
.reinvite-head {
  padding: 10px 12px;
  margin-bottom: 14px;
  background: #f5f9ff;
  border: 1px solid #d9ecff;
  border-radius: 8px;
}
.picked-summary {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 10px 12px;
  margin-bottom: 16px;
  background: #f5f9ff;
  border: 1px solid #d9ecff;
  border-radius: 8px;
}
.slot-editor {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.slot-index {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #ecf5ff;
  color: #409eff;
  font-size: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.slot-picker {
  width: 200px;
}
.slot-sep {
  color: #909399;
}
.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.tip {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
  width: 100%;
}
.field-error {
  color: #f56c6c;
  font-size: 12px;
  line-height: 1.6;
  width: 100%;
}

/* ---------- 详情 ---------- */
.detail-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 14px;
}
.detail-name {
  font-size: 18px;
  font-weight: 700;
  color: #303133;
}
.mb {
  margin-bottom: 16px;
}
.slots {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.slot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 8px 14px;
  color: #606266;
}
.slot.active {
  border-color: #67c23a;
  background: #f0f9eb;
}
.log-detail {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
h4 {
  margin: 20px 0 8px;
}

/* ---------- AI 面试 ---------- */
.ai-session-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}
.ai-desc {
  margin-bottom: 16px;
}
.ai-link-title {
  font-size: 13px;
  color: #606266;
  margin-bottom: 8px;
}
.ai-link-row {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
}
.ai-report-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}
.ai-score {
  width: 84px;
  height: 84px;
  border-radius: 50%;
  background: #f0f9eb;
  color: #67c23a;
  font-size: 28px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.ai-dimensions {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.ai-dimension {
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 10px 12px;
}
.ai-dimension-head {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  margin-bottom: 8px;
}
.ai-dimension-value {
  color: #606266;
  font-weight: 600;
}
.ai-report-text {
  margin: 0;
  color: #606266;
  line-height: 1.8;
  font-size: 14px;
  white-space: pre-wrap;
}

/* ---------- 响应式 ---------- */
@media (max-width: 768px) {
  .page-head {
    flex-direction: column;
  }
  .head-actions {
    width: 100%;
  }
  .head-actions .el-button {
    flex: 1;
  }
  .search-input {
    width: 100%;
  }
  .status-select {
    width: 45%;
  }
  .toolbar-tip {
    display: none;
  }
  .slot-picker {
    width: calc(50% - 30px);
    min-width: 130px;
  }
  .slot-editor .el-button {
    margin-left: auto;
  }
  .pager {
    justify-content: center;
  }
  .ai-link-row {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
