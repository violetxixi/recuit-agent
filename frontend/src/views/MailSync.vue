<script setup lang="ts">
/**
 * 邮件同步页（独立模块，仅普通用户使用，Agent 无权访问）。
 * <p>
 * 布局：
 * - 左侧：当前账号绑定的邮箱列表 + 同步状态（本地邮件数 / 最近同步时间 / 失败原因）；
 * - 右侧：所选邮箱的本地邮件卡片列表（关键词搜索 + 分页），支持查看详情与删除本地副本。
 * <p>
 * 同步策略：默认走定时增量（后端每 15 分钟一次），本页提供"增量同步 / 全量同步"手动触发；
 * 全量同步会清空该邮箱本地副本后从 UID 1 重扫，用于修复数据。
 */
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteLocalMessage, getMessageDetail, listMessages, listSyncAccounts, syncMailbox,
} from '@/api/mailSync'
import type { MailMessageDetail, MailMessageItem, SyncAccount } from '@/api/mailSync'

// ==================== 邮箱账号 ====================
const accounts = ref<SyncAccount[]>([])
const accountsLoading = ref(false)
const activeId = ref<number | null>(null)
/** 正在同步的邮箱 id 集合：同一时间可能只有一个（后端也会互斥） */
const syncingIds = ref<number[]>([])

const activeAccount = computed(
  () => accounts.value.find((a) => a.mailboxId === activeId.value) || null,
)
const isSyncing = computed(
  () => activeId.value != null && syncingIds.value.includes(activeId.value),
)
const canSync = computed(
  () => !!activeAccount.value?.imapConfigured && !isSyncing.value,
)

// ==================== 邮件列表 ====================
const messages = ref<MailMessageItem[]>([])
const msgLoading = ref(false)
const keyword = ref('')
const page = ref(1)
const size = ref(20)
const total = ref(0)

// ==================== 详情抽屉 ====================
const drawer = reactive({
  visible: false,
  loading: false,
  data: null as MailMessageDetail | null,
})

// ==================== 数据加载 ====================
/**
 * 加载邮箱账号列表。
 *
 * @param silent true=后台静默刷新（轮询用），不显示 loading 遮罩
 */
async function loadAccounts(silent = false) {
  if (!silent) accountsLoading.value = true
  try {
    const res = await listSyncAccounts()
    accounts.value = res.data || []
    // 当前选中邮箱不存在时，自动选中第一个
    if (!accounts.value.some((a) => a.mailboxId === activeId.value)) {
      activeId.value = accounts.value.length ? accounts.value[0].mailboxId : null
      if (activeId.value != null) await loadMessages()
    }
    // 有邮箱正在同步（可能是定时任务触发）→ 开启轮询，完成后自动刷新列表
    syncPolling()
  } finally {
    if (!silent) accountsLoading.value = false
  }
}

// ==================== 同步状态轮询 ====================
/** 轮询定时器：只在存在 SYNCING 状态时运行 */
let pollTimer: ReturnType<typeof setInterval> | null = null
/** 轮询次数上限（3s × 100 ≈ 5 分钟），防止异常残留的 SYNCING 状态导致无限轮询 */
let pollCount = 0

