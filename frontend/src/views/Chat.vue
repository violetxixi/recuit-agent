<script setup lang="ts">
/**
 * 聊天页 —— 左侧历史会话 + 右侧对话区。
 * <p>
 * 数据来源分两个接口：
 * 1. api/llm.ts chatStream()：发消息，SSE 流式逐 token 返回，实时渲染；对话由后端自动落库；
 * 2. api/conversation.ts：进入页面拉取历史会话列表，点会话按 id 正序分页拉全量消息。
 * 进入页面默认打开最近一个会话，因此刷新/重新进入都能看到过往全部聊天记录。
 */
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { activateModel, chatStream, listModels } from '@/api/llm'
import type { LlmModel } from '@/api/llm'
import { listMessages, listSessions } from '@/api/conversation'
import type { ConversationMessage, SessionItem } from '@/api/conversation'
import { getImapMailDetail, getMailBriefs } from '@/api/mailboxMail'
import type { ImapMailBrief, ImapMailDetail } from '@/api/mailboxMail'
import { getMessageDetail } from '@/api/mailSync'
import { approvePendingAction, listPendingActions, rejectPendingAction } from '@/api/agent'
import type { PendingAction } from '@/api/agent'
import { getSessionTrace } from '@/api/eval'
import type { ToolTraceItem } from '@/api/eval'

interface Msg { role: 'user' | 'assistant'; content: string; time: string }

/** 从 Agent 回复的 markdown 表格中解析出的邮件行 */
interface MailRow {
  key: string
  /** IMAP 邮件序号（listMails/searchMails 返回，用于实时 IMAP 详情） */
  number: number
  /** 本地同步邮件 id（listMailboxMails 返回，用于读取本地副本详情） */
  mailId: number
  subject: string
  from: string
  time: string
  unread: boolean
}

/** 消息内容的渲染片段：普通文本 或 邮件卡片表格 */
interface MailSegment {
  type: 'text' | 'mailTable'
  text?: string
  rows?: MailRow[]
}

interface ParsedMsg extends Msg {
  segments: MailSegment[]
}

/** 历史消息一次拉取条数；后端单页上限为 100，取相同值才能正确翻页拉全量 */
const MESSAGE_PAGE_SIZE = 100
/** 与后端 AgentChatService.PENDING_REPLY 保持一致：识别"正在生成"占位消息 */
const PENDING_REPLY = '（正在生成回复…）'
/** 占位消息轮询间隔与最长等待时间 */
const POLL_INTERVAL_MS = 3000
const POLL_MAX_MS = 5 * 60 * 1000

const list = ref<Msg[]>([])
const input = ref('')
const loading = ref(false)
const activeModel = ref<LlmModel | null>(null)
/** 当前用户可见的模型列表（顶部下拉切换用） */
const models = ref<LlmModel[]>([])
/** 正在切换模型：切换期间禁重复点击，避免并发激活 */
const switchingModel = ref(false)
/** 当前会话 id：null 表示还没落库，下一条消息会新建会话 */
const sessionId = ref<number | null>(null)
/** 左侧高亮的会话 id（新对话时为 null） */
const activeSessionId = ref<number | null>(null)
const sessions = ref<SessionItem[]>([])
/**
 * 顶部标题栏要展示的会话标题。
 * 超长标题由 CSS（max-width + text-overflow: ellipsis）截断，这里只负责取文本，
 * 同时作为 title 属性提供「悬停查看完整标题」的能力。
 */
const activeSessionTitle = computed(
  () => sessions.value.find((s) => s.id === activeSessionId.value)?.title || '智能对话'
)
const sessionsLoading = ref(false)
const historyLoading = ref(false)
/** 历史记录末尾存在"正在生成"占位消息：等待后端生成完成后轮询替换 */
const waiting = ref(false)
/** 是否正在接收 SSE 流（与 loading 区分：loading 表示整轮请求进行中，streaming 表示可中断的流式阶段） */
const streaming = ref(false)
const scrollEl = ref<HTMLElement>()
const router = useRouter()

let pollTimer: ReturnType<typeof setInterval> | null = null
let pollingSessionId: number | null = null
/** 当前流的取消控制器：点击「停止生成」时 abort，后端会保存已生成部分 */
let abortController: AbortController | null = null
/** 流式渲染时滚动节流句柄：token 到达频率高，逐条 nextTick 滚动会拖慢渲染 */
let scrollRaf: number | null = null

/** 邮件卡片摘要缓存：key = IMAP 邮件序号 */
const briefMap = reactive<Record<number, ImapMailBrief>>({})
let briefLoading = false

/** 邮件详情抽屉 */
const mailDrawerVisible = ref(false)
const mailDetailLoading = ref(false)
const mailDetail = ref<ImapMailDetail | null>(null)
const mailDetailError = ref('')

/**
 * 邮件卡片 hover 高亮。
 * 不用 CSS :hover 的原因：抽屉打开时遮罩会让卡片丢失 hover，关闭后如果鼠标仍停在原处，
 * 浏览器会重新命中 :hover，导致卡片边框和上浮阴影一直残留。改为受控类，可在打开/关闭时强制清除。
 */
const hoveredMailKey = ref('')
let mailHoverLocked = false

function onMailCardEnter(key: string) {
  if (!mailHoverLocked) {
    hoveredMailKey.value = key
  }
}

function onMailCardLeave(key: string) {
  if (hoveredMailKey.value === key) {
    hoveredMailKey.value = ''
  }
}

/** 抽屉关闭后短暂锁定 hover，忽略关闭瞬间的鼠标重新进入 */
function onMailDrawerClosed() {
  hoveredMailKey.value = ''
  window.setTimeout(() => {
    mailHoverLocked = false
  }, 120)
}

