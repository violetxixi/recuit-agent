<script setup lang="ts">
/**
 * 评测治理看板。
 * <p>
 * 三块内容：
 * 1. 核心指标卡片：工具选择准确率、长任务 P95 耗时、写操作误触发率；
 * 2. 样本筛选：工具编码 / 标注状态 / 执行结果；
 * 3. 样本表格 + 人工标注：填写"期望工具"后立即回流到准确率统计。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  annotateEvalSample,
  getEvalMetrics,
  listEvalSamples,
  runGoldenEval,
  type EvalMetrics,
  type EvalSample,
  type GoldenEvalResult,
} from '@/api/eval'

const loading = ref(false)
const metrics = ref<EvalMetrics | null>(null)
const samples = ref<EvalSample[]>([])
const total = ref(0)
/** P3：黄金用例离线运行状态与结果 */
const goldenRunning = ref(false)
const golden = ref<GoldenEvalResult | null>(null)

const query = reactive({
  toolCode: '',
  annotated: '' as '' | 'true' | 'false',
  success: '' as '' | 'true' | 'false',
  page: 1,
  size: 20,
})

/** 标注弹窗状态 */
const annotateDialog = reactive({
  visible: false,
  sample: null as EvalSample | null,
  expectedTool: '',
  submitting: false,
})

/** 百分比展示（0.9234 → 92.34%） */
function percent(value?: number): string {
  if (value === null || value === undefined) return '-'
  return `${(value * 100).toFixed(2)}%`
}

/** 毫秒展示：超过 1 分钟显示分钟，便于看长任务 */
function duration(ms?: number): string {
  if (ms === null || ms === undefined) return '-'
  if (ms < 1000) return `${ms} ms`
  if (ms < 60000) return `${(ms / 1000).toFixed(1)} s`
  return `${(ms / 60000).toFixed(1)} min`
}

function errorMessage(error: any): string {
  return error?.response?.data?.message || error?.message || '操作失败'
}

async function loadMetrics() {
  try {
    const result = await getEvalMetrics()
    metrics.value = result.data
  } catch (error) {
    ElMessage.error(errorMessage(error))
  }
}

async function loadSamples() {
  loading.value = true
  try {
    const result = await listEvalSamples({
      toolCode: query.toolCode || undefined,
      annotated: query.annotated === '' ? undefined : query.annotated === 'true',
      success: query.success === '' ? undefined : query.success === 'true',
      page: query.page,
      size: query.size,
    })
    samples.value = result.data.records
    total.value = result.data.total
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    loading.value = false
  }
}

async function refreshAll() {
  await Promise.all([loadMetrics(), loadSamples()])
}

/** 运行黄金用例：只验证路由，不调用模型，可在任意环境反复回归 */
async function runGolden() {
  goldenRunning.value = true
  try {
    const result = await runGoldenEval()
    golden.value = result.data
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    goldenRunning.value = false
  }
}

function search() {
  query.page = 1
  loadSamples()
}

function resetQuery() {
  query.toolCode = ''
  query.annotated = ''
  query.success = ''
  query.page = 1
  loadSamples()
}

function openAnnotate(row: EvalSample) {
  annotateDialog.visible = true
  annotateDialog.sample = row
  // 默认填实际工具：多数样本是"选对了"，一键确认即可
  annotateDialog.expectedTool = row.expectedTool || row.toolCode
}

async function submitAnnotate() {
  if (!annotateDialog.sample) return
  if (!annotateDialog.expectedTool.trim()) {
    ElMessage.warning('请填写期望工具编码')
    return
  }
  annotateDialog.submitting = true
  try {
    await annotateEvalSample(annotateDialog.sample.id, annotateDialog.expectedTool.trim())
    ElMessage.success('标注已保存，指标已更新')
    annotateDialog.visible = false
    await refreshAll()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    annotateDialog.submitting = false
  }
}

onMounted(refreshAll)
</script>

