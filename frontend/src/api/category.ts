/**
 * 分类管理接口封装 —— 对齐后端 CategoryController。
 * 页面组件只 import 这里的方法。
 */
import request from './request'
import type { Result } from '@/types'

/** 分类实体 —— 严格对齐后端 SysCategory 字段（name / sort / description） */
export interface Category {
  id: number
  name: string
  sort: number
  description?: string
  createTime?: string
  updateTime?: string
}
export interface CategorySaveReq {
  name: string
  sort?: number
  description?: string
}

export function listCategories(): Promise<Result<Category[]>> {
  return request.get('/categories')
}
export function createCategory(data: CategorySaveReq): Promise<Result<Category>> {
  return request.post('/categories', data)
}
export function updateCategory(id: number, data: CategorySaveReq): Promise<Result<Category>> {
  return request.put(`/categories/${id}`, data)
}
export function deleteCategory(id: number): Promise<Result<void>> {
  return request.delete(`/categories/${id}`)
}
