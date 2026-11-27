<template>
  <div class="chat-page">
    <el-card class="sessions" shadow="never">
      <div class="session-head">
        <span>会话</span>
        <el-button size="small" @click="newSession">新对话</el-button>
      </div>
      <el-empty v-if="!sessions.length" description="暂无会话" :image-size="60" />
      <div
        v-for="item in sessions"
        :key="item.sessionNo"
        :class="['session-item', { active: item.sessionNo === sessionNo }]"
        @click="selectSession(item.sessionNo)"
      >
        <div class="session-main">
          <div class="session-title">{{ item.title }}</div>
          <div class="session-time">{{ formatTime(item.lastActiveTime) }}</div>
        </div>
        <div class="session-actions">
          <el-button link size="small" @click.stop="renameSession(item)">改名</el-button>
          <el-button link size="small" type="danger" @click.stop="removeSession(item)">删除</el-button>
        </div>
      </div>
    </el-card>

    <el-card class="panel" shadow="never">
      <div ref="listRef" class="messages">
        <el-empty v-if="!messages.length" description="试试问：查询最近的面试邮件" />
        <div v-for="(msg, index) in messages" :key="index" :class="['msg', msg.role === 'USER' ? 'mine' : 'assistant']">
          <div class="bubble">{{ msg.content }}</div>
          <div v-if="msg.card" class="card">
            <div class="card-title">{{ msg.card.title }}</div>
            <div v-for="(item, idx) in msg.card.items" :key="idx" class="card-item">
              <span v-for="(value, key) in item" :key="key" class="kv">{{ key }}：{{ value }}</span>
            </div>
            <div v-if="msg.card.type === 'APPROVAL'" class="card-actions">
              <template v-if="!msg.card.meta || msg.card.meta.status === 'PENDING'">
                <el-button size="small" type="primary" @click="handleApproval(msg, 'APPROVE')">通过</el-button>
                <el-button size="small" type="danger" @click="handleApproval(msg, 'REJECT')">驳回</el-button>
              </template>
              <span v-else class="card-status">审批状态：{{ msg.card.meta.status }}</span>
            </div>
          </div>
        </div>
        <div v-if="streaming && !currentContent" class="msg assistant">
          <div class="bubble typing">正在生成…</div>
        </div>
      </div>
      <div class="input-row">
        <el-input
          v-model="input"
          type="textarea"
          :rows="2"
          resize="none"
          placeholder="输入问题，Enter 发送，Shift+Enter 换行"
          @keydown.enter.exact.prevent="send"
        />
        <el-button type="primary" :loading="streaming" :disabled="!input.trim()" @click="send">发送</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { agentApi, approvalApi } from '../api'

const sessions = ref([])
const sessionNo = ref('')
const messages = ref([])
const input = ref('')
const streaming = ref(false)
const currentContent = ref('')
const listRef = ref(null)

function formatTime(value) {
  return value ? String(value).replace('T', ' ').slice(0, 16) : ''
}

async function loadSessions() {
  sessions.value = await agentApi.sessions()
}

async function selectSession(no) {
  sessionNo.value = no
  const list = await agentApi.messages(no)
  messages.value = list.map((item) => ({
    role: item.role,
    content: item.content,
    card: item.cardJson ? safeParse(item.cardJson) : null
  }))
  scrollToBottom()
}

function newSession() {
  sessionNo.value = ''
  messages.value = []
  input.value = ''
}

async function renameSession(item) {
  try {
    const { value } = await ElMessageBox.prompt('输入新的会话标题', '重命名会话', {
      inputValue: item.title,
      inputValidator: (val) => (val && val.trim() ? true : '标题不能为空')
    })
    const updated = await agentApi.renameSession(item.sessionNo, value.trim())
    item.title = updated.title
    ElMessage.success('已重命名')
  } catch (e) {
    // 取消或失败
  }
}

async function removeSession(item) {
  try {
    await ElMessageBox.confirm(`确认删除会话「${item.title}」？`, '删除会话', { type: 'warning' })
    await agentApi.deleteSession(item.sessionNo)
    if (sessionNo.value === item.sessionNo) {
      newSession()
    }
    await loadSessions()
    ElMessage.success('已删除')
  } catch (e) {
    // 取消或失败
  }
}

async function handleApproval(msg, action) {
  const meta = msg.card?.meta || {}
  if (!meta.approvalId) {
    ElMessage.error('未找到审批单，请到审批中心处理')
    return
  }
  let comment = ''
  if (action === 'REJECT') {
    try {
      const { value } = await ElMessageBox.prompt('请填写驳回意见', '驳回审批', {
        inputValidator: (val) => (val && val.trim() ? true : '驳回意见不能为空')
      })
      comment = value.trim()
    } catch (e) {
      return
    }
  }
  try {
    const updated = await approvalApi.handle(meta.approvalId, { action, comment })
    meta.status = updated?.status || (action === 'APPROVE' ? 'APPROVED' : 'REJECTED')
    if (meta.status === 'PENDING') {
      ElMessage.success('已通过第一位审批，等待复核')
    } else {
      ElMessage.success(action === 'APPROVE' ? '已通过' : '已驳回')
    }
  } catch (e) {
    ElMessage.error(e.message || '审批失败')
  }
}