<template>
  <div class="eval-page">
    <div class="page-header">
      <div>
        <h2>评测看板</h2>
        <p class="sub">评测数据来自 Agent 工具调用日志；标注"期望工具"后自动回流到指标。</p>
      </div>
      <el-button :loading="loading" @click="refreshAll">刷新</el-button>
    </div>

    <!-- 核心指标 -->
    <el-row :gutter="16" class="metric-row">
      <el-col :xs="24" :sm="12" :lg="6">
        <el-card shadow="hover" class="metric-card">
          <div class="metric-label">工具调用总数</div>
          <div class="metric-value">{{ metrics?.toolCallTotal ?? 0 }}</div>
          <div class="metric-hint">已标注 {{ metrics?.annotatedSamples ?? 0 }} 条</div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <el-card shadow="hover" class="metric-card">
          <div class="metric-label">工具选择准确率</div>
          <div class="metric-value">{{ percent(metrics?.toolSelectionAccuracy) }}</div>
          <div class="metric-hint">正确 {{ metrics?.correctSamples ?? 0 }} / 标注 {{ metrics?.annotatedSamples ?? 0 }}</div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <el-card shadow="hover" class="metric-card">
          <div class="metric-label">长任务 P95 耗时</div>
          <div class="metric-value">{{ duration(metrics?.longTaskP95Ms) }}</div>
          <div class="metric-hint">已完成任务 {{ metrics?.longTaskSampleCount ?? 0 }} 个</div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <el-card shadow="hover" class="metric-card">
          <div class="metric-label">写操作误触发率</div>
          <div class="metric-value">{{ percent(metrics?.writeMisfireRate) }}</div>
          <div class="metric-hint">误触发 {{ metrics?.writeMisfireCount ?? 0 }} / 写调用 {{ metrics?.writeCallTotal ?? 0 }}</div>
        </el-card>
      </el-col>
    </el-row>

    <!-- P3：黄金用例离线评测 -->
    <el-card shadow="never" class="golden-card">
      <div class="golden-head">
        <div>
          <h3>黄金用例（离线路由评测）</h3>
          <p class="sub">不调用 LLM，只验证“用户输入是否路由到正确业务域”；用于改路由规则后的回归基线。</p>
        </div>
        <el-button type="primary" :loading="goldenRunning" @click="runGolden">运行黄金用例</el-button>
      </div>
      <template v-if="golden">
        <el-row :gutter="16" class="golden-metrics">
          <el-col :xs="12" :sm="6">
            <div class="golden-metric">
              <div class="metric-label">用例总数</div>
              <div class="metric-value">{{ golden.total }}</div>
            </div>
          </el-col>
          <el-col :xs="12" :sm="6">
            <div class="golden-metric">
              <div class="metric-label">工具可用率</div>
              <div class="metric-value">{{ percent(golden.accuracy) }}</div>
            </div>
          </el-col>
          <el-col :xs="12" :sm="6">
            <div class="golden-metric">
              <div class="metric-label">精确命中率</div>
              <div class="metric-value">{{ percent(golden.preciseAccuracy) }}</div>
            </div>
          </el-col>
          <el-col :xs="12" :sm="6">
            <div class="golden-metric">
              <div class="metric-label">回退 / 失败</div>
              <div class="metric-value">{{ golden.fallbackCount }} / {{ golden.wrongCount }}</div>
            </div>
          </el-col>
        </el-row>
        <el-alert
          v-if="golden.failures.length"
          type="warning"
          :closable="false"
          show-icon
          :title="`有 ${golden.failures.length} 条用例路由到了错误域`"
          class="golden-alert"
        />
        <el-table v-if="golden.failures.length" :data="golden.failures" border size="small">
          <el-table-column prop="caseCode" label="用例" width="110" />
          <el-table-column prop="inputText" label="用户输入" min-width="220" show-overflow-tooltip />
          <el-table-column prop="expectedTool" label="期望工具" width="180" />
          <el-table-column prop="domain" label="期望域" width="120" />
          <el-table-column label="实际路由" width="160">
            <template #default="{ row }">
              <el-tag v-for="domain in row.routedDomains" :key="domain" size="small" type="danger" effect="plain">
                {{ domain }}
              </el-tag>
              <span v-if="!row.routedDomains.length" class="muted">回退全量</span>
            </template>
          </el-table-column>
        </el-table>
        <div v-else class="golden-ok">
          全部用例均命中期望域（或可接受的回退全量），当前路由规则未发现回归。
        </div>
      </template>
    </el-card>

    <!-- 筛选 -->
    <el-card shadow="never" class="filter-card">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="工具编码">
          <el-input v-model="query.toolCode" placeholder="如 listMails" clearable style="width: 200px" />
        </el-form-item>
        <el-form-item label="标注状态">
          <el-select v-model="query.annotated" placeholder="全部" clearable style="width: 140px">
            <el-option label="已标注" value="true" />
            <el-option label="未标注" value="false" />
          </el-select>
        </el-form-item>
        <el-form-item label="执行结果">
          <el-select v-model="query.success" placeholder="全部" clearable style="width: 140px">
            <el-option label="成功" value="true" />
            <el-option label="失败" value="false" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 样本表格 -->
    <el-card shadow="never">
      <el-table v-loading="loading" :data="samples" border stripe size="small">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="toolCode" label="实际工具" width="190" />
        <el-table-column prop="queryText" label="用户输入" min-width="240" show-overflow-tooltip />
        <el-table-column label="类型" width="80">
          <template #default="{ row }">
            <el-tag :type="row.writeOperation ? 'warning' : 'info'" size="small">
              {{ row.writeOperation ? '写' : '读' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag :type="row.success ? 'success' : 'danger'" size="small">
              {{ row.success ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="100">
          <template #default="{ row }">{{ duration(row.elapsedMs) }}</template>
        </el-table-column>
        <el-table-column prop="expectedTool" label="期望工具" width="160">
          <template #default="{ row }">{{ row.expectedTool || '-' }}</template>
        </el-table-column>
        <el-table-column label="标注" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.annotated" :type="row.correct ? 'success' : 'danger'" size="small">
              {{ row.correct ? '正确' : '错误' }}
            </el-tag>
            <span v-else class="muted">未标注</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="调用时间" width="170" />
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openAnnotate(row)">标注</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @current-change="loadSamples"
          @size-change="search"
        />
      </div>
    </el-card>

    <!-- 标注弹窗 -->
    <el-dialog v-model="annotateDialog.visible" title="人工标注期望工具" width="480px">
      <div v-if="annotateDialog.sample" class="annotate-body">
        <p><b>用户输入：</b>{{ annotateDialog.sample.queryText || '（无）' }}</p>
        <p><b>实际调用：</b>{{ annotateDialog.sample.toolCode }}</p>
        <el-form label-width="90px">
          <el-form-item label="期望工具">
            <el-input
              v-model="annotateDialog.expectedTool"
              placeholder="与 @Tool(name) 一致，如 listMails"
            />
          </el-form-item>
        </el-form>
        <p class="tip">填写实际工具表示"选择正确"，填写其他工具表示"选择错误"。</p>
      </div>
      <template #footer>
        <el-button @click="annotateDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="annotateDialog.submitting" @click="submitAnnotate">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.eval-page { padding: 4px; }
.page-header { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 12px; }
.page-header h2 { margin: 0 0 4px; }
.sub { margin: 0; color: #909399; font-size: 13px; }
.metric-row { margin-bottom: 12px; }
.metric-card { text-align: center; }
.metric-label { color: #606266; font-size: 14px; }
.metric-value { font-size: 26px; font-weight: 600; margin: 8px 0 4px; color: #303133; }
.metric-hint { color: #909399; font-size: 12px; }
.filter-card { margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.muted { color: #909399; font-size: 12px; }
.annotate-body p { margin: 6px 0; font-size: 13px; }
.tip { color: #909399; }

/* P3：黄金用例 */
.golden-card { margin-bottom: 12px; }
.golden-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
.golden-head h3 { margin: 0 0 4px; font-size: 16px; }
.golden-metrics { margin: 12px 0; }
.golden-metric {
  background: #f5f7fa; border-radius: 6px; padding: 10px 12px; text-align: center;
}
.golden-metric .metric-value { font-size: 22px; margin: 4px 0 0; }
.golden-alert { margin-bottom: 8px; }
.golden-ok { color: #67c23a; font-size: 13px; padding: 8px 0; }
</style>
