# CrossWalk Android 4.4 崩溃修复指南

## 问题描述

在 Android 4.4 (API 19) 设备上使用 CrossWalk WebView 时，应用会因为 `ApiCompatibilityUtils` 类中的方法调用而崩溃。

### 崩溃日志
```
java.lang.NoSuchMethodError: org.chromium.base.ApiCompatibilityUtils.setStatusBarColor
    at org.xwalk.core.internal.XWalkUIClientInternal.onDidChangeThemeColor
    ...
Fatal signal 6 (SIGABRT)
```

### 崩溃原因

CrossWalk 内部调用了 `ApiCompatibilityUtils.setStatusBarColor(Window, int)` 方法，但：

1. **原始实现问题**：CrossWalk AAR 中的 `ApiCompatibilityUtils` 类在 Android 4.4 上会抛出 `AssertionError`
2. **API 不存在**：`Window.setStatusBarColor()` 方法只在 Android 5.0+ (API 21) 才存在
3. **Native 层崩溃**：Chromium 检测到 Java 异常后调用 `abort()` 导致应用崩溃

---

## 修复方案

### 核心思路

1. 从 CrossWalk AAR 中删除原始的 `ApiCompatibilityUtils.class`
2. 创建自定义的 `ApiCompatibilityUtils.java` 类，添加版本检查
3. 重新打包 AAR 文件

---

## 详细步骤

### 步骤 1：解压 AAR 文件

```powershell
# 创建工作目录
$workDir = "app\libs\xwalk_patched"
New-Item -ItemType Directory -Path $workDir -Force

# 解压 AAR
Copy-Item "app\libs\xwalk_core_library-23.53.589.4.aar" "$workDir\xwalk.zip"
Expand-Archive -Path "$workDir\xwalk.zip" -DestinationPath "$workDir\extracted" -Force

# 解压 classes.jar
Copy-Item "$workDir\extracted\classes.jar" "$workDir\classes.zip"
Expand-Archive -Path "$workDir\classes.zip" -DestinationPath "$workDir\classes_extracted" -Force
```

### 步骤 2：删除原始类

```powershell
# 删除 ApiCompatibilityUtils 相关的类文件
Remove-Item "$workDir\classes_extracted\org\chromium\base\ApiCompatibilityUtils.class" -Force
Remove-Item "$workDir\classes_extracted\org\chromium\base\ApiCompatibilityUtils`$*.class" -Force
```

### 步骤 3：创建自定义类

在 `app/src/main/java/org/chromium/base/` 目录下创建 `ApiCompatibilityUtils.java`：

```java
package org.chromium.base;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.view.Window;

public class ApiCompatibilityUtils {
    public static final boolean ASSERTIONS_DISABLED = true;
    
    // 关键修复：添加版本检查
    public static void setTaskDescription(Activity activity, String label, Bitmap icon, int color) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                ActivityManager.TaskDescription description = 
                    new ActivityManager.TaskDescription(label, icon, color);
                activity.setTaskDescription(description);
            } catch (Exception e) {
                // 忽略错误
            }
        }
        // Android 4.4 上不执行任何操作，避免崩溃
    }
    
    // 关键修复：Window 版本的 setStatusBarColor
    public static void setStatusBarColor(Window window, int color) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.setStatusBarColor(color);
        }
        // Android 4.4 上不执行任何操作，避免崩溃
    }
    
    // 其他方法...
}
```

### 步骤 4：重新打包 AAR

```powershell
# 重新打包 classes.jar
Push-Location "$workDir\classes_extracted"
jar cf "..\extracted\classes.jar" *
Pop-Location

# 重新打包 AAR
Push-Location "$workDir\extracted"
jar cf "..\xwalk_core_library_patched.aar" *
Pop-Location
```

### 步骤 5：更新 build.gradle

```kotlin
dependencies {
    // 使用修复后的 AAR
    implementation(files("libs/xwalk_patched/xwalk_core_library_patched.aar"))
}
```

---

## 修复的关键方法

| 方法 | 问题 | 修复 |
|------|------|------|
| `setTaskDescription` | `TaskDescription` 类在 Android 4.4 不存在 | 添加 `SDK_INT >= LOLLIPOP` 检查 |
| `setStatusBarColor(Window, int)` | `Window.setStatusBarColor()` 在 Android 4.4 不存在 | 添加版本检查，旧版本忽略 |
| `finishAfterTransition` | Android 5.0+ 方法 | 添加版本检查 |
| `finishAndRemoveTask` | Android 5.0+ 方法 | 添加版本检查 |

---

## 文件结构

```
app/
├── libs/
│   ├── xwalk_core_library-23.53.589.4.aar  (原始文件，保留备份)
│   └── xwalk_patched/
│       └── xwalk_core_library_patched.aar  (修复后的 AAR)
└── src/main/java/org/chromium/base/
    └── ApiCompatibilityUtils.java  (自定义修复类)
```

---

## 验证修复

编译并安装后，检查日志：

```
# 正常情况 - 没有崩溃
Displayed com.thanksplay.oldnetplay/.MainActivity: +403ms

# 如果看到这个警告，说明修复生效
OldNetPlay: ASSERTIONS_DISABLED 字段不存在
```

---

## 注意事项

1. **不要删除原始 AAR**：保留 `xwalk_core_library-23.53.589.4.aar` 作为备份
2. **编译警告可忽略**：`使用或覆盖了已过时的 API` 警告是正常的，因为我们需要兼容旧版 Android
3. **MultiDex 启动延迟**：应用首次启动会稍慢，这是正常的

---

## 相关问题修复

### SSL 证书错误

如果遇到 SSL 证书验证失败，可以在 `MainActivity.kt` 中添加：

```kotlin
private fun ignoreSslErrors() {
    try {
        val getContentViewCore = xWalkView.javaClass.getDeclaredMethod("getContentViewCore")
        getContentViewCore.isAccessible = true
        val contentViewCore = getContentViewCore.invoke(xWalkView)
        
        if (contentViewCore != null) {
            val getNetworkContext = contentViewCore.javaClass.getDeclaredMethod("getNetworkContext")
            getNetworkContext.isAccessible = true
            val networkContext = getNetworkContext.invoke(contentViewCore)
            
            if (networkContext != null) {
                val setIgnoreCertificateErrors = networkContext.javaClass.getDeclaredMethod(
                    "setIgnoreCertificateErrors", Boolean::class.java
                )
                setIgnoreCertificateErrors.isAccessible = true
                setIgnoreCertificateErrors.invoke(networkContext, true)
            }
        }
    } catch (e: Exception) {
        // 忽略错误
    }
}
```

---

## 总结

通过创建自定义的 `ApiCompatibilityUtils` 类并替换 CrossWalk AAR 中的原始类，我们成功解决了 Android 4.4 上的崩溃问题。核心修复是添加 Android 版本检查，确保只在支持的 API 级别上调用相应方法。
