<script setup lang="ts">
/**
 * 简历-岗位匹配页。
 * 流程：选择目标岗位 → 一键对全部已解析简历批量匹配 → 查看总分/五维得分/匹配点与不匹配点。
 * 五维权重可按用户自定义（求和归一化，不强制等于 100）。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listJobs } from '@/api/jobs'
import type { JobItem } from '@/api/jobs'
import {
  deleteMatch, getMatch, getWeights, listMatches, runMatch, updateWeights,
} from '@/api/matching'
import type { MatchResultItem, MatchWeight } from '@/api/matching'

const jobs = ref<JobItem[]>([])
// '' 表示未选择岗位（兼容 el-select 清空后的空值），选中后为 number
const jdId = ref<number | ''>('')
const running = ref(false)

const loading = ref(false)
const list = ref<MatchResultItem[]>([])
const page = ref(1)
const size = ref(10)
const total = ref(0)

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailData = ref<MatchResultItem | null>(null)

const weightDialog = reactive({
  visible: false,
  saving: false,
  form: { educationWeight: 15, experienceWeight: 20, skillWeight: 35, dutyWeight: 15, requirementWeight: 15 } as MatchWeight,
})

function scoreColor(score: number) {
  if (score >= 80) return '#67C23A'
  if (score >= 60) return '#E6A23C'
  return '#F56C6C'
}

async function loadJobs() {
  const res = await listJobs({ page: 1, size: 100 })
  jobs.value = res.data?.records || []
}

async function loadResults() {
  loading.value = true
  try {
    const res = await listMatches({
      jdId: jdId.value === '' ? undefined : jdId.value,
      page: page.value,
      size: size.value,
    })
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    loading.value = false
  }
}

function onJdChange() {
  page.value = 1
  loadResults()
}

function onPageChange(p: number) {
  page.value = p
  loadResults()
}

function onSizeChange(s: number) {
  size.value = s
  page.value = 1
  loadResults()
}

async function runBatch() {
  if (jdId.value === '') {
    ElMessage.warning('请先选择目标岗位')
    return
  }
  running.value = true
  try {
    const res = await runMatch({ jdId: jdId.value })
    const count = res.data?.length || 0
    ElMessage.success(count ? `已完成 ${count} 份简历的匹配` : '没有可匹配的简历')
    page.value = 1
    await loadResults()
  } finally {
    running.value = false
  }
}

async function openWeights() {
  const res = await getWeights()
  if (res.data) {
    weightDialog.form = { ...res.data }
  }
  weightDialog.visible = true
}

async function saveWeights() {
  weightDialog.saving = true
  try {
    await updateWeights(weightDialog.form)
    ElMessage.success('权重已保存，重新匹配后生效')
    weightDialog.visible = false
  } finally {
    weightDialog.saving = false
  }
}

async function openDetail(row: MatchResultItem) {
  detailVisible.value = true
  detailLoading.value = true
  detailData.value = null
  try {
    const res = await getMatch(row.id)
    detailData.value = res.data
  } finally {
    detailLoading.value = false
  }
}

async function remove(row: MatchResultItem) {
  try {
    await ElMessageBox.confirm(`确认删除「${row.resumeName}」对「${row.jdTitle}」的匹配结果？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  await deleteMatch(row.id)
  ElMessage.success('已删除')
  await loadResults()
}

onMounted(async () => {
  await loadJobs()
  await loadResults()
})
</script>

<template>
  <div class="page">
    <div class="toolbar">
      <el-select
        v-model="jdId"
        placeholder="选择目标岗位"
        clearable
        filterable
        style="width: 280px"
        @change="onJdChange"
      >
        <el-option v-for="job in jobs" :key="job.id" :label="job.title" :value="job.id" />
      </el-select>
      <el-button type="primary" :loading="running" @click="runBatch">批量匹配全部已解析简历</el-button>
      <el-button @click="openWeights">权重设置</el-button>
      <span class="tip">权重：学历/经验/技能/职责/要求，按权重归一化计算总分</span>
    </div>

    <el-table v-loading="loading" :data="list" border stripe>
      <el-table-column label="简历" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.resumeName }}</template>
      </el-table-column>
      <el-table-column label="岗位" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.jdTitle }}</template>
      </el-table-column>
      <el-table-column label="总分" width="110" sortable prop="totalScore">
        <template #default="{ row }">
          <span class="score" :style="{ color: scoreColor(Number(row.totalScore)) }">{{ row.totalScore }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="educationScore" label="学历" width="80" />
      <el-table-column prop="experienceScore" label="经验" width="80" />
      <el-table-column prop="skillScore" label="技能" width="80" />
      <el-table-column prop="dutyScore" label="职责" width="80" />
      <el-table-column prop="requirementScore" label="要求" width="80" />
      <el-table-column prop="summary" label="说明" min-width="240" show-overflow-tooltip />
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      class="pager"
      layout="total, prev, pager, next, sizes"
      :total="total"
      :current-page="page"
      :page-size="size"
      :page-sizes="[10, 20, 50]"
      @current-change="onPageChange"
      @size-change="onSizeChange"
    />

    <!-- 匹配详情 -->
    <el-drawer v-model="detailVisible" title="匹配详情" size="720px">
      <div v-loading="detailLoading">
        <template v-if="detailData">
          <div class="total-line">
            <span class="total-score" :style="{ color: scoreColor(Number(detailData.totalScore)) }">
              {{ detailData.totalScore }}
            </span>
            <span class="total-unit">/ 100 分</span>
          </div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="简历">{{ detailData.resumeName }}</el-descriptions-item>
            <el-descriptions-item label="岗位">{{ detailData.jdTitle }}</el-descriptions-item>
            <el-descriptions-item label="学历匹配度">{{ detailData.educationScore }}</el-descriptions-item>
            <el-descriptions-item label="经验匹配度">{{ detailData.experienceScore }}</el-descriptions-item>
            <el-descriptions-item label="技能匹配度">{{ detailData.skillScore }}</el-descriptions-item>
            <el-descriptions-item label="职责契合度">{{ detailData.dutyScore }}</el-descriptions-item>
            <el-descriptions-item label="要求满足度">{{ detailData.requirementScore }}</el-descriptions-item>
            <el-descriptions-item label="更新时间">{{ detailData.updateTime }}</el-descriptions-item>
          </el-descriptions>

          <h4>匹配点</h4>
          <ul v-if="detailData.matchedPoints?.length" class="points matched">
            <li v-for="(p, i) in detailData.matchedPoints" :key="i">{{ p }}</li>
          </ul>
          <p v-else class="empty">无</p>

          <h4>不匹配点</h4>
          <ul v-if="detailData.unmatchedPoints?.length" class="points unmatched">
            <li v-for="(p, i) in detailData.unmatchedPoints" :key="i">{{ p }}</li>
          </ul>
          <p v-else class="empty">无</p>

          <h4>说明</h4>
          <p class="summary">{{ detailData.summary || '—' }}</p>
        </template>
      </div>
    </el-drawer>

    <!-- 权重设置 -->
    <el-dialog v-model="weightDialog.visible" title="匹配权重设置" width="460px">
      <el-form :model="weightDialog.form" label-width="110px">
        <el-form-item label="学历权重">
          <el-input-number v-model="weightDialog.form.educationWeight" :min="0" :max="100" />
        </el-form-item>
        <el-form-item label="工作经验权重">
          <el-input-number v-model="weightDialog.form.experienceWeight" :min="0" :max="100" />
        </el-form-item>
        <el-form-item label="核心技能权重">
          <el-input-number v-model="weightDialog.form.skillWeight" :min="0" :max="100" />
        </el-form-item>
        <el-form-item label="岗位职责权重">
          <el-input-number v-model="weightDialog.form.dutyWeight" :min="0" :max="100" />
        </el-form-item>
        <el-form-item label="任职要求权重">
          <el-input-number v-model="weightDialog.form.requirementWeight" :min="0" :max="100" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="weightDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="weightDialog.saving" @click="saveWeights">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar { display: flex; gap: 10px; margin-bottom: 16px; flex-wrap: wrap; align-items: center; }
.tip { color: #909399; font-size: 12px; }
.pager { margin-top: 16px; justify-content: flex-end; }
.score { font-weight: 700; font-size: 16px; }
.total-line { margin-bottom: 16px; }
.total-score { font-size: 40px; font-weight: 700; }
.total-unit { margin-left: 8px; color: #909399; }
.points { margin: 0 0 12px; padding-left: 20px; }
.points.matched li { color: #529b2e; }
.points.unmatched li { color: #c45656; }
.empty { color: #909399; }
.summary { color: #606266; line-height: 1.6; }
h4 { margin: 18px 0 8px; }
</style>