function safeParse(text) {
  try {
    return JSON.parse(text)
  } catch (e) {
    return null
  }
}

function scrollToBottom() {
  nextTick(() => {
    if (listRef.value) {
      listRef.value.scrollTop = listRef.value.scrollHeight
    }
  })
}

function appendAssistant(content) {
  currentContent.value += content
  const last = messages.value[messages.value.length - 1]
  if (last && last.role === 'ASSISTANT' && last.streaming) {
    last.content = currentContent.value
  }
  scrollToBottom()
}

function handleEvent(raw) {
  let event = 'message'
  let data = ''
  raw.replace(/\r/g, '').split('\n').forEach((line) => {
    if (line.startsWith('event:')) {
      event = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      data += line.slice(5).trim()
    }
  })
  if (!data) {
    return
  }
  let payload
  try {
    payload = JSON.parse(data)
  } catch (e) {
    return
  }
  const last = messages.value[messages.value.length - 1]
  if (event === 'delta') {
    appendAssistant(payload.content || '')
  } else if (event === 'card') {
    if (last) {
      last.card = payload
    }
  } else if (event === 'approval_required') {
    ElMessage.warning(`操作需要审批（${payload.toolCode}），可在对话卡片中直接处理`)
  } else if (event === 'done') {
    if (payload.sessionNo) {
      sessionNo.value = payload.sessionNo
    }
  } else if (event === 'error') {
    ElMessage.error(payload.message || '对话失败')
    appendAssistant(`\n[错误] ${payload.message || '对话失败'}`)
  }
}

async function send() {
  const message = input.value.trim()
  if (!message || streaming.value) {
    return
  }
  input.value = ''
  streaming.value = true
  currentContent.value = ''
  messages.value.push({ role: 'USER', content: message, card: null })
  messages.value.push({ role: 'ASSISTANT', content: '', card: null, streaming: true })
  messages.value[messages.value.length - 1].content = ''
  scrollToBottom()
  try {
    const response = await fetch('/recruit/agent/chat', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${localStorage.getItem('recruit_token')}`
      },
      body: JSON.stringify({ sessionNo: sessionNo.value || undefined, message })
    })
    if (!response.ok || !response.body) {
      throw new Error(`请求失败：${response.status}`)
    }
    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    while (true) {
      const { done, value } = await reader.read()
      if (done) {
        break
      }
      buffer += decoder.decode(value, { stream: true })
      let index = buffer.indexOf('\n\n')
      while (index >= 0) {
        handleEvent(buffer.slice(0, index).trim())
        buffer = buffer.slice(index + 2)
        index = buffer.indexOf('\n\n')
      }
    }
    if (buffer.trim()) {
      handleEvent(buffer.trim())
    }
    const last = messages.value[messages.value.length - 1]
    if (last && !last.content) {
      last.content = '（无回复）'
    }
    await loadSessions()
  } catch (e) {
    ElMessage.error(e.message || '网络异常')
  } finally {
    streaming.value = false
    const last = messages.value[messages.value.length - 1]
    if (last) {
      last.streaming = false
    }
    scrollToBottom()
  }
}

onMounted(loadSessions)
</script>

<style scoped>
.chat-page {
  display: grid;
  grid-template-columns: 240px 1fr;
  gap: 12px;
  height: calc(100vh - 110px);
}
.sessions {
  overflow: auto;
}
.session-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  margin-bottom: 8px;
}
.session-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 8px;
  border-radius: 6px;
  cursor: pointer;
}
.session-main {
  min-width: 0;
  flex: 1;
}
.session-actions {
  display: none;
  flex-shrink: 0;
}
.session-item:hover .session-actions {
  display: flex;
}
.session-item:hover,
.session-item.active {
  background: #ecf5ff;
}
.session-title {
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.session-time {
  font-size: 11px;
  color: #909399;
}
.panel {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.messages {
  flex: 1;
  overflow: auto;
  padding: 4px;
}
.msg {
  display: flex;
  flex-direction: column;
  margin-bottom: 12px;
}
.msg.mine {
  align-items: flex-end;
}
.msg.assistant {
  align-items: flex-start;
}
.bubble {
  max-width: 720px;
  padding: 10px 12px;
  border-radius: 8px;
  background: #f4f4f5;
  white-space: pre-wrap;
  line-height: 1.6;
  font-size: 13px;
}
.msg.mine .bubble {
  background: #d9ecff;
}
.typing {
  color: #909399;
}
.card {
  margin-top: 6px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 8px;
  background: #fff;
  min-width: 320px;
}
.card-title {
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 6px;
}
.card-item {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 6px 0;
  border-top: 1px dashed #ebeef5;
  font-size: 12px;
  color: #606266;
}
.card-actions {
  display: flex;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px dashed #ebeef5;
}
.card-status {
  font-size: 12px;
  color: #909399;
}
.input-row {
  display: flex;
  gap: 8px;
  align-items: flex-end;
  padding-top: 12px;
  border-top: 1px solid #ebeef5;
}
</style>
