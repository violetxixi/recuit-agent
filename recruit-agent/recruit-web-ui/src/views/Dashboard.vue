<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">招聘工作台</h3>
      <el-button size="small" @click="load">刷新</el-button>
    </div>
    <el-row :gutter="16">
      <el-col v-for="card in cards" :key="card.key" :xs="12" :sm="8" :md="6">
        <div class="metric" @click="card.to && router.push(card.to)">
          <div class="metric-label">{{ card.label }}</div>
          <div class="metric-value">{{ card.value }}</div>
          <div class="metric-sub">{{ card.sub }}</div>
        </div>
      </el-col>
    </el-row>

    <el-divider content-position="left">处理提示</el-divider>
    <el-row :gutter="16">
      <el-col :span="12">
        <el-alert
          v-if="pendingReview > 0"
          type="warning"
          :closable="false"
          show-icon
          :title="`有 ${pendingReview} 份简历待复核`"
          class="tip"
        />
        <el-alert
          v-if="pendingApproval > 0"
          type="info"
          :closable="false"
          show-icon
          :title="`有 ${pendingApproval} 个邀约待审批`"
          class="tip"
        />
        <el-alert
          v-if="openAlerts > 0"
          type="error"
          :closable="false"
          show-icon
          :title="`存在 ${openAlerts} 条未处理审计告警`"
          class="tip"
        />
        <el-empty
          v-if="pendingReview === 0 && pendingApproval === 0 && openAlerts === 0"
          description="暂无待处理事项"
          :image-size="60"
        />
      </el-col>
      <el-col :span="12">
        <div class="quick">
          <el-button @click="router.push('/mails')">邮件监理</el-button>
          <el-button @click="router.push('/resumes')">简历管理</el-button>
          <el-button @click="router.push('/matches')">发起匹配</el-button>
          <el-button @click="router.push('/invitations')">面试邀约</el-button>
          <el-button @click="router.push('/approvals')">审批中心</el-button>
          <el-button @click="router.push('/audit')">审计日志</el-button>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { dashboardApi } from '../api'

const router = useRouter()
const summary = ref({})

function n(group, key) {
  return summary.value?.[group]?.[key] ?? 0
}

const cards = computed(() => [
  { key: 'mails', label: '今日新邮件', value: n('mails', 'today'), sub: `简历邮件 ${n('mails', 'resume')} 封`, to: '/mails' },
  { key: 'resumes', label: '简历总数', value: n('resumes', 'total'), sub: `候选人 ${n('resumes', 'candidates')} 人`, to: '/resumes' },
  { key: 'matches', label: '匹配记录', value: n('matches', 'total'), sub: `待决策 ${n('matches', 'pendingDecision')} 条`, to: '/matches' },
  { key: 'invitations', label: '已发送邀约', value: n('invitations', 'sent'), sub: `已回复 ${n('invitations', 'replied')} 个`, to: '/invitations' },
  { key: 'invitationDraft', label: '待审批邀约', value: n('invitations', 'pendingApproval'), sub: `草稿 ${n('invitations', 'draft')} 个`, to: '/invitations' },
  { key: 'tasks', label: '运行中任务', value: n('tasks', 'running'), sub: `失败 ${n('tasks', 'failed')} 个`, to: '/tasks' },
  { key: 'alerts', label: '未处理告警', value: n('alerts', 'open'), sub: `近 24h 新增 ${n('alerts', 'last24h')} 条`, to: '/audit' }
])

const pendingReview = computed(() => n('resumes', 'pendingReview'))
const pendingApproval = computed(() => n('invitations', 'pendingApproval'))
const openAlerts = computed(() => n('alerts', 'open'))

async function load() {
  summary.value = await dashboardApi.summary()
}

onMounted(load)
</script>

<style scoped>
.metric {
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 14px 16px;
  margin-bottom: 16px;
  cursor: pointer;
  transition: box-shadow 0.15s;
}
.metric:hover {
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.08);
}
.metric-label {
  font-size: 13px;
  color: #909399;
}
.metric-value {
  font-size: 26px;
  font-weight: 600;
  margin: 6px 0;
}
.metric-sub {
  font-size: 12px;
  color: #909399;
}
.tip {
  margin-bottom: 10px;
}
.quick {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
</style>
