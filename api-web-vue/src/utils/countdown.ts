import { onBeforeUnmount, ref } from 'vue'

/**
 * 验证码倒计时。
 *
 * 各页面原本各自实现一份 timer + countdown，卸载时容易漏清理。
 * 统一在这里维护：组件卸载自动清定时器，重复调用 start 会重置。
 */
export function useCountdown(seconds = 60) {
  const remaining = ref(0)
  let timer: ReturnType<typeof setInterval> | null = null

  const clear = () => {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  const start = () => {
    clear()
    remaining.value = seconds
    timer = setInterval(() => {
      remaining.value -= 1
      if (remaining.value <= 0) clear()
    }, 1000)
  }

  onBeforeUnmount(clear)

  return { remaining, start, clear }
}
