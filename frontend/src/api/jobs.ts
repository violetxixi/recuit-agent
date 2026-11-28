/**
 * 招聘 JD 管理接口封装 —— 对齐后端 JobController（/recruit/jobs）。
 * 所有接口身份取自 JWT，前端不传 userId，后端按用户隔离数据。
 */
import request from './request'
import type { Result } from '@/types'

/** JD 列表项 / 详情 */
export interface JobItem {
  id: number
  title: string
  department?: string | null
  salaryRange?: string | null
  responsibilities?: string | null
  requirements?: string | null
  keywords?: string | null
  rawContent?: string | null
  sourceType?: string
  createTime?: string
  updateTime?: string
}

/** 新增/修改 JD 请求体 */
export interface JobSaveReq {
  title: string
  department?: string
  salaryRange?: string
  responsibilities?: string
  requirements?: string
  keywords?: string
  rawContent?: string
  sourceType?: 'TEXT' | 'FILE'
}

/** 通用分页返回（对齐后端 PageResult） */
export interface PageResult<T> {
  page: number
  size: number
  total: number
  pages: number
  records: T[]
}

/** 关键词分页搜索 */
export function listJobs(params: { keyword?: string; page?: number; size?: number }): Promise<Result<PageResult<JobItem>>> {
  return request.get('/jobs', { params })
}

/** JD 详情 */
export function getJob(id: number): Promise<Result<JobItem>> {
  return request.get(`/jobs/${id}`)
}

/** 新增 JD */
export function createJob(data: JobSaveReq): Promise<Result<JobItem>> {
  return request.post('/jobs', data)
}

/** 修改 JD */
export function updateJob(id: number, data: JobSaveReq): Promise<Result<JobItem>> {
  return request.put(`/jobs/${id}`, data)
}

/** 删除 JD */
export function deleteJob(id: number): Promise<Result<void>> {
  return request.delete(`/jobs/${id}`)
}

/** 上传 PDF/Word 文件抽取 JD 文本（仅返回文本，不落库） */
export function uploadJobFile(file: File): Promise<Result<string>> {
  const form = new FormData()
  form.append('file', file)
  return request.post('/jobs/upload', form, { timeout: 60000 })
}
