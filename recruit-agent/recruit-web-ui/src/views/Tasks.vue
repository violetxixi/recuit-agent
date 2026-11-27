<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">任务中心</h3>
      <span class="muted">共 {{ total }} 个任务</span>
    </div>
    <div class="toolbar">
      <el-select v-model="query.status" placeholder="任务状态" clearable style="width: 150px" @change="search">
        <el-option v-for="item in statusOptions" :key="item" :label="item" :value="item" />
      </el-select>
      <el-input v-model="query.taskType" placeholder="任务类型" clearable style="width: 180px" @keyup.enter="search" />
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="taskNo" label="任务号" width="190" />
      <el-table-column prop="taskType" label="任务类型" width="150" />
      <el-table-column prop="bizType" label="业务类型" width="130" />
      <el-table-column prop="bizId" label="业务 ID" width="90" />
      <el-table-column prop="status" label="状态" width="110">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="progress" label="进度" width="90">
        <template #default="{ row }">{{ row.progress ?? 0 }}%</template>
      </el-table-column>
      <el-table-column prop="retryCount" label="重试" width="80" />
      <el-table-column prop="errorMsg" label="错误信息" min-width="220" show-overflow-tooltip />
      <el-table-column prop="createTime" label="创建时间" width="165" />
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === 'FAILED'" link type="primary" @click="retry(row)">重试</el-button>
          <span v-else class="muted">-</span>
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
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { taskApi } from '../api'

const statusOptions = ['QUEUED', 'RUNNING', 'SUCCESS', 'FAILED', 'CANCELED']
const rows = ref([])
const total = ref(0)
const loading = ref(false)
const query = reactive({ status: '', taskType: '', pageNum: 1, pageSize: 10 })

async function load() {
  loading.value = true
  try {
    const data = await taskApi.page({
      status: query.status || undefined,
      taskType: query.taskType || undefined,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    rows.value = data.rows
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  query.status = ''
  query.taskType = ''
  query.pageNum = 1
  load()
}

async function retry(row) {
  await taskApi.retry(row.id)
  ElMessage.success('已提交重试')
  load()
}

function statusTag(status) {
  if (status === 'SUCCESS') return 'success'
  if (status === 'RUNNING' || status === 'QUEUED') return 'warning'
  if (status === 'FAILED') return 'danger'
  return 'info'
}

onMounted(load)
</script>
