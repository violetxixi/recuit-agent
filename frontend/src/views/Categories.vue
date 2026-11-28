<script setup lang="ts">
/**
 * 分类管理页 —— ROOT 可增删改，USER 只读（后端 Controller 层 ensureRoot 拦截，
 * 前端按 auth.isRoot 隐藏/禁用写按钮，避免 USER 看到按钮点了还 403）。
 *
 * 后端对齐：SysCategory entity 只有 id / name / sort / description（没有 categoryCode），
 * CategorySaveRequest DTO 也只有 name / sort / description。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listCategories, createCategory, updateCategory, deleteCategory } from '@/api/category'
import type { Category, CategorySaveReq } from '@/api/category'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const loading = ref(false)
const list = ref<Category[]>([])

const dialog = reactive({
  visible: false,
  mode: 'create' as 'create' | 'edit',
  editing: null as Category | null,
  loading: false,
  form: reactive<CategorySaveReq>({ name: '', sort: 0, description: '' }),
})

async function loadList() {
  loading.value = true
  try { list.value = (await listCategories()).data! } finally { loading.value = false }
}

function openCreate() {
  dialog.mode = 'create'
  dialog.editing = null
  Object.assign(dialog.form, { name: '', sort: 0, description: '' })
  dialog.visible = true
}
function openEdit(row: Category) {
  dialog.mode = 'edit'
  dialog.editing = row
  Object.assign(dialog.form, {
    name: row.name, sort: row.sort, description: row.description || '',
  })
  dialog.visible = true
}

async function submit() {
  if (!dialog.form.name) { ElMessage.warning('请填写分类名称'); return }
  dialog.loading = true
  try {
    if (dialog.mode === 'create') await createCategory({ ...dialog.form })
    else await updateCategory(dialog.editing!.id, { ...dialog.form })
    ElMessage.success(dialog.mode === 'create' ? '新增成功' : '修改成功')
    dialog.visible = false
    await loadList()
  } finally { dialog.loading = false }
}

async function handleDelete(row: Category) {
  try {
    await ElMessageBox.confirm(`确认删除分类「${row.name}」？若有模型引用该分类，后端会拒绝删除。`, '提示', { type: 'warning' })
    await deleteCategory(row.id)
    ElMessage.success('删除成功')
    await loadList()
  } catch { /* 用户取消或后端业务错误（已由 request.ts 弹错） */ }
}

onMounted(loadList)
</script>

<template>
  <div class="page-header">
    <h3>分类管理</h3>
    <el-button v-if="auth.isRoot" type="primary" @click="openCreate">+ 新增分类</el-button>
  </div>

  <el-alert v-if="!auth.isRoot" type="info" :closable="false" class="tip">
    当前账号为 USER 身份，仅 ROOT 可修改分类（阶段③权限规则）。
  </el-alert>

  <el-table :data="list" v-loading="loading" stripe border>
    <el-table-column prop="name"        label="分类名称" min-width="140" />
    <el-table-column prop="sort"        label="排序"      width="80" />
    <el-table-column prop="description" label="描述"      min-width="220" show-overflow-tooltip />
    <el-table-column v-if="auth.isRoot" label="操作" width="180" fixed="right">
      <template #default="{ row }">
        <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
        <el-button link type="danger"  size="small" @click="handleDelete(row)">删除</el-button>
      </template>
    </el-table-column>
  </el-table>

  <el-dialog v-model="dialog.visible" :title="dialog.mode === 'create' ? '新增分类' : '编辑分类'" width="480px">
    <el-form :model="dialog.form" label-width="90px">
      <el-form-item label="分类名称" required>
        <el-input v-model="dialog.form.name" placeholder="如 聊天 / 代码生成" />
      </el-form-item>
      <el-form-item label="排序">
        <el-input-number v-model="dialog.form.sort" :min="0" controls-position="right" />
      </el-form-item>
      <el-form-item label="描述">
        <el-input v-model="dialog.form.description" type="textarea" rows="2" />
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
.tip { margin-bottom: 16px; }
</style>
