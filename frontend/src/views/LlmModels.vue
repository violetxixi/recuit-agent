<script setup lang="ts">
/**
 * 模型管理页 —— 严格只调 api/llm.ts 方法。
 * 后端自动按当前用户过滤可见范围（BUILTIN/PLATFORM/created_by=me），
 * 前端不需要手动过滤，直接把 listModels() 返回全部渲染即可。
 * ROOT 能增删改所有模型（除了 BUILTIN scope），USER 只能改自己的。
 */
import { onMounted, reactive, ref, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listModels, createModel, updateModel, deleteModel, activateModel, testConnection } from '@/api/llm'
import type { LlmModel, LlmModelSaveReq } from '@/api/llm'
import { listCategories } from '@/api/category'
import type { Category } from '@/api/category'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const loading = ref(false)
const list = ref<LlmModel[]>([])
const categories = ref<Category[]>([])

// 对话框状态
const dialog = reactive({
  visible: false,
  mode: 'create' as 'create' | 'edit',
  editing: null as LlmModel | null,
  loading: false,
  form: reactive<LlmModelSaveReq>({
    modelId: '', modelName: '', apiBase: '', apiKey: '',
    modelScope: auth.isRoot ? 'PRIVATE' : undefined,
    categoryId: null, status: 'ENABLED', remark: '',
  }),
})

async function loadList() {
  loading.value = true
  try { list.value = (await listModels()).data! } finally { loading.value = false }
}
async function loadCategories() {
  try { categories.value = (await listCategories()).data! } catch { /* 可选 */ }
}

function openCreate() {
  dialog.mode = 'create'
  dialog.editing = null
  Object.assign(dialog.form, {
    modelId: '', modelName: '', apiBase: '', apiKey: '',
    modelScope: auth.isRoot ? 'PRIVATE' : undefined,
    categoryId: null, status: 'ENABLED', remark: '',
  })
  dialog.visible = true
}
function openEdit(row: LlmModel) {
  dialog.mode = 'edit'
  dialog.editing = row
  // apiKey 后端脱敏返回 ****，编辑时不填 → 后端不覆盖原密钥
  Object.assign(dialog.form, {
    modelId: row.modelId, modelName: row.modelName, apiBase: row.apiBase,
    apiKey: '', // 留空表示不修改原密钥
    modelScope: row.modelScope, categoryId: row.categoryId,
    status: row.status, remark: row.remark || '',
  })
  dialog.visible = true
}

async function submit() {
  if (!dialog.form.modelId || !dialog.form.modelName || !dialog.form.apiBase) {
    ElMessage.warning('请填写必填项')
    return
  }
  // 编辑时若 apiKey 是原始脱敏 ****，别提交给后端（后端会当成"改成明文 ****"）
  const payload: LlmModelSaveReq = { ...dialog.form }
  if (dialog.mode === 'edit' && (!payload.apiKey || payload.apiKey === '****')) {
    payload.apiKey = undefined
  }
  dialog.loading = true
  try {
    if (dialog.mode === 'create') {
      await createModel(payload)
      ElMessage.success('新增成功')
    } else {
      await updateModel(dialog.editing!.id, payload)
      ElMessage.success('修改成功')
    }
    dialog.visible = false
    await loadList()
  } finally { dialog.loading = false }
}

async function handleDelete(row: LlmModel) {
  await ElMessageBox.confirm(`确认删除模型「${row.modelName}」？`, '提示', { type: 'warning' })
  await deleteModel(row.id)
  ElMessage.success('删除成功')
  await loadList()
}

async function handleActivate(row: LlmModel) {
  try {
    await ElMessageBox.confirm(`激活模型「${row.modelName}」为当前对话模型？`, '提示', { type: 'info' })
    await activateModel(row.id)
    ElMessage.success('已激活')
    await loadList()
  } catch { /* 用户取消 */ }
}

async function handleTest(row: LlmModel) {
  // test 接口不走 DB，需要临时 apiKey（row.apiKey 是脱敏的 ****，需用户填写）
  ElMessageBox.prompt('请输入明文 API Key（仅本次测试使用，不保存）',
    `连接测试：${row.modelName}`, { inputPattern: /.+/, inputErrorMessage: 'Key 不能为空', inputType: 'password' }
  ).then(async ({ value }) => {
    const res = await testConnection({ apiBase: row.apiBase, apiKey: value, modelId: row.modelId })
    if (res.data?.success) ElMessage.success('连接成功')
    else ElMessage.error(res.data?.message || '连接失败')
  }).catch(() => {})
}

// ====== 模板辅助 ======
const scopeTag = computed(() => ({
  BUILTIN:  { type: 'info',    text: '系统内置' },
  PLATFORM: { type: 'success', text: '平台共享' },
  PRIVATE:  { type: 'warning', text: '个人私有' },
}))
function scopeInfo(s: string) { return scopeTag.value[s as keyof typeof scopeTag.value] || { type: '', text: s } }

/**
 * 判断当前用户是否有权编辑/删除该行模型。
 * BUILTIN 模型仅 ROOT 可改；其他模型只要我是创建者或是 ROOT 就能改。
 * 后端 checkOwnership 会最终兜底，这里只是 UI 层提前禁用，避免用户点了才看到 403。
 */
