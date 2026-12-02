import { createApp } from 'vue'
import { createPinia } from 'pinia'
import router from './router'
// 引入基础样式，组件样式由 unplugin-vue-components 按需加载。
import 'element-plus/theme-chalk/base.css'
// JS 调用的消息和确认框组件需显式引入样式。
import 'element-plus/theme-chalk/el-message.css'
import 'element-plus/theme-chalk/el-message-box.css'
import './style.css'
import App from './App.vue'

const app = createApp(App)
const pinia = createPinia()

// 图标不再全量注册：各页面已具名 import（如 import { Fold } from '@element-plus/icons-vue'）。
// import * as Icons 会让 3.5MB / 1000+ 图标的整包无法被 tree-shake，
// 且运行时要循环注册上千个全局组件。

app.use(pinia)
app.use(router)
app.mount('#app')
