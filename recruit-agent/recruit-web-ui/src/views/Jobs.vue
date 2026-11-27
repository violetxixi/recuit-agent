<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">JD 与招聘门槛</h3>
      <el-button type="primary" @click="openCreate">新增岗位</el-button>
    </div>
    <div class="toolbar">
      <el-select v-model="status" placeholder="岗位状态" clearable style="width: 160px" @change="load">
        <el-option label="开放中" value="OPEN" />
        <el-option label="已关闭" value="CLOSED" />
      </el-select>
      <el-button @click="load">刷新</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="jobCode" label="岗位编码" width="150" />
      <el-table-column prop="title" label="岗位名称" min-width="180" />
      <el-table-column prop="city" label="城市" width="100" />
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'OPEN' ? 'success' : 'info'">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="recommendScore" label="推荐阈值" width="100" />
      <el-table-column prop="holdScore" label="待定阈值" width="100" />
      <el-table-column prop="degreeRequired" label="学历要求" width="110" />
      <el-table-column prop="minYears" label="最少年限" width="100" />
      <el-table-column label="技能要求" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">{{ (row.skillsRequired || []).join('、') || '-' }}</template>
      </el-table-column>
      <el-table-column prop="matchCount" label="匹配数" width="90" />
      <el-table-column label="操作" width="110" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openSetting(row)">门槛</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="createVisible" title="新增岗位" width="640px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="岗位编码">
          <el-input v-model="form.jobCode" placeholder="留空自动生成" />
        </el-form-item>
        <el-form-item label="岗位名称" required>
          <el-input v-model="form.title" />
        </el-form-item>
        <el-form-item label="城市">
          <el-input v-model="form.city" />
        </el-form-item>
        <el-form-item label="岗位类型">
          <el-select v-model="form.jobType" style="width: 100%">
            <el-option label="全职" value="FULL_TIME" />
            <el-option label="实习" value="INTERNSHIP" />
            <el-option label="兼职" value="PART_TIME" />
          </el-select>
        </el-form-item>
        <el-form-item label="JD 文本" required>
          <el-input v-model="form.jdText" type="textarea" :rows="6" />
        </el-form-item>
        <el-form-item label="要求 JSON">
          <el-input v-model="form.requirementsJson" type="textarea" :rows="3" placeholder='{"skills":["Java"],"degree":"本科"}' />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitCreate">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="settingVisible" title="招聘门槛" width="520px">
      <el-form :model="settingForm" label-width="100px">
        <el-form-item label="推荐阈值">
          <el-input-number v-model="settingForm.recommendScore" :min="0" :max="100" />
        </el-form-item>
        <el-form-item label="待定阈值">
          <el-input-number v-model="settingForm.holdScore" :min="0" :max="100" />
        </el-form-item>
        <el-form-item label="学历要求">
          <el-input v-model="settingForm.degreeRequired" />
        </el-form-item>
        <el-form-item label="最少年限">
          <el-input-number v-model="settingForm.minYears" :min="0" :max="30" :step="0.5" />
        </el-form-item>
        <el-form-item label="技能要求">
          <el-input v-model="settingForm.skills" placeholder="多个技能用逗号分隔" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="settingVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitSetting">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { jobApi } from '../api'

const rows = ref([])
const loading = ref(false)
const saving = ref(false)
const status = ref('')
const createVisible = ref(false)
const settingVisible = ref(false)
const settingJobId = ref(null)
const form = reactive({ jobCode: '', title: '', city: '', jobType: 'FULL_TIME', jdText: '', requirementsJson: '' })
const settingForm = reactive({ recommendScore: 80, holdScore: 60, degreeRequired: '本科', minYears: 3, skills: '' })

async function load() {
  loading.value = true
  try {
    rows.value = await jobApi.list({ status: status.value || undefined })
  } finally {
    loading.value = false
  }
}

function openCreate() {
  form.jobCode = ''
  form.title = ''
  form.city = ''
  form.jobType = 'FULL_TIME'
  form.jdText = ''
  form.requirementsJson = ''
  createVisible.value = true
}

async function submitCreate() {
  if (!form.title.trim() || !form.jdText.trim()) {
    ElMessage.warning('岗位名称与 JD 文本不能为空')
    return
  }
  saving.value = true
  try {
    await jobApi.create({ ...form })
    ElMessage.success('岗位已创建')
    createVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

function openSetting(row) {
  settingJobId.value = row.id
  settingForm.recommendScore = row.recommendScore ?? 80
  settingForm.holdScore = row.holdScore ?? 60
  settingForm.degreeRequired = row.degreeRequired || '本科'
  settingForm.minYears = Number(row.minYears ?? 3)
  settingForm.skills = (row.skillsRequired || []).join(',')
  settingVisible.value = true
}

async function submitSetting() {
  saving.value = true
  try {
    const skills = settingForm.skills.split(/[,，]/).map((item) => item.trim()).filter(Boolean)
    await jobApi.updateSetting(settingJobId.value, {
      recommendScore: settingForm.recommendScore,
      holdScore: settingForm.holdScore,
      degreeRequired: settingForm.degreeRequired,
      minYears: settingForm.minYears,
      skills
    })
    ElMessage.success('门槛已更新')
    settingVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>
