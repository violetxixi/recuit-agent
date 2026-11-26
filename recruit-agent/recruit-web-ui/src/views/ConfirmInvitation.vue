<template>
  <div class="confirm-page">
    <el-card v-loading="loading" class="card" shadow="always">
      <template #header>
        <div class="head">
          <span class="company">{{ data?.companyName || '面试邀约' }}</span>
          <el-tag v-if="data?.responseStatus" :type="responseType">{{ responseText(data.responseStatus) }}</el-tag>
        </div>
      </template>

      <el-result v-if="error" icon="error" :title="error" sub-title="请联系招聘团队重新发送邀请" />

      <template v-else-if="data">
        <h3>{{ data.jobTitle }} · 面试邀请</h3>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="候选人">{{ data.candidateName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="面试时间">{{ formatTime(data.interviewTime) }}</el-descriptions-item>
          <el-descriptions-item label="面试方式">{{ modeText(data.interviewMode) }}</el-descriptions-item>
          <el-descriptions-item label="地点/会议">{{ data.location || '-' }}</el-descriptions-item>
          <el-descriptions-item label="面试官">{{ data.interviewer || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div v-if="data.responseStatus && data.responseStatus !== 'PENDING'" class="done">
          <p>您已反馈：<b>{{ responseText(data.responseStatus) }}</b></p>
          <p v-if="data.responseNote" class="muted">备注：{{ data.responseNote }}</p>
          <p class="muted">如信息有误，请联系招聘团队。</p>
        </div>

        <template v-else>
          <p class="tip">请确认是否参加本次面试：</p>
          <el-input v-model="note" type="textarea" :rows="2" placeholder="备注（改期请填写期望时间）" />
          <div class="actions">
            <el-button type="success" :loading="submitting" @click="respond('ACCEPT')">确认参加</el-button>
            <el-button type="warning" :loading="submitting" @click="respond('RESCHEDULE')">申请改期</el-button>
            <el-button type="danger" plain :loading="submitting" @click="respond('DECLINE')">婉拒</el-button>
          </div>
        </template>
      </template>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { publicApi } from '../api'

const route = useRoute()
const token = route.params.token
const loading = ref(true)
const submitting = ref(false)
const data = ref(null)
const error = ref('')
const note = ref('')

const responseType = computed(() => {
  if (data.value?.responseStatus === 'ACCEPTED') return 'success'
  if (data.value?.responseStatus === 'DECLINED') return 'danger'
  return 'warning'
})

function responseText(status) {
  return {
    PENDING: '待确认',
    ACCEPTED: '已确认参加',
    DECLINED: '已婉拒',
    RESCHEDULE_REQUESTED: '已申请改期'
  }[status] || status
}

function modeText(mode) {
  return { VIDEO: '视频面试', ONSITE: '现场面试', PHONE: '电话面试' }[mode] || mode || '-'
}

function formatTime(value) {
  return value ? String(value).replace('T', ' ').slice(0, 16) : '-'
}

async function load() {
  loading.value = true
  try {
    data.value = await publicApi.view(token)
  } catch (e) {
    error.value = e.message || '邀约不存在或链接已失效'
  } finally {
    loading.value = false
  }
}

async function respond(action) {
  if (action === 'RESCHEDULE' && !note.value.trim()) {
    ElMessage.warning('申请改期请填写期望时间')
    return
  }
  submitting.value = true
  try {
    const result = await publicApi.respond(token, { action, note: note.value })
    ElMessage.success(result.message)
    await load()
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.confirm-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f5f7fa;
  padding: 24px;
}
.card {
  width: 520px;
  max-width: 100%;
}
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.company {
  font-weight: 600;
}
.tip {
  margin: 16px 0 8px;
  font-size: 13px;
}
.actions {
  display: flex;
  gap: 10px;
  margin-top: 14px;
  flex-wrap: wrap;
}
.done {
  margin-top: 16px;
  padding: 12px;
  background: #f0f9eb;
  border-radius: 6px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
