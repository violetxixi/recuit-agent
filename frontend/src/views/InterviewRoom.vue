<script setup lang="ts">
/**
 * 候选人 AI 面试房间（免登录，凭链接中的 token 访问）。
 *
 * 页面阶段完全由后端状态驱动：
 * CREATED → 欢迎页（点击开始面试）
 * IN_PROGRESS → 逐轮问答（提交回答后自动进入下一题）
 * COMPLETED → 评分报告
 * CANCELLED / EXPIRED → 链接已关闭
 *
 * 出题与评分都由后端调用大模型，接口耗时可能较长，按钮统一做 loading 防重复提交。
 */
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  answerPublicAiInterview,
  finishPublicAiInterview,
  getPublicAiInterview,
  startPublicAiInterview,
} from '@/api/aiInterview'
import type { AiInterviewPublicState, AiInterviewQa } from '@/api/aiInterview'

const route = useRoute()

const loading = ref(true)
const acting = ref(false)
const error = ref('')
const session = ref<AiInterviewPublicState | null>(null)
const answerText = ref('')
const chatBody = ref<HTMLElement | null>(null)

/** 回答最大字数，与后端 interview.ai.answer-max-length 默认值保持一致 */
const ANSWER_MAX = 2000

const token = computed(() => {
  const value = route.query.token
  return typeof value === 'string' ? value.trim() : ''
})

const phase = computed<'loading' | 'error' | 'welcome' | 'chat' | 'finished' | 'closed'>(() => {
  if (loading.value) return 'loading'
  if (error.value || !session.value) return 'error'
  const status = session.value.status
  if (status === 'CREATED') return 'welcome'
  if (status === 'IN_PROGRESS') return 'chat'
  if (status === 'COMPLETED') return 'finished'
  return 'closed'
})

/** 已完成的问答（用于对话记录展示） */
const answeredList = computed<AiInterviewQa[]>(() =>
  (session.value?.qaList || []).filter((qa) => !!qa.answer),
)

const totalRounds = computed(() => session.value?.totalRounds || 0)
const answeredRounds = computed(() => session.value?.answeredRounds || 0)
const progressPercent = computed(() => {
  if (!totalRounds.value) return 0
  return Math.min(100, Math.round((answeredRounds.value / totalRounds.value) * 100))
})

/** 四个评分维度（各 0-25 分） */
interface DimensionItem {
  key: string
  label: string
  value: number
  color: string
}

const dimensions = computed<DimensionItem[]>(() => {
  const report = session.value?.report
  if (!report) return []
  return [
    { key: 'technicalScore', label: '专业能力', value: report.technicalScore, color: '#409eff' },
    { key: 'projectScore', label: '项目经验', value: report.projectScore, color: '#67c23a' },
    { key: 'communicationScore', label: '沟通表达', value: report.communicationScore, color: '#e6a23c' },
    { key: 'fitScore', label: '岗位匹配', value: report.fitScore, color: '#f56c6c' },
  ]
})

const score = computed(() => Number(session.value?.report?.score || 0))

function scoreColor(value: number) {
  if (value >= 80) return '#67c23a'
  if (value >= 60) return '#409eff'
  if (value >= 40) return '#e6a23c'
  return '#f56c6c'
}

function dimensionPercent(value: number) {
  return Math.max(0, Math.min(100, Math.round((Number(value || 0) / 25) * 100)))
}

const closedText = computed(() => {
  const status = session.value?.status
  if (status === 'EXPIRED') return '本次面试链接已过期，请联系招聘方重新发起。'
  if (status === 'CANCELLED') return '本次面试已被招聘方取消，如有疑问请联系招聘方。'
  return '本次面试已结束，链接不再可用。'
})

// ==================== 数据加载 ====================

async function load() {
  if (!token.value) {
    loading.value = false
    error.value = '面试链接无效，请检查链接是否完整。'
    return
  }
  loading.value = true
  error.value = ''
  try {
    const res = await getPublicAiInterview(token.value)
    session.value = res.data || null
    if (!session.value) {
      error.value = '面试链接无效或已失效。'
    }
  } catch (e) {
    session.value = null
    error.value = e instanceof Error && e.message ? e.message : '面试状态加载失败，请稍后刷新页面重试。'
  } finally {
    loading.value = false
  }
  await scrollToBottom()
}

async function scrollToBottom() {
  await nextTick()
  if (chatBody.value) {
    chatBody.value.scrollTop = chatBody.value.scrollHeight
  }
}

// ==================== 面试动作 ====================

async function startInterview() {
  if (acting.value) return
  acting.value = true
  try {
    const res = await startPublicAiInterview(token.value)
    session.value = res.data || session.value
    await scrollToBottom()
  } catch {
    // 错误提示由请求拦截器统一处理，保持当前页面状态
  } finally {
    acting.value = false
  }
}

