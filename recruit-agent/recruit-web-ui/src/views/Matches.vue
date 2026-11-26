<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">岗位与匹配</h3>
      <span class="muted">共 {{ total }} 条</span>
    </div>
    <div class="toolbar">
      <el-select v-model="query.jobId" placeholder="岗位" clearable style="width: 220px" @change="search">
        <el-option v-for="job in jobs" :key="job.id" :label="job.title" :value="job.id" />
      </el-select>
      <el-select v-model="query.decision" placeholder="决策" clearable style="width: 140px" @change="search">
        <el-option label="待决策" value="PENDING" />
        <el-option label="推进" value="ADVANCE" />
        <el-option label="暂缓" value="HOLD" />
        <el-option label="拒绝" value="REJECT" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="candidateName" label="候选人" min-width="110" />
      <el-table-column prop="jobTitle" label="岗位" min-width="160" />
      <el-table-column prop="matchScore" label="匹配分" width="90">
        <template #default="{ row }">
          <el-tag :type="scoreTag(row.matchScore)">{{ row.matchScore }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="aiConclusion" label="AI 结论" min-width="220" show-overflow-tooltip />
      <el-table-column prop="decision" label="人工决策" width="100" />
      <el-table-column prop="createTime" label="生成时间" width="165" />
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">报告</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pagination">
      <el-pagination
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>

    <el-dialog v-model="detailVisible" title="匹配报告" width="760px">
      <template v-if="detail">
        <el-descriptions :column="3" border size="small" class="detail-block">
          <el-descriptions-item label="候选人">{{ detail.candidateName }}</el-descriptions-item>
          <el-descriptions-item label="岗位">{{ detail.jobTitle }}</el-descriptions-item>
          <el-descriptions-item label="匹配分">{{ detail.matchScore }}</el-descriptions-item>
          <el-descriptions-item label="模型">{{ detail.model }}</el-descriptions-item>
          <el-descriptions-item label="Prompt">{{ detail.promptVersion }}</el-descriptions-item>
          <el-descriptions-item label="降级">{{ detail.degraded ? '是' : '否' }}</el-descriptions-item>
        </el-descriptions>
        <p><strong>AI 结论：</strong>{{ detail.aiConclusion }}</p>
        <div class="detail-block">
          <h4>维度得分</h4>
          <el-table :data="detail.dimensions" size="small" border>
            <el-table-column prop="name" label="维度" width="120" />
            <el-table-column prop="score" label="得分" width="80" />
            <el-table-column prop="weight" label="权重" width="80" />
            <el-table-column prop="evidenceCount" label="证据数" width="90" />
          </el-table>
        </div>
        <div class="detail-block">
          <h4>优势</h4>
          <ul>
            <li v-for="(item, idx) in detail.strengths" :key="idx">{{ item }}</li>
          </ul>
          <h4>差距</h4>
          <ul>
            <li v-for="(item, idx) in detail.gaps" :key="idx">{{ item }}</li>
          </ul>
        </div>
        <div class="detail-block">
          <h4>证据片段</h4>
          <div v-for="(ev, idx) in detail.evidence" :key="idx" class="evidence-row">
            <el-tag size="small">{{ ev.field }}</el-tag>
            <span>{{ ev.text }}</span>
          </div>
        </div>
        <div class="detail-block">
          <h4>人工决策</h4>
          <el-radio-group v-model="decisionForm.decision">
            <el-radio-button label="ADVANCE">推进</el-radio-button>
            <el-radio-button label="HOLD">暂缓</el-radio-button>
            <el-radio-button label="REJECT">拒绝</el-radio-button>
          </el-radio-group>
          <el-input v-model="decisionForm.reason" type="textarea" :rows="2" placeholder="决策理由（必填）" style="margin-top: 8px" />
        </div>
      </template>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button type="primary" @click="submitDecision">提交决策</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { jobApi, matchApi } from '../api'

const rows = ref([])
const total = ref(0)
const jobs = ref([])
const loading = ref(false)
const detailVisible = ref(false)
const detail = ref(null)
const decisionForm = reactive({ decision: 'ADVANCE', reason: '' })
const query = reactive({ jobId: null, decision: '', pageNum: 1, pageSize: 10 })

async function load() {
  loading.value = true
  try {
    const data = await matchApi.page(query)
    rows.value = data.rows
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function loadJobs() {
  jobs.value = await jobApi.list()
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  query.jobId = null
  query.decision = ''
  query.pageNum = 1
  load()
}

async function openDetail(row) {
  detail.value = await matchApi.detail(row.id)
  decisionForm.decision = row.decision && row.decision !== 'PENDING' ? row.decision : 'ADVANCE'
  decisionForm.reason = row.decisionReason || ''
  detailVisible.value = true
}

async function submitDecision() {
  if (!decisionForm.reason) {
    ElMessage.warning('请填写决策理由')
    return
  }
  await matchApi.decide(detail.value.id, {
    decision: decisionForm.decision,
    reason: decisionForm.reason
  })
  ElMessage.success('决策已提交')
  detailVisible.value = false
  load()
}

function scoreTag(score) {
  if (score >= 80) return 'success'
  if (score >= 60) return 'warning'
  return 'danger'
}

onMounted(() => {
  load()
  loadJobs()
})
</script>

<style scoped>
.evidence-row {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  padding: 4px 0;
  font-size: 13px;
}
ul {
  margin: 4px 0 8px;
  padding-left: 20px;
}
</style>
