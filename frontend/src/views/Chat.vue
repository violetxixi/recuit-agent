<script setup lang="ts">
/**
 * 聊天页 —— 左侧历史会话 + 右侧对话区。
 * <p>
 * 数据来源分两个接口：
 * 1. api/llm.ts chat()：发消息，后端同步返回 { sessionId, reply }，对话自动落库；
 * 2. api/conversation.ts：进入页面拉取历史会话列表，点会话按 id 正序分页拉全量消息。
 * 进入页面默认打开最近一个会话，因此刷新/重新进入都能看到过往全部聊天记录。
 */
import { onMounted, nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { chat, listModels } from '@/api/llm'
import type { LlmModel } from '@/api/llm'
import { listMessages, listSessions } from '@/api/conversation'
import type { ConversationMessage, SessionItem } from '@/api/conversation'

interface Msg { role: 'user' | 'assistant'; content: string; time: string }

/** 历史消息一次拉取条数；超过则继续翻页，保证"完整上下文" */
const MESSAGE_PAGE_SIZE = 200

const list = ref<Msg[]>([])
const input = ref('')
const loading = ref(false)
const activeModel = ref<LlmModel | null>(null)
/** 当前会话 id：null 表示还没落库，下一条消息会新建会话 */
const sessionId = ref<number | null>(null)
/** 左侧高亮的会话 id（新对话时为 null） */
const activeSessionId = ref<number | null>(null)
const sessions = ref<SessionItem[]>([])
const sessionsLoading = ref(false)
const historyLoading = ref(false)
const scrollEl = ref<HTMLElement>()
const router = useRouter()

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

async function refreshActiveModel() {
  try {
    const all = (await listModels()).data || []
    activeModel.value = all.find((m) => m.isActive === 1) || null
  } catch { /* listModels 失败（401 等）request.ts 已处理 */ }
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

/** 打开某个会话：按 id 正序分页拉全量消息并渲染 */
async function selectSession(id: number) {
  if (loading.value || historyLoading.value) return
  activeSessionId.value = id
  sessionId.value = id
  historyLoading.value = true
  try {
    const all: ConversationMessage[] = []
    let page = 1
    // 后端单页上限会被收敛，循环翻页直到取满 total 或拿不满一页
    while (true) {
      const res = await listMessages(id, page, MESSAGE_PAGE_SIZE)
      const records = res.data?.records || []
      all.push(...records)
      const total = res.data?.total ?? all.length
      if (records.length < MESSAGE_PAGE_SIZE || all.length >= total) break
      page++
    }
    list.value = all
      // SYSTEM/TOOL 属于内部消息，界面只展示用户与助手
      .filter((m) => m.role === 'USER' || m.role === 'ASSISTANT')
      .map((m) => ({
        role: m.role === 'USER' ? 'user' : 'assistant',
        content: m.content,
        time: fmtTime(m.createTime),
      }))
    await scrollToBottom()
  } catch {
    list.value = []
  } finally {
    historyLoading.value = false
  }
}

async function send() {
  const text = input.value.trim()
  if (!text) return
  if (!activeModel.value) {
    ElMessage.warning('请先在模型管理页激活一个模型')
    return
  }
  list.value.push({ role: 'user', content: text, time: fmtTime(new Date().toISOString()) })
  input.value = ''
  loading.value = true
  await scrollToBottom()

  try {
    const res = await chat({ prompt: text, sessionId: sessionId.value })
    const data = res.data
    // 首次对话后端会返回新建的 sessionId，后续消息沿用它
    if (data?.sessionId) {
      sessionId.value = data.sessionId
      activeSessionId.value = data.sessionId
    }
    list.value.push({ role: 'assistant', content: data?.reply ?? '', time: fmtTime(new Date().toISOString()) })
    // 刷新左侧列表：新会话出现、标题/预览/排序更新
    await loadSessions()
  } catch (e: any) {
    // request.ts 已弹后端 403/401 错误；这里额外给个兜底
    const code = e?.response?.data?.code ?? 0
    if (code === 403) {
      // 激活模型对当前用户不可见（极端缓存污染），引导去模型管理
      activeModel.value = null
      ElMessage.warning('当前激活模型对你不可见，请去模型管理页重新激活')
      router.push('/llm/models')
    } else {
      const isTimeout = String(e?.message || '').toLowerCase().includes('timeout')
      list.value.push({
        role: 'assistant',
        content: isTimeout
          ? '（等待模型响应超时：当前模型生成较慢，可重试或去模型管理切换更快的模型）'
          : '（回复失败，请稍后重试）',
        time: fmtTime(new Date().toISOString()),
      })
    }
  } finally {
    loading.value = false
    await scrollToBottom()
  }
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
  sessionId.value = null
  activeSessionId.value = null
  list.value = []
}

onMounted(async () => {
  await refreshActiveModel()
  await loadSessions(true)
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
             :title="s.title"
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
          <span>{{ sessions.find((s) => s.id === activeSessionId)?.title || '智能对话' }}</span>
          <el-button link type="primary" size="small" :disabled="loading" @click="newSession">
            新对话
          </el-button>
        </div>
        <div class="model-info">
          <template v-if="activeModel">
            当前模型：
            <el-tag :type="activeModel.modelScope === 'BUILTIN' ? 'info' : (activeModel.modelScope === 'PLATFORM' ? 'success' : 'warning')"
                     size="small">
              {{ activeModel.modelName }}（{{ activeModel.modelId }}）
            </el-tag>
            <el-button link type="primary" size="small" @click="router.push('/llm/models')">切换模型</el-button>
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
        <div v-if="list.length === 0 && !historyLoading" class="empty">
          <el-icon class="empty-icon"><ChatDotRound /></el-icon>
          <p>开始和当前激活模型对话吧，历史记录会自动保存</p>
        </div>

        <div v-for="(msg, idx) in list" :key="idx" class="msg-row" :class="msg.role">
          <div class="avatar">
            <el-icon v-if="msg.role === 'user'"><User /></el-icon>
            <el-icon v-else><Cpu /></el-icon>
          </div>
          <div class="bubble-wrap">
            <div class="bubble">{{ msg.content }}</div>
            <div class="time">{{ msg.time }}</div>
          </div>
        </div>

        <!-- 打字中动画 -->
        <div v-if="loading" class="msg-row assistant">
          <div class="avatar"><el-icon><Cpu /></el-icon></div>
          <div class="bubble-wrap">
            <div class="bubble typing">
              <span></span><span></span><span></span>
            </div>
          </div>
        </div>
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
          :disabled="loading || !activeModel"
        />
        <div class="input-footer">
          <span class="tip">对话内容自动保存，刷新页面后可在左侧历史会话中回看</span>
          <el-button type="primary" :loading="loading" :disabled="!input.trim() || !activeModel"
                     @click="send">发 送</el-button>
        </div>
      </div>
    </section>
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
}
.side-item:hover { background: #f5f7fa; }
.side-item.active { background: #ecf5ff; }
.side-title {
  font-size: 13px; color: #303133; overflow: hidden;
  text-overflow: ellipsis; white-space: nowrap;
}
.side-meta {
  display: flex; justify-content: space-between; align-items: center;
  gap: 6px; margin-top: 2px;
}
.side-preview {
  font-size: 12px; color: #909399; overflow: hidden;
  text-overflow: ellipsis; white-space: nowrap; flex: 1;
}
.side-time { font-size: 12px; color: #c0c4cc; flex-shrink: 0; }
.side-empty { text-align: center; color: #c0c4cc; font-size: 13px; padding: 20px 0; }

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
  background: #fafafa;
}
.title { font-size: 16px; font-weight: 600; color: #303133; display: flex; align-items: center; gap: 6px; }
.model-info { display: flex; align-items: center; gap: 8px; }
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

.input-area {
  padding: 12px 20px;
  border-top: 1px solid #ebeef5;
  background: #fff;
}
.input-footer {
  display: flex; justify-content: space-between; align-items: center;
  margin-top: 8px;
}
.tip { color: #909399; font-size: 12px; }
</style>