function canEdit(row: LlmModel): boolean {
  if (auth.isRoot) return true                           // ROOT 全能
  if (row.modelType === 'BUILTIN') return false          // BUILTIN 仅 ROOT 可改
  if (row.modelScope === 'PLATFORM') return false       // PLATFORM 模型（ROOT 发布的）非创建者不可改
  // 自己的 PRIVATE 或自己创建的 PLATFORM
  if (row.createdBy != null && row.createdBy === auth.user?.id) return true
  return false
}
function canDelete(row: LlmModel): boolean {
  return canEdit(row) // 权限规则和编辑一致
}

onMounted(() => { loadList(); loadCategories() })
</script>

<template>
  <div class="page-header">
    <h3>模型管理</h3>
    <el-button type="primary" @click="openCreate">+ 新增模型</el-button>
  </div>

  <el-table :data="list" v-loading="loading" stripe border>
    <el-table-column prop="modelName" label="名称" min-width="140" />
    <el-table-column prop="modelId"   label="Model ID" min-width="160" />
    <el-table-column label="类型" width="100">
      <template #default="{ row }">
        <el-tag :type="row.modelType === 'BUILTIN' ? 'info' : ''" size="small">
          {{ row.modelType === 'BUILTIN' ? '内置' : '自定义' }}
        </el-tag>
      </template>
    </el-table-column>
    <el-table-column label="可见范围" width="100">
      <template #default="{ row }">
        <el-tag :type="scopeInfo(row.modelScope).type" size="small">
          {{ scopeInfo(row.modelScope).text }}
        </el-tag>
      </template>
    </el-table-column>
    <el-table-column prop="categoryName" label="分类" width="120" />
    <el-table-column label="状态" width="120">
      <template #default="{ row }">
        <el-tag :type="row.status === 'ENABLED' ? 'success' : 'danger'" size="small">
          {{ row.status === 'ENABLED' ? '启用' : '停用' }}
        </el-tag>
        <el-tag v-if="row.isActive === 1" type="primary" size="small" style="margin-left: 4px;">当前激活</el-tag>
      </template>
    </el-table-column>
    <el-table-column prop="apiBase" label="API 地址" min-width="200" show-overflow-tooltip />
    <el-table-column label="API Key" width="80">
      <template #default="{ row }">
        <code>{{ row.apiKey || '****' }}</code>
      </template>
    </el-table-column>
    <el-table-column label="操作" width="260" fixed="right">
      <template #default="{ row }">
        <el-button link type="primary" size="small" :disabled="row.isActive === 1" @click="handleActivate(row)">激活</el-button>
        <el-button link type="primary" size="small" @click="handleTest(row)">测试</el-button>
        <el-tooltip v-if="!canEdit(row)" content="仅创建者或 ROOT 可编辑；BUILTIN 仅 ROOT 可操作" placement="top">
          <el-button link type="primary" size="small" disabled @click="openEdit(row)">编辑</el-button>
        </el-tooltip>
        <el-button v-else link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
        <el-tooltip v-if="!canDelete(row)" content="仅创建者或 ROOT 可删除；BUILTIN 不允许删除" placement="top">
          <el-button link type="danger" size="small" disabled @click="handleDelete(row)">删除</el-button>
        </el-tooltip>
        <el-button v-else link type="danger" size="small" @click="handleDelete(row)">删除</el-button>
      </template>
    </el-table-column>
  </el-table>

  <!-- 增/改对话框 -->
  <el-dialog v-model="dialog.visible" :title="dialog.mode === 'create' ? '新增模型' : '编辑模型'" width="560px">
    <el-form :model="dialog.form" label-width="100px">
      <el-form-item label="Model ID" required>
        <el-input v-model="dialog.form.modelId" placeholder="如 qwen-plus / gpt-4o" />
      </el-form-item>
      <el-form-item label="名称" required>
        <el-input v-model="dialog.form.modelName" placeholder="模型展示名" />
      </el-form-item>
      <el-form-item label="API 地址" required>
        <el-input v-model="dialog.form.apiBase" placeholder="https://dashscope.aliyuncs.com/compatible-mode/v1" />
      </el-form-item>
      <el-form-item label="API Key" :required="dialog.mode === 'create'">
        <el-input v-model="dialog.form.apiKey" type="password" show-password
                  :placeholder="dialog.mode === 'edit' ? '留空则不修改原密钥' : '请填写明文 API Key'" />
      </el-form-item>
      <el-form-item label="可见范围">
        <el-select v-if="auth.isRoot" v-model="dialog.form.modelScope" style="width:100%"
                   :disabled="dialog.mode === 'edit' && dialog.editing?.modelScope === 'BUILTIN'">
          <el-option label="个人私有（默认）" value="PRIVATE" />
          <el-option label="平台共享（所有登录用户可见）" value="PLATFORM" />
        </el-select>
        <el-tag v-else type="warning">个人私有（USER 身份强制）</el-tag>
      </el-form-item>
      <el-form-item label="分类">
        <el-select v-model="dialog.form.categoryId" clearable placeholder="未分类" style="width:100%">
          <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态">
        <el-radio-group v-model="dialog.form.status">
          <el-radio-button value="ENABLED">启用</el-radio-button>
          <el-radio-button value="DISABLED">停用</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="dialog.form.remark" type="textarea" rows="2" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialog.visible = false">取消</el-button>
      <el-button type="primary" :loading="dialog.loading" @click="submit">确定</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.page-header h3 { margin: 0; color: #303133; }
</style>