/** P2：待确认写操作（确认卡片） */
const pendingActions = ref<PendingAction[]>([])
/** P2：执行轨迹抽屉 */
const traceVisible = ref(false)
const traceLoading = ref(false)
const traceItems = ref<ToolTraceItem[]>([])

/** 拉取当前会话待确认动作：刷新页面/切换会话后恢复卡片 */
async function loadPendingActions() {
  if (!activeSessionId.value) {
    pendingActions.value = []
    return
  }
  try {
    const res = await listPendingActions(activeSessionId.value)
    pendingActions.value = res.data || []
  } catch {
    // 确认信息属于增强能力，拉取失败不打断聊天
  }
}

/** 用户点击确认：执行写操作并移除卡片 */
async function confirmAction(id: string) {
  try {
    const res = await approvePendingAction(id)
    const data = res.data
    if (data && data.success === false) {
      ElMessage.error(data.message || '操作执行失败')
    } else {
      ElMessage.success(data?.message || '操作已执行')
    }
    pendingActions.value = pendingActions.value.filter((item) => item.id !== id)
    if (traceVisible.value) await loadTrace()
  } catch {
    ElMessage.error('确认执行失败，请稍后重试')
  }
}

/** 用户点击取消：动作不会再执行 */
async function rejectAction(id: string) {
  try {
    await rejectPendingAction(id)
    pendingActions.value = pendingActions.value.filter((item) => item.id !== id)
    ElMessage.info('已取消该操作')
  } catch {
    ElMessage.error('取消失败，请稍后重试')
  }
}

/** 加载当前会话的工具执行轨迹 */
async function loadTrace() {
  if (!activeSessionId.value) {
    traceItems.value = []
    return
  }
  traceLoading.value = true
  try {
    const res = await getSessionTrace(activeSessionId.value)
    traceItems.value = res.data || []
  } catch {
    traceItems.value = []
  } finally {
    traceLoading.value = false
  }
}

async function openTrace() {
  traceVisible.value = true
  await loadTrace()
}

/** 时间展示：今天只显示 HH:mm，跨天显示 MM-dd HH:mm */
function fmtTime(raw?: string | null): string {
  if (!raw) return ''
  const d = new Date(raw.replace(' ', 'T'))
  if (Number.isNaN(d.getTime())) return ''
  const hh = String(d.getHours()).padStart(2, '0')
  const mm = String(d.getMinutes()).padStart(2, '0')
  const today = new Date()
  const sameDay = d.getFullYear() === today.getFullYear()
    && d.getMonth() === today.getMonth()
    && d.getDate() === today.getDate()
  const monthDay = `${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
  return sameDay ? `${hh}:${mm}` : `${monthDay} ${hh}:${mm}`
}

// ==================== markdown 邮件表格 → 卡片 ====================

/** 去掉单元格里的 markdown 装饰 */
function cleanCell(cell: string): string {
  return cell.replace(/\*\*/g, '').replace(/`/g, '').trim()
}

/** 拆分一行 markdown 表格（去掉首尾竖线） */
function splitTableRow(line: string): string[] {
  let text = line.trim()
  if (text.startsWith('|')) text = text.slice(1)
  if (text.endsWith('|')) text = text.slice(0, -1)
  return text.split('|').map((cell) => cell.trim())
}

function isTableLine(line: string): boolean {
  return line.trim().startsWith('|')
}

/** 表格分隔行：| --- | :---: | */
function isSeparatorLine(line: string): boolean {
  if (!isTableLine(line)) return false
  const cells = splitTableRow(line)
  return cells.length > 0 && cells.every((cell) => /^:?-+:?$/.test(cell.trim()))
}

/** 是否为邮件表格：表头同时包含“主题”和“发件人/发送者” */
function isMailHeader(header: string[]): boolean {
  const joined = header.join('|')
  return joined.includes('主题')
    && (joined.includes('发件人') || joined.includes('发送者') || joined.includes('发件邮箱'))
}

function findColumn(header: string[], names: string[]): number {
  return header.findIndex((cell) => names.some((name) => cell.includes(name)))
}

/** 表头 + 数据行 → 邮件行（兼容列顺序变化与缺少部分列） */
function toMailRow(header: string[], cells: string[], index: number): MailRow {
  const numberIdx = findColumn(header, ['序号', '编号'])
  // 本地同步邮件：只有 mailId，没有 IMAP 序号；不能用 # / 1、2、3 代替
  const mailIdIdx = findColumn(header, ['邮件ID', '邮件Id', '邮件id', 'mailId', 'mail_id'])
  const subjectIdx = findColumn(header, ['主题', '标题'])
  const fromIdx = findColumn(header, ['发件人', '发送者', '发件邮箱'])
  const timeIdx = findColumn(header, ['时间', '日期'])
  const statusIdx = findColumn(header, ['状态', '已读'])

  const parsedNumber = numberIdx >= 0 ? Number.parseInt(cleanCell(cells[numberIdx] || ''), 10) : 0
  const parsedMailId = mailIdIdx >= 0 ? Number.parseInt(cleanCell(cells[mailIdIdx] || ''), 10) : 0
  const subject = subjectIdx >= 0 ? cleanCell(cells[subjectIdx] || '') : ''
  const from = fromIdx >= 0 ? cleanCell(cells[fromIdx] || '') : ''
  const time = timeIdx >= 0 ? cleanCell(cells[timeIdx] || '') : ''
  const status = statusIdx >= 0 ? cleanCell(cells[statusIdx] || '') : ''
  return {
    key: `${parsedNumber}-${parsedMailId}-${index}-${subject}`,
    number: Number.isNaN(parsedNumber) ? 0 : parsedNumber,
    mailId: Number.isNaN(parsedMailId) ? 0 : parsedMailId,
    subject,
    from,
    time,
    unread: status.includes('未读') || status.toUpperCase().includes('UNREAD'),
  }
}