function syncPolling() {
  const anySyncing = accounts.value.some((a) => a.syncStatus === 'SYNCING')
  if (!anySyncing || pollTimer != null) return
  pollCount = 0
  pollTimer = setInterval(async () => {
    pollCount += 1
    const activeWasSyncing = activeAccount.value?.syncStatus === 'SYNCING'
    try {
      await loadAccounts(true)
      // 当前邮箱从"同步中"变为完成/失败 → 拉一次最新的邮件列表
      if (activeWasSyncing && activeAccount.value?.syncStatus !== 'SYNCING') {
        await loadMessages()
      }
    } catch {
      // 单轮失败忽略，下一轮继续
    }
    if (!accounts.value.some((a) => a.syncStatus === 'SYNCING') || pollCount >= 100) {
      stopPolling()
    }
  }, 3000)
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

async function loadMessages() {
  if (activeId.value == null) {
    messages.value = []
    total.value = 0
    return
  }
  msgLoading.value = true
  try {
    const res = await listMessages(activeId.value, {
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value,
    })
    messages.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    msgLoading.value = false
  }
}

function selectAccount(mailboxId: number) {
  if (activeId.value === mailboxId) return
  activeId.value = mailboxId
  keyword.value = ''
  page.value = 1
  loadMessages()
}

function handleSearch() {
  page.value = 1
  loadMessages()
}

function handleSizeChange() {
  page.value = 1
  loadMessages()
}

// ==================== 同步 ====================
async function handleSync(full: boolean) {
  const account = activeAccount.value
  if (!account || !account.imapConfigured) return

  if (full) {
    try {
      await ElMessageBox.confirm(
        '全量同步会清空该邮箱的本地邮件副本并从服务端重新拉取，是否继续？',
        '全量同步确认',
        { type: 'warning' },
      )
    } catch {
      return
    }
  }

  syncingIds.value = [...syncingIds.value, account.mailboxId]
  try {
    const res = await syncMailbox(account.mailboxId, full)
    ElMessage.success(res.data?.message || '同步完成')
    await loadAccounts()
    await loadMessages()
  } catch {
    // request.ts 已统一提示；同步失败原因也会写入左侧账号状态
    await loadAccounts()
  } finally {
    syncingIds.value = syncingIds.value.filter((id) => id !== account.mailboxId)
  }
}

// ==================== 详情 / 删除 ====================
async function openDetail(row: MailMessageItem) {
  drawer.visible = true
  drawer.loading = true
  drawer.data = null
  try {
    const res = await getMessageDetail(row.id)
    drawer.data = res.data
    // 本地已读状态已变化，刷新列表标记
    row.isRead = 1
  } finally {
    drawer.loading = false
  }
}

async function handleDelete(row: MailMessageItem) {
  try {
    await ElMessageBox.confirm(
      '仅删除本地副本，不会删除服务端邮件（下次全量同步会重新拉回）。是否继续？',
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await deleteLocalMessage(row.id)
    ElMessage.success('已删除本地副本')
    await loadMessages()
    await loadAccounts()
  } catch {
    /* request.ts 已提示 */
  }
}

// ==================== 展示辅助 ====================
/** ISO 时间 -> yyyy-MM-dd HH:mm:ss */
function fmt(value?: string | null) {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 19)
}

/** 头像占位文字：优先发件人姓名首字，其次邮箱首字母 */
function avatarText(row: MailMessageItem) {
  const name = (row.fromName || row.fromAddr || '?').trim()
  return name.charAt(0).toUpperCase()
}

function statusTagType(status?: string): 'success' | 'warning' | 'danger' | 'info' {
  switch (status) {
    case 'SUCCESS': return 'success'
    case 'FAILED': return 'danger'
    case 'SYNCING': return 'warning'
    default: return 'info'
  }
}

function statusText(status?: string) {
  switch (status) {
    case 'SUCCESS': return '同步成功'
    case 'FAILED': return '同步失败'
    case 'SYNCING': return '同步中'
    default: return '未同步'
  }
}

onMounted(loadAccounts)
onUnmounted(stopPolling)
</script>

<template>
  <div class="page-header">
    <h3>邮件同步</h3>
  </div>

  <div class="mail-sync">
    <!-- 左侧：邮箱账号与同步状态 -->
    <el-card v-loading="accountsLoading" shadow="never" class="accounts-card">
      <template #header>
        <div class="card-title">
          <span>邮箱账号（{{ accounts.length }}）</span>
          <el-button link type="primary" @click="loadAccounts">刷新</el-button>
        </div>
      </template>

      <el-empty v-if="!accounts.length" description="暂无绑定邮箱，请先到邮箱绑定页添加" :image-size="70" />

      <div
        v-for="a in accounts"
        :key="a.mailboxId"
        class="account-item"
        :class="{ active: a.mailboxId === activeId }"
        @click="selectAccount(a.mailboxId)"
      >
        <div class="account-top">
          <span class="account-email">
            {{ a.email }}
            <el-tag v-if="a.isDefault === 1" size="small" type="success">默认</el-tag>
          </span>
          <el-tag size="small" :type="statusTagType(a.syncStatus)">{{ statusText(a.syncStatus) }}</el-tag>
        </div>
        <div class="account-meta">
          <span>本地 {{ a.messageCount }} 封</span>
          <span>UID {{ a.lastUid ?? 0 }}</span>
        </div>
        <div class="account-meta">
          <span>最近同步：{{ fmt(a.lastSyncAt) }}</span>
        </div>
        <el-alert
          v-if="!a.imapConfigured"
          type="warning"
          :closable="false"
          show-icon
          title="未配置 IMAP，无法同步"
          class="account-alert"
        />
        <div v-if="a.syncStatus === 'FAILED' && a.syncError" class="account-error">
          {{ a.syncError }}
        </div>
      </div>
    </el-card>

    <!-- 右侧：邮件列表 -->
    <el-card shadow="never" class="messages-card">
      <template #header>
        <div class="card-title header-wrap">
          <span>{{ activeAccount ? activeAccount.email : '邮件列表' }}</span>
          <div class="toolbar">
            <el-input
              v-model="keyword"
              placeholder="搜索主题 / 正文 / 发件人"
              clearable
              style="width: 220px"
              @keyup.enter="handleSearch"
              @clear="handleSearch"
            />
            <el-button @click="handleSearch">搜索</el-button>
            <el-button type="primary" plain :loading="isSyncing" :disabled="!canSync" @click="handleSync(false)">
              增量同步
            </el-button>
            <el-button type="warning" plain :loading="isSyncing" :disabled="!canSync" @click="handleSync(true)">
              全量同步
            </el-button>
          </div>
        </div>
      </template>

      <el-alert v-if="!activeAccount" type="info" :closable="false" show-icon title="请先在左侧选择一个邮箱" />
      <template v-else>
        <el-alert
          v-if="activeAccount?.syncStatus === 'SYNCING'"
          type="info"
          :closable="false"
          show-icon
          title="正在从邮箱服务器拉取邮件，首次或全量同步可能需要较长时间；完成后列表会自动刷新"
          class="syncing-tip"
        />
        <!-- 邮件卡片列表：每封邮件独立成卡，点击卡片查看详情 -->
        <div v-loading="msgLoading" class="mail-list">
          <el-empty
            v-if="!msgLoading && !messages.length"
            description="暂无邮件"
            :image-size="80"
          />

          <article
            v-for="row in messages"
            :key="row.id"
            class="mail-card"
            :class="{ unread: row.isRead !== 1 }"
            @click="openDetail(row)"
          >
            <div class="mail-card-head">
              <div class="sender">
                <el-avatar :size="38" class="sender-avatar">{{ avatarText(row) }}</el-avatar>
                <div class="sender-info">
                  <span class="sender-name">{{ row.fromName || row.fromAddr || '未知发件人' }}</span>
                  <span v-if="row.fromName && row.fromAddr" class="sender-addr">{{ row.fromAddr }}</span>
                </div>
              </div>
              <time class="mail-time">{{ fmt(row.receivedAt || row.sentAt) }}</time>
            </div>

            <div class="mail-subject">
              <span v-if="row.isRead !== 1" class="unread-dot" title="未读" />
              <span class="subject-text">{{ row.subject || '（无主题）' }}</span>
              <el-tag v-if="row.hasAttachment === 1" size="small" type="info" effect="plain" class="att-tag">
                附件
              </el-tag>
            </div>

            <p class="mail-snippet">{{ row.snippet || '（无摘要内容）' }}</p>

            <div class="mail-card-footer">
              <el-tag :type="row.isRead === 1 ? 'info' : 'primary'" size="small" effect="plain">
                {{ row.isRead === 1 ? '已读' : '未读' }}
              </el-tag>
              <div class="card-actions" @click.stop>
                <el-button link type="primary" @click="openDetail(row)">查看详情</el-button>
                <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
              </div>
            </div>
          </article>
        </div>

        <div class="pager">
          <el-pagination
            v-model:current-page="page"
            v-model:page-size="size"
            background
            layout="total, prev, pager, next, sizes"
            :total="total"
            :page-sizes="[10, 20, 50, 100]"
            @current-change="loadMessages"
            @size-change="handleSizeChange"
          />
        </div>
      </template>
    </el-card>
  </div>

  <!-- 邮件详情抽屉 -->
  <el-drawer v-model="drawer.visible" :title="drawer.data?.subject || '邮件详情'" size="50%">
    <div v-loading="drawer.loading" class="detail-wrap">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="发件人">
          {{ drawer.data?.fromName || '—' }}
          <span v-if="drawer.data?.fromAddr" class="sub">（{{ drawer.data.fromAddr }}）</span>
        </el-descriptions-item>
        <el-descriptions-item label="收件人">{{ drawer.data?.toAddr || '—' }}</el-descriptions-item>
        <el-descriptions-item label="所属邮箱">{{ drawer.data?.mailboxEmail || '—' }}</el-descriptions-item>
        <el-descriptions-item label="发送时间">{{ fmt(drawer.data?.sentAt) }}</el-descriptions-item>
        <el-descriptions-item label="入库时间">{{ fmt(drawer.data?.receivedAt) }}</el-descriptions-item>
        <el-descriptions-item label="附件">
          {{ drawer.data?.hasAttachment === 1 ? '含附件' : '无' }}
        </el-descriptions-item>
      </el-descriptions>

      <div class="body-label">正文</div>
      <pre class="mail-body">{{ drawer.data?.body || '（无正文）' }}</pre>
    </div>
  </el-drawer>
</template>

<style scoped>
.mail-sync {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.accounts-card {
  width: 320px;
  flex: none;
}
.messages-card {
  flex: 1;
  min-width: 0;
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
.account-item {
  padding: 10px 12px;
  margin-bottom: 8px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.15s;
}
.account-item:hover {
  border-color: #409eff;
}
.account-item.active {
  border-color: #409eff;
  background: #ecf5ff;
}
.account-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}
.account-email {
  font-weight: 600;
  word-break: break-all;
}
.account-meta {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: #909399;
  margin-top: 4px;
}
.account-alert {
  margin-top: 8px;
  padding: 4px 8px;
}
.account-error {
  margin-top: 6px;
  font-size: 12px;
  color: #f56c6c;
  word-break: break-all;
}
.unread-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #409eff;
  flex: none;
}

/* ---------- 邮件卡片列表 ---------- */
.mail-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 14px;
  min-height: 200px;
  background: #f5f7fa;
  border-radius: 8px;
}
.mail-card {
  padding: 16px 20px;
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04);
  cursor: pointer;
  transition: box-shadow 0.2s, transform 0.2s, border-color 0.2s;
}
.mail-card:hover {
  border-color: #c6e2ff;
  box-shadow: 0 6px 16px rgba(64, 158, 255, 0.12);
  transform: translateY(-2px);
}
.mail-card.unread {
  border-left: 3px solid #409eff;
  background: #fbfdff;
}
.mail-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.sender {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.sender-avatar {
  flex: none;
  background: #409eff;
  color: #fff;
  font-weight: 600;
}
.sender-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.sender-name {
  font-size: 14px;
  font-weight: 600;
  color: #303133;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sender-addr {
  font-size: 12px;
  color: #909399;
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
.mail-subject {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px 0 6px;
  font-size: 15px;
  font-weight: 600;
  color: #303133;
}
.subject-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.att-tag {
  flex: none;
}
.mail-snippet {
  margin: 0 0 12px;
  color: #606266;
  font-size: 13px;
  line-height: 1.6;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.mail-card-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
}
.card-actions {
  display: flex;
  align-items: center;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
.syncing-tip {
  margin-bottom: 10px;
}
.detail-wrap {
  min-height: 200px;
}
.sub {
  color: #909399;
}
.body-label {
  margin: 16px 0 8px;
  font-weight: 600;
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
  max-height: 60vh;
  overflow: auto;
}

/* ---------- 响应式适配 ---------- */
@media (max-width: 1100px) {
  .toolbar {
    flex-wrap: wrap;
  }
  .toolbar :deep(.el-input) {
    width: 100% !important;
  }
}
@media (max-width: 900px) {
  /* 小屏时邮箱列表与邮件卡片上下堆叠，避免左右挤压导致卡片错乱 */
  .mail-sync {
    flex-direction: column;
  }
  .accounts-card {
    width: 100%;
  }
  .mail-card {
    padding: 14px;
  }
}
@media (max-width: 560px) {
  .mail-list {
    padding: 10px;
    gap: 10px;
  }
  .mail-card-head {
    flex-direction: column;
    align-items: flex-start;
    gap: 6px;
  }
  .mail-subject {
    font-size: 14px;
  }
  .mail-card-footer {
    flex-wrap: wrap;
    gap: 8px;
  }
}
</style>