async function submitAnswer() {
  if (acting.value) return
  const text = answerText.value.trim()
  if (!text) {
    ElMessage.warning('请先填写你的回答')
    return
  }
  if (text.length > ANSWER_MAX) {
    ElMessage.warning(`回答不能超过 ${ANSWER_MAX} 个字`)
    return
  }
  acting.value = true
  try {
    const res = await answerPublicAiInterview(token.value, text)
    session.value = res.data || session.value
    answerText.value = ''
    await scrollToBottom()
    if (session.value?.status === 'COMPLETED') {
      ElMessage.success('本轮面试已完成，评分报告已生成')
    }
  } catch {
    // 错误提示由请求拦截器统一处理；回答内容保留，方便用户重试
  } finally {
    acting.value = false
  }
}

async function finishEarly() {
  if (acting.value) return
  try {
    await ElMessageBox.confirm(
      '提前结束将立即生成评分报告，未作答的题目不再提问，确认结束面试？',
      '结束面试',
      { type: 'warning', confirmButtonText: '确认结束', cancelButtonText: '继续面试' },
    )
  } catch {
    return
  }
  acting.value = true
  try {
    const res = await finishPublicAiInterview(token.value)
    session.value = res.data || session.value
    ElMessage.success('面试已结束，评分报告已生成')
  } catch {
    // 错误提示由请求拦截器统一处理
  } finally {
    acting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="room-page">
    <header class="room-header">
      <div class="brand">
        <span class="brand-mark">AI</span>
        <div>
          <div class="brand-title">AI 面试官</div>
          <div class="brand-sub">在线文本面试 · 自动出题与评分</div>
        </div>
      </div>
    </header>

    <main class="room-main">
      <!-- 加载中 -->
      <div v-if="phase === 'loading'" class="panel center-panel">
        <el-skeleton :rows="4" animated />
      </div>

      <!-- 链接不可用 -->
      <div v-else-if="phase === 'error'" class="panel">
        <el-result icon="error" title="面试链接不可用" :sub-title="error">
          <template #extra>
            <el-button type="primary" @click="load">重新加载</el-button>
          </template>
        </el-result>
      </div>

      <!-- 欢迎页 -->
      <div v-else-if="phase === 'welcome'" class="panel welcome-panel">
        <div class="welcome-badge">面试邀请</div>
        <h1 class="welcome-title">
          {{ session?.candidateName || '候选人' }}，欢迎参加
          <span class="highlight">{{ session?.jdTitle || '本次岗位' }}</span> 的 AI 面试
        </h1>
        <p class="welcome-desc">
          本次面试由 AI 面试官与你进行多轮文字交流，共 {{ totalRounds }} 轮。
          请像面对面交流一样，尽量用具体经历和细节回答问题。
        </p>
        <ul class="tips">
          <li>每题只回答一个重点，建议 100-500 字，最多 {{ ANSWER_MAX }} 字。</li>
          <li>面试过程中无法修改已提交的回答，请确认后再提交。</li>
          <li>可随时点击「结束面试」提前完成，系统会立即生成评分报告。</li>
        </ul>
        <el-button type="primary" size="large" :loading="acting" class="start-btn" @click="startInterview">
          开始面试
        </el-button>
        <p v-if="session?.expireAt" class="expire-tip">链接有效期至 {{ session.expireAt }}</p>
      </div>

      <!-- 逐轮问答 -->
      <div v-else-if="phase === 'chat'" class="panel chat-panel">
        <div class="chat-head">
          <div>
            <div class="chat-title">{{ session?.jdTitle || 'AI 面试' }}</div>
            <div class="chat-sub">共 {{ totalRounds }} 轮 · 已完成 {{ answeredRounds }} 轮</div>
          </div>
          <el-tag type="primary" effect="plain">进行中</el-tag>
        </div>
        <el-progress :percentage="progressPercent" :stroke-width="8" :show-text="false" class="chat-progress" />

        <div ref="chatBody" class="chat-body">
          <div v-for="qa in answeredList" :key="qa.roundNo" class="qa-group">
            <div class="bubble interviewer">
              <span class="bubble-label">AI 面试官 · 第 {{ qa.roundNo }} 轮</span>
              <p>{{ qa.question }}</p>
            </div>
            <div class="bubble candidate">
              <span class="bubble-label">我的回答</span>
              <p>{{ qa.answer }}</p>
            </div>
          </div>

          <!-- 当前问题 -->
          <div v-if="session?.currentQuestion" class="bubble interviewer current">
            <span class="bubble-label">AI 面试官 · 第 {{ session.currentRound }} 轮</span>
            <p>{{ session.currentQuestion }}</p>
          </div>
          <div v-else class="waiting">
            <span>正在生成下一题，请稍候…</span>
            <el-button link type="primary" @click="load">刷新</el-button>
          </div>
        </div>

        <div class="answer-box">
          <el-input
            v-model="answerText"
            type="textarea"
            :rows="5"
            :maxlength="ANSWER_MAX"
            show-word-limit
            resize="none"
            placeholder="请在这里输入你的回答，尽量结合具体经历说明…"
            :disabled="acting"
            @keydown.ctrl.enter.prevent="submitAnswer"
          />
          <div class="answer-actions">
            <el-button link type="info" :disabled="acting" @click="finishEarly">结束面试并生成报告</el-button>
            <el-button
              type="primary"
              :loading="acting"
              :disabled="!session?.currentQuestion"
              @click="submitAnswer"
            >
              提交回答
            </el-button>
          </div>
          <div class="shortcut-tip">快捷键：Ctrl + Enter 提交</div>
        </div>
      </div>

      <!-- 评分报告 -->
      <div v-else-if="phase === 'finished'" class="panel report-panel">
        <div class="report-head">
          <div>
            <h1 class="report-title">面试完成</h1>
            <p class="report-sub">
              {{ session?.candidateName || '候选人' }} · {{ session?.jdTitle || 'AI 面试' }}
              <span v-if="session?.finishedAt"> · 完成于 {{ session.finishedAt }}</span>
            </p>
          </div>
          <div class="score-ring" :style="{ '--score-color': scoreColor(score) }">
            <span class="score-value">{{ score }}</span>
            <span class="score-label">综合得分</span>
          </div>
        </div>

        <div class="dimension-grid">
          <div v-for="item in dimensions" :key="item.key" class="dimension-card">
            <div class="dimension-head">
              <span>{{ item.label }}</span>
              <span class="dimension-value">{{ item.value }} / 25</span>
            </div>
            <el-progress
              :percentage="dimensionPercent(item.value)"
              :color="item.color"
              :stroke-width="8"
              :show-text="false"
            />
          </div>
        </div>

        <el-alert
          v-if="score === 0"
          type="warning"
          show-icon
          :closable="false"
          title="评分服务暂时不可用"
          description="本次问答记录已完整保留，招聘方会结合记录进行人工评估，你不必重复参加面试。"
          class="report-alert"
        />

        <div v-if="session?.report?.summary" class="report-block">
          <h3>总体评价</h3>
          <p>{{ session.report.summary }}</p>
        </div>
        <div v-if="session?.report?.strengths" class="report-block">
          <h3>你的亮点</h3>
          <p>{{ session.report.strengths }}</p>
        </div>
        <div v-if="session?.report?.risks" class="report-block">
          <h3>可改进之处</h3>
          <p>{{ session.report.risks }}</p>
        </div>
        <div v-if="session?.report?.suggestion" class="report-block">
          <h3>后续建议</h3>
          <p>{{ session.report.suggestion }}</p>
        </div>

        <div v-if="answeredList.length" class="report-block">
          <h3>问答记录</h3>
          <el-collapse>
            <el-collapse-item
              v-for="qa in answeredList"
              :key="qa.roundNo"
              :title="`第 ${qa.roundNo} 轮：${qa.question}`"
            >
              <p class="collapse-answer">{{ qa.answer }}</p>
            </el-collapse-item>
          </el-collapse>
        </div>
      </div>

      <!-- 已关闭 -->
      <div v-else class="panel">
        <el-result icon="warning" title="面试已关闭" :sub-title="closedText" />
      </div>
    </main>

    <footer class="room-footer">本页面由 AI 面试官提供支持，面试结果仅供招聘方参考。</footer>
  </div>
</template>

<style scoped>
.room-page {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: linear-gradient(160deg, #eef4ff 0%, #f7f9fc 45%, #ffffff 100%);
  color: #303133;
}

/* ---------- 顶部品牌 ---------- */
.room-header {
  padding: 18px 24px;
}
.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  max-width: 860px;
  margin: 0 auto;
}
.brand-mark {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: linear-gradient(135deg, #409eff, #6a8dff);
  color: #fff;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  letter-spacing: 1px;
}
.brand-title {
  font-size: 16px;
  font-weight: 700;
}
.brand-sub {
  font-size: 12px;
  color: #909399;
}

/* ---------- 主体 ---------- */
.room-main {
  flex: 1;
  width: 100%;
  max-width: 860px;
  margin: 0 auto;
  padding: 0 16px 32px;
}
.panel {
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 16px;
  box-shadow: 0 10px 30px rgba(64, 158, 255, 0.08);
  padding: 28px;
}
.center-panel {
  padding: 40px;
}

/* ---------- 欢迎页 ---------- */
.welcome-panel {
  text-align: center;
  padding: 44px 32px;
}
.welcome-badge {
  display: inline-block;
  padding: 4px 14px;
  border-radius: 999px;
  background: #ecf5ff;
  color: #409eff;
  font-size: 12px;
  margin-bottom: 18px;
}
.welcome-title {
  margin: 0 0 14px;
  font-size: 24px;
  line-height: 1.5;
}
.highlight {
  color: #409eff;
}
.welcome-desc {
  max-width: 620px;
  margin: 0 auto 20px;
  color: #606266;
  line-height: 1.8;
  font-size: 14px;
}
.tips {
  max-width: 560px;
  margin: 0 auto 26px;
  padding-left: 20px;
  color: #909399;
  font-size: 13px;
  line-height: 2;
  text-align: left;
}
.start-btn {
  min-width: 180px;
}
.expire-tip {
  margin: 16px 0 0;
  font-size: 12px;
  color: #c0c4cc;
}

/* ---------- 对话 ---------- */
.chat-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.chat-title {
  font-size: 18px;
  font-weight: 700;
}
.chat-sub {
  margin-top: 2px;
  font-size: 12px;
  color: #909399;
}
.chat-progress {
  margin: 14px 0 18px;
}
.chat-body {
  max-height: 46vh;
  overflow-y: auto;
  padding-right: 4px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.qa-group {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.bubble {
  border-radius: 12px;
  padding: 12px 16px;
  max-width: 86%;
  line-height: 1.75;
  font-size: 14px;
  word-break: break-word;
}
.bubble p {
  margin: 6px 0 0;
  white-space: pre-wrap;
}
.bubble-label {
  font-size: 12px;
  color: #909399;
}
.bubble.interviewer {
  background: #f4f8ff;
  border: 1px solid #d9ecff;
  align-self: flex-start;
}
.bubble.interviewer.current {
  border-color: #409eff;
  box-shadow: 0 4px 14px rgba(64, 158, 255, 0.14);
}
.bubble.candidate {
  background: #f0f9eb;
  border: 1px solid #e1f3d8;
  align-self: flex-end;
}
.waiting {
  display: flex;
  align-items: center;
  gap: 8px;
  color: #909399;
  font-size: 13px;
}
.answer-box {
  margin-top: 20px;
  padding-top: 18px;
  border-top: 1px dashed #ebeef5;
}
.answer-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
}
.shortcut-tip {
  margin-top: 6px;
  font-size: 12px;
  color: #c0c4cc;
  text-align: right;
}

/* ---------- 报告 ---------- */
.report-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
}
.report-title {
  margin: 0 0 6px;
  font-size: 24px;
}
.report-sub {
  margin: 0;
  color: #909399;
  font-size: 13px;
}
.score-ring {
  width: 116px;
  height: 116px;
  border-radius: 50%;
  border: 8px solid var(--score-color);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  background: #fff;
}
.score-value {
  font-size: 34px;
  font-weight: 700;
  color: var(--score-color);
  line-height: 1.1;
}
.score-label {
  font-size: 12px;
  color: #909399;
}
.dimension-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 14px;
  margin: 24px 0 8px;
}
.dimension-card {
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 12px 14px;
}
.dimension-head {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  margin-bottom: 8px;
}
.dimension-value {
  color: #606266;
  font-weight: 600;
}
.report-alert {
  margin: 16px 0;
}
.report-block {
  margin-top: 22px;
}
.report-block h3 {
  margin: 0 0 8px;
  font-size: 15px;
}
.report-block p {
  margin: 0;
  color: #606266;
  line-height: 1.8;
  font-size: 14px;
  white-space: pre-wrap;
}
.collapse-answer {
  margin: 0;
  color: #606266;
  line-height: 1.8;
  white-space: pre-wrap;
}

/* ---------- 底部 ---------- */
.room-footer {
  padding: 20px 16px 28px;
  text-align: center;
  font-size: 12px;
  color: #c0c4cc;
}

@media (max-width: 640px) {
  .room-header {
    padding: 14px 16px;
  }
  .room-main {
    padding: 0 12px 24px;
  }
  .panel {
    padding: 20px 16px;
    border-radius: 12px;
  }
  .welcome-panel {
    padding: 32px 18px;
  }
  .welcome-title {
    font-size: 20px;
  }
  .bubble {
    max-width: 94%;
  }
  .chat-body {
    max-height: 42vh;
  }
  .report-head {
    justify-content: center;
    text-align: center;
  }
}
</style>