/**
 * 把消息内容切成「普通文本 + 邮件卡片表格」片段。
 * 只识别表头含“主题/发件人”的 markdown 表格，其他表格保持原样文本，避免误伤。
 */
function parseSegments(content: string): MailSegment[] {
  const lines = (content || '').split('\n')
  const segments: MailSegment[] = []
  let buffer: string[] = []
  let index = 0

  const flushText = () => {
    const text = buffer.join('\n').trim()
    if (text) segments.push({ type: 'text', text })
    buffer = []
  }

  while (index < lines.length) {
    if (isTableLine(lines[index]) && index + 1 < lines.length && isSeparatorLine(lines[index + 1])) {
      const header = splitTableRow(lines[index]).map(cleanCell)
      const rows: MailRow[] = []
      let cursor = index + 2
      while (cursor < lines.length && isTableLine(lines[cursor])) {
        rows.push(toMailRow(header, splitTableRow(lines[cursor]), rows.length))
        cursor++
      }
      if (isMailHeader(header) && rows.length > 0) {
        flushText()
        segments.push({ type: 'mailTable', rows })
        index = cursor
        continue
      }
    }
    buffer.push(lines[index])
    index++
  }
  flushText()
  return segments
}

const parsedMessages = computed<ParsedMsg[]>(() =>
  list.value.map((msg) => ({
    ...msg,
    segments: msg.role === 'assistant' ? parseSegments(msg.content) : [],
  })),
)

/** 当前是否正在渲染最后一条助手消息（用于显示光标/打字动画） */
function isStreamingTail(idx: number, msg: Msg): boolean {
  return streaming.value
    && msg.role === 'assistant'
    && idx === parsedMessages.value.length - 1
}

/** 流式首字尚未到达：气泡内显示三点动画 */
function isStreamingBlank(idx: number, msg: Msg): boolean {
  return isStreamingTail(idx, msg) && !msg.content
}

function hasMailCards(msg: ParsedMsg): boolean {
  return msg.segments.some((segment) => segment.type === 'mailTable')
}

async function refreshActiveModel() {
  try {
    const all = (await listModels()).data || []
    models.value = all
    activeModel.value = all.find((m) => m.isActive === 1) || null
  } catch { /* listModels 失败（401 等）request.ts 已处理 */ }
}

/**
 * 顶部下拉切换对话模型：选中即激活，不再跳转模型管理页。
 * 成功后刷新一次，确保「当前模型」与后端激活记录一致；
 * 失败时下拉值不会变化（model-value 始终取自 activeModel），无需手动回滚。
 */
async function onModelChange(modelId: number) {
  if (!modelId || modelId === activeModel.value?.id || switchingModel.value) return
  switchingModel.value = true
  try {
    await activateModel(modelId)
    await refreshActiveModel()
    ElMessage.success('已切换模型')
  } catch { /* 业务错误已由 request.ts 统一提示 */ } finally {
    switchingModel.value = false
  }
}

/** 拉取会话列表；autoOpen=true 时在没有选中会话的情况下自动打开最近一个会话 */
async function loadSessions(autoOpen = false) {
  sessionsLoading.value = true
  try {
    const res = await listSessions(1, 50)
    sessions.value = res.data?.records || []
    const stillExists = sessions.value.some((s) => s.id === activeSessionId.value)
    if (autoOpen && !stillExists && sessions.value.length > 0 && !loading.value) {
      await selectSession(sessions.value[0].id)
    }
  } catch { /* request.ts 已统一提示错误 */ } finally {
    sessionsLoading.value = false
  }
}

/** 历史消息 → 界面消息：过滤 SYSTEM/TOOL 与"正在生成"占位（占位用打字动画表示） */
function toDisplay(messages: ConversationMessage[]): Msg[] {
  return messages
    .filter((m) => m.role === 'USER' || m.role === 'ASSISTANT')
    .filter((m) => !(m.role === 'ASSISTANT' && m.content === PENDING_REPLY))
    .map((m) => ({
      role: m.role === 'USER' ? 'user' : 'assistant',
      content: m.content,
      time: fmtTime(m.createTime),
    }))
}

/** 末尾是否仍是助手占位消息（表示后端仍在生成，需要继续轮询） */
function hasPendingReply(messages: ConversationMessage[]): boolean {
  const last = messages[messages.length - 1]
  return !!last && last.role === 'ASSISTANT' && last.content === PENDING_REPLY
}

/** 按 id 正序分页拉取会话全部消息（后端单页上限 100） */
async function fetchAllMessages(id: number): Promise<ConversationMessage[]> {
  const all: ConversationMessage[] = []
  let page = 1
  while (true) {
    const res = await listMessages(id, page, MESSAGE_PAGE_SIZE)
    const records = res.data?.records || []
    all.push(...records)
    const total = res.data?.total ?? all.length
    if (records.length < MESSAGE_PAGE_SIZE || all.length >= total) break
    page++
  }
  return all
}

/** 收集当前会话中所有邮件卡片的 IMAP 序号 */
function collectMailNumbers(): number[] {
  const numbers = new Set<number>()
  parsedMessages.value.forEach((msg) => {
    msg.segments.forEach((segment) => {
      if (segment.type !== 'mailTable') return
      ;(segment.rows || []).forEach((row) => {
        if (row.number > 0) numbers.add(row.number)
      })
    })
  })
  return Array.from(numbers)
}

/**
 * 批量补齐卡片摘要：只请求尚未缓存的序号，单次最多 50 封。
 * 失败不影响对话展示，卡片上会保留“点击查看详情”的兜底文案。
 */
