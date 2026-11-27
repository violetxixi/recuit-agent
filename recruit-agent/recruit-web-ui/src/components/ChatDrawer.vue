<template>
  <div>
    <div class="chat-fab" title="AI 招聘助手" @click="visible = true">AI</div>
    <el-drawer v-model="visible" title="AI 招聘助手" direction="rtl" size="420px">
      <div ref="listRef" class="chat-list">
        <el-empty v-if="!messages.length" description="试试问：查询最近的面试邮件" :image-size="60" />
        <div v-for="(msg, index) in messages" :key="index" :class="['chat-msg', msg.role === 'USER' ? 'mine' : 'other']">
          <div class="bubble">{{ msg.content }}</div>
        </div>
        <div v-if="streaming" class="chat-msg other">
          <div class="bubble typing">正在生成…</div>
        </div>
      </div>
      <div class="chat-input">
        <el-input
          v-model="input"
          type="textarea"
          :rows="2"
          resize="none"
          placeholder="Enter 发送，Shift+Enter 换行"
          @keydown.enter.exact.prevent="send"
        />
        <el-button type="primary" :loading="streaming" :disabled="!input.trim()" @click="send">发送</el-button>
      </div>
      <div class="chat-footer">
        <el-button link type="primary" @click="goFull">打开完整对话</el-button>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'

const router = useRouter()
const visible = ref(false)
const messages = ref([])
const input = ref('')
const streaming = ref(false)
const sessionNo = ref('')
const listRef = ref(null)

function scrollToBottom() {
  nextTick(() => {
    if (listRef.value) {
      listRef.value.scrollTop = listRef.value.scrollHeight
    }
  })
}

function goFull() {
  visible.value = false
  router.push('/agent/chat')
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
  if (event === 'delta' && last && last.role === 'ASSISTANT') {
    last.content += payload.content || ''
    scrollToBottom()
  } else if (event === 'done' && payload.sessionNo) {
    sessionNo.value = payload.sessionNo
  } else if (event === 'approval_required') {
    ElMessage.warning(`操作需要审批（${payload.toolCode}），请到完整对话或审批中心处理`)
  } else if (event === 'error') {
    ElMessage.error(payload.message || '对话失败')
  }
}

async function send() {
  const message = input.value.trim()
  if (!message || streaming.value) {
    return
  }
  input.value = ''
  streaming.value = true
  messages.value.push({ role: 'USER', content: message })
  messages.value.push({ role: 'ASSISTANT', content: '' })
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
  } catch (e) {
    ElMessage.error(e.message || '网络异常')
  } finally {
    streaming.value = false
    scrollToBottom()
  }
}
</script>

<style scoped>
.chat-fab {
  position: fixed;
  right: 28px;
  bottom: 32px;
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: #1890ff;
  color: #fff;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  box-shadow: 0 4px 12px rgba(24, 144, 255, 0.4);
  z-index: 2000;
}
.chat-list {
  height: calc(100% - 120px);
  overflow: auto;
  padding-right: 4px;
}
.chat-msg {
  display: flex;
  margin-bottom: 10px;
}
.chat-msg.mine {
  justify-content: flex-end;
}
.bubble {
  max-width: 90%;
  padding: 8px 10px;
  border-radius: 8px;
  background: #f4f4f5;
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}
.chat-msg.mine .bubble {
  background: #d9ecff;
}
.typing {
  color: #909399;
}
.chat-input {
  display: flex;
  gap: 8px;
  align-items: flex-end;
  padding-top: 10px;
  border-top: 1px solid #ebeef5;
}
.chat-footer {
  padding-top: 6px;
  text-align: right;
}
</style>
