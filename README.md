# BandNavBridge v1.1（支持 OriginOS 原子通知 / Android 16 Live Updates）

## v1.1 新增能力
1. 适配 **Android 16 Live Updates**：直接解析 `FLAG_PROMOTED_ONGOING` (`0x40000`) 与 `android.shortCriticalText` 胶囊短文本。
2. 适配 **vivo OriginOS 原子通知 / 原子岛**：递归遍历 `notification.extras` 中所有嵌套 `Bundle` 与 JSON 字符串，提取藏在厂商自定义字段里的导航转向与距离文本。
3. 新增 **跨包原子通知监听开关** 与 **「扫描当前原子通知」一键抓包按钮**：快速定位导航原子通知的真实包名与 Extras 键值。