async function loadBriefs() {
  if (briefLoading) return
  const missing = collectMailNumbers().filter((number) => !briefMap[number]).slice(0, 50)
  if (missing.length === 0) return
  briefLoading = true
  try {
    const res = await getMailBriefs(missing)
    ;(res.data || []).forEach((brief) => {
      briefMap[brief.messageNumber] = brief
    })
  } catch {
    // 邮箱未配置 / 网络异常时静默降级，不打断聊天
  } finally {
    briefLoading = false
  }
}

/** 卡片摘要：优先正文片段，其次加载中/兜底提示 */
function snippetOf(row: MailRow): string {
  const brief = row.number > 0 ? briefMap[row.number] : undefined
  if (brief) return brief.snippet?.trim() || '（无摘要内容）'
  if (row.number > 0) return '正在加载邮件摘要…'
  if (row.mailId > 0) return '本地同步邮件，点击查看详情'
  return '点击卡片查看邮件详情'
}

/** 点击卡片：IMAP 序号走实时只读接口，本地邮件 id 走本地同步副本详情 */
async function openMailDetail(row: MailRow) {
  if (!row.number && !row.mailId) {
    ElMessage.warning('该回复未包含邮件标识，请让 Agent 重新列出邮件（表格需包含「序号」或「邮件ID」列）')
    return
  }
  // 打开详情时立即清除卡片高亮并锁定，避免边框在抽屉下方或关闭后残留
  hoveredMailKey.value = ''
  mailHoverLocked = true
  mailDrawerVisible.value = true
  mailDetailLoading.value = true
  mailDetail.value = null
  mailDetailError.value = ''
  try {
    if (row.number > 0) {
      const res = await getImapMailDetail(row.number)
      mailDetail.value = res.data || null
    } else {
      const res = await getMessageDetail(row.mailId)
      const local = res.data
      if (local) {
        mailDetail.value = {
          messageNumber: local.id,
          subject: local.subject || '',
          from: local.fromName || local.fromAddr || '',
          fromAddress: local.fromAddr || '',
          to: local.toAddr || '',
          cc: '',
          sentDate: local.receivedAt || local.sentAt || '',
          seen: local.isRead === 1,
          body: local.body || '',
          hasAttachment: local.hasAttachment === 1,
          attachments: local.attachments || [],
        }
      }
    }
  } catch {
    mailDetailError.value = '邮件可能已被移动或删除，无法读取详情'
  } finally {
    mailDetailLoading.value = false
  }
}

// 会话切换、发送消息、历史加载后，自动补齐新出现的邮件卡片摘要；
// 流式生成期间每个 token 都会改动 list，此时跳过（否则每片都全量解析一遍），生成结束后统一补齐
watch(list, () => {
  if (!streaming.value) nextTick(loadBriefs)
}, { deep: true })

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
  pollingSessionId = null
  waiting.value = false
}

/**
 * 轮询"正在生成"占位消息：
 * 刷新页面或断线重连后，历史记录末尾若是助手占位消息，则每 3s 拉一次，
 * 生成完成（占位被后端原地替换）后自动渲染结果并停止，避免刷新后一直看不到回复。
 */
function startPolling(id: number) {
  stopPolling()
  pollingSessionId = id
  waiting.value = true
  const startedAt = Date.now()
  pollTimer = setInterval(async () => {
    if (pollingSessionId !== id) return
    if (Date.now() - startedAt > POLL_MAX_MS) {
      stopPolling()
      ElMessage.warning('回复生成时间过长，请稍后刷新页面查看结果')
      return
    }
    try {
      const all = await fetchAllMessages(id)
      if (pollingSessionId !== id) return
      if (!hasPendingReply(all)) {
        list.value = toDisplay(all)
        await scrollToBottom()
        stopPolling()
        await loadSessions()
      }
    } catch { /* 轮询失败忽略，下一轮重试 */ }
  }, POLL_INTERVAL_MS)
}

/** 打开某个会话：按 id 正序分页拉全量消息并渲染；若末尾是占位消息则开始轮询 */
async function selectSession(id: number) {
  if (loading.value || historyLoading.value) return
  stopPolling()
  activeSessionId.value = id
  sessionId.value = id
  // 恢复该会话尚未确认的写操作卡片
  loadPendingActions()
  historyLoading.value = true
  try {
    const all = await fetchAllMessages(id)
    list.value = toDisplay(all)
    if (hasPendingReply(all)) {
      startPolling(id)
    }
    await scrollToBottom()
  } catch {
    list.value = []
  } finally {
    historyLoading.value = false
  }
}

/**
 * 发送消息：走 SSE 流式接口，收到 token 就地追加到助手气泡，实现逐字渲染。
 * <p>
 * 流程：用户消息入列 → 插入空的助手气泡 → 等待 meta/token/done 事件；
 * - meta：拿到新会话 id（首次对话时后端新建）；
 * - token：增量文本追加（fullText 为前端累积的全文，顺序由到达顺序保证）；
 * - done：用后端落库的完整回复作为最终内容，刷新左侧会话列表；
 * - error/网络异常：在气泡中提示失败原因；
 * - 用户点「停止生成」：abort 连接，保留已生成部分并标注已停止。
 */
