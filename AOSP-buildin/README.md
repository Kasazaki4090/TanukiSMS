# TanukiSMS · AOSP / LineageOS / Evolution X / DerpFest 系统内置版

本目录用于将 **TanukiSMS（狸短信）** 直接编译内置到开源类原生 ROM（LineageOS / AOSP / Evolution X / DerpFest，Android 11~16）的 `system_ext/priv-app` 中，**无需 Root、无需 Zygisk、无需 LSPosed** 即可实现系统级垃圾短信拦截与验证码自动提取/上屏。

---

## 目录结构

```text
AOSP-buildin/
├── README.md                                              # 本集成指南
├── tanukisms.mk                                           # 产品 Makefile（供 device.mk / common.mk 继承）
├── priv-app/
│   ├── Android.bp                                         # Soong 构建描述（platform 签名 priv-app）
│   ├── privapp-permissions-tanukisms.xml                  # 特权权限白名单
│   └── sepolicy/
│       └── private/
│           └── radio.te                                   # com.android.phone 与 priv_app Provider 通信补丁
└── patches/
    ├── TanukiSmsBridge.java                               # 放入 frameworks/opt/telephony/.../telephony/
    └── 0001-telephony-InboundSmsHandler-TanukiSMS-hook.patch  # InboundSmsHandler 极简 10 行挂钩补丁
```

---

## 集成步骤

### 1. 构建并放置 `TanukiSMS.apk`

在当前仓库根目录执行：

```powershell
.\gradlew.bat :app:assembleRelease
# 或调试阶段使用 :app:assembleDebug
```

将生成的 APK 复制为：

```text
<ROM_ROOT>/packages/apps/TanukiSMS/prebuilt/TanukiSMS.apk
```

同时将本目录（`AOSP-buildin/tanukisms.mk`、`AOSP-buildin/priv-app/Android.bp`、`AOSP-buildin/priv-app/privapp-permissions-tanukisms.xml`）复制到 `<ROM_ROOT>/packages/apps/TanukiSMS/` 下：

```text
packages/apps/TanukiSMS/
├── Android.bp
├── tanukisms.mk
├── privapp-permissions-tanukisms.xml
└── prebuilt/
    └── TanukiSMS.apk
```

### 2. 在设备树中引入模块

在 `device/<vendor>/<codename>/device.mk` 或 ROM 的 `common.mk` 中添加：

```makefile
$(call inherit-product-if-exists, packages/apps/TanukiSMS/tanukisms.mk)
```

### 3. 合入 `frameworks/opt/telephony` 补丁

1. 将 `patches/TanukiSmsBridge.java` 复制到：
   `frameworks/opt/telephony/src/java/com/android/internal/telephony/TanukiSmsBridge.java`
2. 在 `frameworks/opt/telephony/` 下应用补丁（或在 `InboundSmsHandler.java` 的 `dispatchIntent` 中手动加入对应 ~10 行调用）：

```bash
cd frameworks/opt/telephony
git apply /path/to/TanukiSMS/AOSP-buildin/patches/0001-telephony-InboundSmsHandler-TanukiSMS-hook.patch
```

> **Fail-Open 设计**：`TanukiSmsBridge` 全链路包裹 `try-catch(Throwable)`。若 `TanukiSMS` 尚未安装、被禁用或 Provider 未就绪，将立即返回 `false` 并原样放行短信，绝不影响系统收短信。

### 4. SELinux 策略（Enforcing 模式按需合入）

将 `priv-app/sepolicy/private/radio.te` 合并到 ROM 的 `system/sepolicy/private/radio.te`（或 `device/.../sepolicy/private/radio.te`），确保 `com.android.phone`（`radio` 域）允许通过 `ContentProvider` 调用 `priv_app` 域的 `io.github.tanukisms.telephony`。
