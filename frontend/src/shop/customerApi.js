// 集中处理顾客请求的返回值和商品图片地址。
import { sessionFetch } from '../sessionFetch.js'

export async function customerRequest(path, options) {
  const response = await sessionFetch('customer', path, options)
  if (!response.ok) {
    const data = await response.json().catch(() => null)
    const detail = data?.detail ?? data?.message
    const message = typeof detail === 'string' && /[\u4e00-\u9fff]/.test(detail) ? detail : '操作未完成，请检查输入后重试。'
    throw Object.assign(new Error(message), { status: response.status })
  }
  if (response.status === 204) return
  const payload = await response.json()
  // 登录接口用 Result 包装，登录页继续接收 data 中的顾客资料。
  return path === '/auth/login' ? payload.data : payload
}

export function catalogImage(item) {
  return '/api/customer/catalog/' + item.type + '/' + item.id + '/image'
}