async function send() {
  const text = input.value.trim()
  if (!text || loading.value) return
  if (!activeModel.value) {
    ElMessage.warning('请先在模型管理页激活一个模型')
    return
  }
  // 发送新消息前停止历史占位轮询，避免与流式结果互相覆盖
  stopPolling()
  list.value.push({ role: 'user', content: text, time: fmtTime(new Date().toISOString()) })
  input.value = ''
  loading.value = true
  streaming.value = true
  await scrollToBottom()

  const controller = new AbortController()
  abortController = controller
  // 助手气泡先插入：token 到达后原地追加，形成"边生成边显示"的效果。
  // 注意必须持有数组里的响应式代理引用（list.value[i]），直接改普通对象不会触发视图更新。
  list.value.push({ role: 'assistant', content: '', time: fmtTime(new Date().toISOString()) })
  const assistant = list.value[list.value.length - 1]

  try {
    const result = await chatStream(
      { prompt: text, sessionId: sessionId.value },
      {
        onMeta: (sid) => {
          sessionId.value = sid
          activeSessionId.value = sid
        },
        onToken: (_piece, fullText) => {
          assistant.content = fullText
          scheduleScroll()
        },
        onDone: (payload) => {
          // 后端返回的 reply 与实际落库内容一致，作为最终值覆盖本地累积结果
          if (payload.reply) assistant.content = payload.reply
          if (payload.sessionId) {
            sessionId.value = payload.sessionId
            activeSessionId.value = payload.sessionId
          }
        },
        onToolStart: () => {
          // 工具实时事件用于未来时间线动画；当前以抽屉拉取落库轨迹为准
        },
        onToolEnd: () => {
        },
        onConfirmRequired: (payload) => {
          // 写操作被门禁拦截：立即展示确认卡片，不必等本轮结束
          if (!pendingActions.value.some((item) => item.id === payload.pendingActionId)) {
            pendingActions.value.push({
              id: payload.pendingActionId,
              toolCode: payload.toolCode,
              message: payload.message,
              expireAt: Date.now() + 5 * 60 * 1000,
            })
          }
        },
      },
      controller.signal,
    )
    // 兜底：done 事件缺失时使用接口返回值
    if (result.reply) assistant.content = result.reply
    if (!assistant.content) assistant.content = '（模型未返回内容，请重试或切换更快的模型）'
    assistant.time = fmtTime(new Date().toISOString())
  } catch (e: any) {
    if (controller.signal.aborted) {
      // 用户主动停止：保留已生成部分，与后端落库的"（已停止生成）"语义保持一致
      assistant.content = assistant.content
        ? `${assistant.content}\n\n（已停止生成）`
        : '（已停止生成）'
    } else {
      const message = e?.message || '回复失败，请稍后重试'
      assistant.content = assistant.content ? `${assistant.content}\n\n（${message}）` : `（${message}）`
    }
  } finally {
    // 先复位交互状态：无论后续刷新请求快慢，都不能再让「停止生成」按钮和输入框卡住
    loading.value = false
    streaming.value = false
    abortController = null
    await scrollToBottom()
    // 刷新左侧列表：新会话出现、标题/预览/排序更新（内部已吞掉异常，失败不影响已复位状态）
    await loadSessions()
    // 本轮可能产生新的待确认写操作，结束后以服务端为准刷新卡片
    await loadPendingActions()
    // 流式期间跳过了邮件卡片摘要加载，结束后统一补齐
    nextTick(loadBriefs)
  }
}

/** 停止生成：中断 fetch 读取，后端感知断开后保存已生成内容 */
function stopStream() {
  if (abortController) abortController.abort()
}

/** 流式滚动节流：一帧最多滚动一次，避免高频率 token 触发大量布局计算 */
function scheduleScroll() {
  if (scrollRaf != null) return
  scrollRaf = requestAnimationFrame(() => {
    scrollRaf = null
    if (scrollEl.value) scrollEl.value.scrollTop = scrollEl.value.scrollHeight
  })
}

async function scrollToBottom() {
  await nextTick()
  if (scrollEl.value) scrollEl.value.scrollTop = scrollEl.value.scrollHeight
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    send()
  }
}

/** 新对话：清空界面并断开当前会话，下一条消息由后端新建会话 */
function newSession() {
  if (loading.value) return
  stopPolling()
  sessionId.value = null
  activeSessionId.value = null
  list.value = []
  pendingActions.value = []
  traceItems.value = []
}

onMounted(async () => {
  await refreshActiveModel()
  await loadSessions(true)
})

onUnmounted(() => {
  stopPolling()
  // 离开页面时中断流，避免后台继续占用连接/内存
  if (abortController) abortController.abort()
  if (scrollRaf != null) cancelAnimationFrame(scrollRaf)
})
</script>

<template>
  <div class="chat-wrap">
    <!-- 左侧：历史会话 -->
    <aside class="session-side">
      <div class="side-head">
        <span>历史会话</span>
        <el-button link type="primary" size="small" :disabled="loading" @click="newSession">新对话</el-button>
      </div>
      <div class="side-list" v-loading="sessionsLoading">
        <div v-for="s in sessions" :key="s.id" class="side-item"
             :class="{ active: s.id === activeSessionId }"
             :title="s.title || '未命名会话'"
             @click="selectSession(s.id)">
          <div class="side-title">{{ s.title || '未命名会话' }}</div>
          <div class="side-meta">
            <span class="side-preview">{{ s.lastMessagePreview || '' }}</span>
            <span class="side-time">{{ fmtTime(s.lastMessageAt || s.updateTime) }}</span>
          </div>
        </div>
        <div v-if="!sessionsLoading && sessions.length === 0" class="side-empty">
          暂无历史会话
        </div>
      </div>
    </aside>

    <!-- 右侧：对话区 -->
    <section class="chat-page">
      <!-- 顶部状态栏 -->
      <div class="chat-header">
        <div class="title">
          <el-icon><ChatDotRound /></el-icon>
          <!-- 标题单行展示，超出最大宽度自动省略；title 属性保证悬停仍能看到完整标题 -->
          <span class="head-title" :title="activeSessionTitle">{{ activeSessionTitle }}</span>
          <el-button link type="primary" size="small" :disabled="loading" @click="newSession">
            新对话
          </el-button>
        </div>
        <div class="model-info">
          <el-button link type="primary" size="small" :disabled="!activeSessionId" @click="openTrace">
            执行轨迹
          </el-button>
          <el-tag v-if="pendingActions.length" type="warning" size="small" effect="dark">
            待确认 {{ pendingActions.length }}
          </el-tag>
          <template v-if="activeModel">
            当前模型：
            <!-- 点击模型名直接下拉切换：选中即调用激活接口，不再跳到模型管理页 -->
            <el-select
              :model-value="activeModel?.id"
              class="model-select"
              size="small"
              :loading="switchingModel"
              :disabled="switchingModel"
              @change="onModelChange">
              <el-option
                v-for="m in models"
                :key="m.id"
                :label="`${m.modelName}（${m.modelId}）`"
                :value="m.id"
                :disabled="m.status !== 'ENABLED' && m.id !== activeModel?.id" />
            </el-select>
          </template>
          <template v-else>
            <el-alert type="warning" :closable="false" show-icon>
              当前无激活模型，请先去
              <el-button link type="primary" size="small" @click="router.push('/llm/models')">模型管理</el-button>
              激活一个
            </el-alert>
          </template>
        </div>
      </div>

      <!-- 消息区 -->
      <div class="messages" ref="scrollEl" v-loading="historyLoading">
        <div v-if="list.length === 0 && !historyLoading && !waiting" class="empty">
          <el-icon class="empty-icon"><ChatDotRound /></el-icon>
          <p>开始和当前激活模型对话吧，历史记录会自动保存</p>
        </div>

        <div
          v-for="(msg, idx) in parsedMessages"
          :key="idx"
          class="msg-row"
          :class="[msg.role, { 'mail-msg': hasMailCards(msg) }]"
        >
          <div class="avatar">
            <el-icon v-if="msg.role === 'user'"><User /></el-icon>
            <el-icon v-else><Cpu /></el-icon>
          </div>
          <div class="bubble-wrap">
            <div class="bubble" :class="{ 'mail-bubble': hasMailCards(msg), typing: isStreamingBlank(idx, msg) }">
              <!-- Agent 回复中的邮件表格：渲染为独立卡片 -->
              <template v-if="hasMailCards(msg)">
                <template v-for="(segment, si) in msg.segments" :key="si">
                  <div v-if="segment.type === 'text'" class="bubble-text">{{ segment.text }}</div>
                  <div v-else class="mail-card-grid" :class="{ 'is-detail-open': mailDrawerVisible }">
                    <article
                      v-for="row in (segment.rows || [])"
                      :key="row.key"
                      class="chat-mail-card"
                      :class="{ 'is-hover': hoveredMailKey === row.key }"
                      @mouseenter="onMailCardEnter(row.key)"
                      @mouseleave="onMailCardLeave(row.key)"
                      @click="openMailDetail(row)"
                    >
                      <div class="mail-head">
                        <span class="mail-avatar">{{ (row.from || '?').charAt(0).toUpperCase() }}</span>
                        <span class="mail-from">{{ row.from || '未知发件人' }}</span>
                        <time class="mail-time">{{ row.time }}</time>
                      </div>
                      <div class="mail-title">{{ row.subject || '（无主题）' }}</div>
                      <p class="mail-snippet">{{ snippetOf(row) }}</p>
                      <div class="mail-footer">
                        <el-tag size="small" :type="row.unread ? 'primary' : 'info'" effect="plain">
                          {{ row.unread ? '未读' : '已读' }}
                        </el-tag>
                        <span class="mail-link">查看详情 ›</span>
                      </div>
                    </article>
                  </div>
                </template>
              </template>
              <!-- 流式首字未到：气泡内三点动画；已开始输出：末尾追加闪烁光标 -->
              <template v-else-if="isStreamingBlank(idx, msg)">
                <span></span><span></span><span></span>
              </template>
              <template v-else>
                {{ msg.content }}<span v-if="isStreamingTail(idx, msg)" class="stream-caret"></span>
              </template>
            </div>
            <div class="time">{{ msg.time }}</div>
          </div>
        </div>

        <!-- 打字中动画（刷新后仍在等待后端生成的历史占位消息）；本次流式生成由消息气泡内动画表示 -->
        <div v-if="waiting" class="msg-row assistant">
          <div class="avatar"><el-icon><Cpu /></el-icon></div>
          <div class="bubble-wrap">
            <div class="bubble typing">
              <span></span><span></span><span></span>
            </div>
          </div>
        </div>
      </div>

      <!-- P2：写操作确认卡片 -->
      <div v-if="pendingActions.length" class="confirm-area">
        <el-alert type="warning" :closable="false" show-icon title="有写操作待确认">
          <div v-for="action in pendingActions" :key="action.id" class="confirm-item">
            <div class="confirm-text">
              <b>{{ action.toolCode }}</b>：{{ action.message }}
            </div>
            <div class="confirm-actions">
              <el-button type="primary" size="small" @click="confirmAction(action.id)">确认执行</el-button>
              <el-button size="small" @click="rejectAction(action.id)">取消</el-button>
            </div>
          </div>
        </el-alert>
      </div>

      <!-- 输入区 -->
      <div class="input-area">
        <el-input
          v-model="input"
          type="textarea"
          :rows="3"
          placeholder="输入消息，Enter 发送 / Shift+Enter 换行"
          @keydown="onKeydown"
          resize="none"
          :disabled="loading || waiting || !activeModel"
        />
        <div class="input-footer">
          <span class="tip">对话内容自动保存，刷新页面后可在左侧历史会话中回看</span>
          <div class="input-actions">
            <!-- 流式阶段可随时中断：abort 后前端保留已生成内容，后端同步落库 -->
            <el-button v-if="streaming" type="danger" plain @click="stopStream">停止生成</el-button>
            <el-button type="primary" :loading="loading && !streaming"
                       :disabled="!input.trim() || !activeModel || waiting || streaming"
                       @click="send">发 送</el-button>
          </div>
        </div>
      </div>
    </section>

    <!-- 邮件详情抽屉（只读 IMAP） -->
    <el-drawer v-model="mailDrawerVisible" title="邮件详情" size="640px" @closed="onMailDrawerClosed">
      <div v-loading="mailDetailLoading" class="mail-detail">
        <template v-if="mailDetail">
          <el-descriptions :column="1" border>
            <el-descriptions-item label="主题">{{ mailDetail.subject || '（无主题）' }}</el-descriptions-item>
            <el-descriptions-item label="发件人">
              {{ mailDetail.from || mailDetail.fromAddress || '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="收件人">{{ mailDetail.to || '—' }}</el-descriptions-item>
            <el-descriptions-item v-if="mailDetail.cc" label="抄送">{{ mailDetail.cc }}</el-descriptions-item>
            <el-descriptions-item label="时间">{{ mailDetail.sentDate || '—' }}</el-descriptions-item>
            <el-descriptions-item v-if="(mailDetail.attachments || []).length" label="附件">
              <el-tag v-for="att in mailDetail.attachments" :key="att" size="small" class="mail-att">{{ att }}</el-tag>
            </el-descriptions-item>
          </el-descriptions>
          <pre class="mail-detail-body">{{ mailDetail.body || (mailDetail.hasAttachment ? '（该邮件无正文，内容见附件）' : '（无正文）') }}</pre>
        </template>
        <el-empty v-else-if="!mailDetailLoading" :description="mailDetailError || '暂无内容'" :image-size="80" />
      </div>
    </el-drawer>

    <!-- P2：执行轨迹抽屉 -->
    <el-drawer v-model="traceVisible" title="执行轨迹" size="560px">
      <div v-loading="traceLoading">
        <el-empty v-if="!traceLoading && traceItems.length === 0" description="本会话暂无工具调用" :image-size="80" />
        <el-timeline v-else>
          <el-timeline-item
            v-for="item in traceItems"
            :key="item.id"
            :timestamp="fmtTime(item.createTime)"
            :type="item.success ? 'success' : 'danger'"
          >
            <div class="trace-line">
              <span class="trace-tool">{{ item.toolCode }}</span>
              <el-tag size="small" :type="item.writeOperation ? 'warning' : 'info'" effect="plain">
                {{ item.writeOperation ? '写' : '读' }}
              </el-tag>
              <el-tag size="small" :type="item.success ? 'success' : 'danger'" effect="plain">
                {{ item.success ? '成功' : '失败' }}
              </el-tag>
              <span class="trace-elapsed">{{ item.elapsedMs }} ms</span>
            </div>
            <div v-if="item.queryText" class="trace-query">{{ item.queryText }}</div>
          </el-timeline-item>
        </el-timeline>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.chat-wrap { display: flex; gap: 12px; height: calc(100vh - 100px); }

/* ---------- 左侧历史会话 ---------- */
.session-side {
  width: 230px; flex-shrink: 0;
  display: flex; flex-direction: column;
  background: #fff; border-radius: 8px; overflow: hidden;
}
.side-head {
  padding: 12px 14px; border-bottom: 1px solid #ebeef5;
  display: flex; align-items: center; justify-content: space-between;
  font-size: 14px; font-weight: 600; color: #303133;
}
.side-list { flex: 1; overflow-y: auto; padding: 6px; }
.side-item {
  padding: 8px 10px; border-radius: 6px; cursor: pointer; margin-bottom: 4px;
  transition: background 0.15s;
  /* 允许子元素在窄侧栏内收缩，配合子级的 ellipsis 才能真正截断 */
  min-width: 0;
}
.side-item:hover { background: #f5f7fa; }
.side-item.active { background: #ecf5ff; }
.side-title {
  font-size: 13px; color: #303133; overflow: hidden;
  text-overflow: ellipsis; white-space: nowrap;
  /* 单行截断：中英文、emoji、特殊符号统一由浏览器按字形边界裁剪，末尾自动补省略号 */
  display: block; max-width: 100%; min-width: 0;
}
.side-meta {
  display: flex; justify-content: space-between; align-items: center;
  gap: 6px; margin-top: 2px;
}
.side-preview {
  font-size: 12px; color: #909399; overflow: hidden;
  text-overflow: ellipsis; white-space: nowrap; flex: 1;
  min-width: 0;
}
.side-time { font-size: 12px; color: #c0c4cc; flex-shrink: 0; }
.side-empty { text-align: center; color: #c0c4cc; font-size: 13px; padding: 20px 0; }
/* 响应式：屏幕变窄时同步收窄侧栏，标题仍按容器宽度截断，避免挤压右侧对话区 */
@media (max-width: 1200px) {
  .session-side { width: 200px; }
}
@media (max-width: 992px) {
  .session-side { width: 176px; }
  .chat-wrap { gap: 8px; }
}

/* ---------- 右侧对话区 ---------- */
.chat-page {
  flex: 1; min-width: 0;
  display: flex;
  flex-direction: column;
  background: #fff;
  border-radius: 8px;
  overflow: hidden;
}
.chat-header {
  padding: 16px 20px;
  border-bottom: 1px solid #ebeef5;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  background: #fafafa;
}
/* 标题区可收缩：为内部单行截断提供收缩空间，避免把右侧模型信息挤出容器 */
.title {
  font-size: 16px; font-weight: 600; color: #303133;
  display: flex; align-items: center; gap: 6px;
  flex: 1; min-width: 0; overflow: hidden;
}
/* 会话标题最大显示宽度阈值：桌面端 520px，窄屏按视口宽度收缩；超出部分截断并补省略号 */
.head-title {
  min-width: 0;
  max-width: min(520px, 38vw);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
/* 图标与「新对话」按钮不参与压缩，保证标题再长也不挤变形 */
.title > .el-icon,
.title > .el-button { flex-shrink: 0; }
.model-info {
  display: flex; align-items: center; gap: 8px;
  flex-shrink: 0; flex-wrap: wrap; justify-content: flex-end;
}
/* 顶部模型下拉：宽度与截断后的标题保持协调，窄屏不超出容器 */
.model-select { width: 240px; max-width: 100%; }
/* 窄屏下标题栏允许换行，模型信息整体下移，保持原有左右结构 */
@media (max-width: 992px) {
  .chat-header { flex-wrap: wrap; }
  .head-title { max-width: 100%; }
  .model-info { width: 100%; justify-content: flex-start; }
}
.messages {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  background: #f7f8fa;
}
.empty { height: 100%; display: flex; flex-direction: column; align-items: center; justify-content: center; color: #c0c4cc; }
.empty-icon { font-size: 48px; margin-bottom: 12px; }
.msg-row { display: flex; gap: 10px; margin-bottom: 18px; }
.msg-row.user { flex-direction: row-reverse; }
.avatar {
  width: 36px; height: 36px; border-radius: 50%;
  display: flex; align-items: center; justify-content: center;
  font-size: 18px; color: #fff; flex-shrink: 0;
}
.msg-row.user     .avatar { background: #409EFF; }
.msg-row.assistant .avatar { background: #67C23A; }
.bubble-wrap { max-width: 70%; }
.msg-row.user     .bubble-wrap { display: flex; flex-direction: column; align-items: flex-end; }
.bubble {
  padding: 10px 14px;
  border-radius: 12px;
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.6;
}
.msg-row.user     .bubble { background: #409EFF; color: #fff; border-bottom-right-radius: 4px; }
.msg-row.assistant .bubble { background: #fff; color: #303133; border: 1px solid #ebeef5; border-bottom-left-radius: 4px; }
.time { font-size: 12px; color: #c0c4cc; margin-top: 4px; }

/* ---------- 邮件卡片（Agent 回复中的邮件列表） ---------- */
.msg-row.mail-msg .bubble-wrap { max-width: 92%; }
/* 邮件消息不使用气泡底色，让白色卡片在灰色消息区上形成清晰边界 */
.msg-row.assistant .bubble.mail-bubble {
  background: transparent;
  border: none;
  padding: 0;
  white-space: normal;
  max-width: 100%;
}
.mail-bubble .bubble-text {
  white-space: pre-wrap;
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 10px 14px;
  margin-bottom: 10px;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04);
}
.mail-card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 12px;
}
.chat-mail-card {
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 14px 16px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
  cursor: pointer;
  transition: box-shadow 0.2s, transform 0.2s, border-color 0.2s;
}
.chat-mail-card.is-hover {
  border-color: #c6e2ff;
  box-shadow: 0 6px 16px rgba(64, 158, 255, 0.14);
  transform: translateY(-2px);
}
/* 邮件详情抽屉打开后，卡片即使仍处于 hover 也统一复位，避免视觉上像被选中 */
.mail-card-grid.is-detail-open .chat-mail-card,
.mail-card-grid.is-detail-open .chat-mail-card.is-hover {
  border-color: #ebeef5;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
  transform: none;
}
.mail-head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.mail-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: #409eff;
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}
.mail-from {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mail-time {
  flex: none;
  font-size: 12px;
  color: #909399;
  white-space: nowrap;
}
.mail-title {
  margin: 10px 0 6px;
  font-size: 14px;
  font-weight: 600;
  color: #303133;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mail-snippet {
  margin: 0 0 10px;
  font-size: 13px;
  line-height: 1.6;
  color: #606266;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.mail-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
}
.mail-link {
  font-size: 12px;
  color: #409eff;
}
.mail-detail-body {
  margin: 14px 0 0;
  padding: 12px 14px;
  background: #f5f7fa;
  border-radius: 6px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
  max-height: 60vh;
  overflow: auto;
}
.mail-att { margin: 0 6px 6px 0; }

@media (max-width: 768px) {
  .msg-row.mail-msg .bubble-wrap { max-width: 100%; }
  .mail-card-grid { grid-template-columns: 1fr; }
}

/* 打字中动画 */
.typing { padding: 14px 16px; }
.typing span {
  display: inline-block;
  width: 6px; height: 6px; border-radius: 50%;
  background: #909399; margin: 0 2px;
  animation: bounce 1.2s infinite ease-in-out;
}
.typing span:nth-child(2) { animation-delay: 0.15s; }
.typing span:nth-child(3) { animation-delay: 0.3s; }
@keyframes bounce { 0%,80%,100% { transform: translateY(0); } 40% { transform: translateY(-6px); } }

/* 流式输出中的光标：跟随最新 token 闪烁 */
.stream-caret {
  display: inline-block;
  width: 2px;
  height: 14px;
  margin-left: 2px;
  vertical-align: text-bottom;
  background: #67c23a;
  animation: caret-blink 1s steps(1) infinite;
}
@keyframes caret-blink { 0%, 50% { opacity: 1; } 50.01%, 100% { opacity: 0; } }

.input-area {
  padding: 12px 20px;
  border-top: 1px solid #ebeef5;
  background: #fff;
}
.input-footer {
  display: flex; justify-content: space-between; align-items: center;
  margin-top: 8px;
}
.input-actions { display: flex; align-items: center; gap: 8px; }
.tip { color: #909399; font-size: 12px; }

/* ---------- P2：确认卡片与执行轨迹 ---------- */
.confirm-area { padding: 8px 20px 0; }
.confirm-item {
  display: flex; justify-content: space-between; align-items: center;
  gap: 12px; padding: 6px 0;
}
.confirm-text { font-size: 13px; color: #606266; }
.confirm-actions { flex: none; display: flex; gap: 8px; }
.trace-line { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.trace-tool { font-weight: 600; color: #303133; }
.trace-elapsed { color: #909399; font-size: 12px; }
.trace-query {
  margin-top: 4px; color: #909399; font-size: 12px;
  word-break: break-all; line-height: 1.5;
}
</style>
