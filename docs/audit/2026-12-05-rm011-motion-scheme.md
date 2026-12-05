# RM-011 动效：Material 组件的 motionScheme 改走 RmMotionTokens

日期：2026-12-05
分支：`refactor/rm011-motion-scheme`
基线：master `36ca01b12`

## 缺口

`POLICY_2.1.0.md` 与计划书里 RM-011 反复点名的最后一块代码缺口是「material motionScheme 仍用自带」。
实测确认：`Theme.kt` 里写的是

```kotlin
MaterialExpressiveTheme(
    ...
    motionScheme = MotionScheme.expressive(),
)
```

而 `RmTokens.kt` 早就有 `RmMotionTokens`（三档弹簧 `spatialFast/Default/Slow`、三档 tween
`effectsFast/Default/Slow`，外加 `press`/`reveal` 两个语义位）以及 `RmSpring.spec()` /
`RmTween.spec()` 两个转换扩展——token 齐了，但没人把它接到 Material 的 `motionScheme` 上。
两套数值并存的后果不是「难看」，是**同一次交互里 Material 组件和自定义组件弹得不一样快**
（例如抽屉用 token 弹簧、`AnimatedVisibility` 用库默认弹簧）。

## 改法

新增 `ui/theme/RmMotionScheme.kt`：实现 Material3 的 `MotionScheme` 接口，六个方法直接取
`RmMotionTokens` 的六个档位（空间→弹簧，纯淡入淡出→tween）。`Theme.kt` 用
`remember { RmMotionScheme(RmTokensShapes.tokens.motion) }` 传进 `MaterialExpressiveTheme`，
并删掉 `MotionScheme.expressive()` 与随之无用的 import。

接口签名按 `androidx.compose.material3:material3:1.5.0-rc01` 的实际产物核对过
（`defaultSpatialSpec` / `fastSpatialSpec` / `slowSpatialSpec` / `defaultEffectsSpec` /
`fastEffectsSpec` / `slowEffectsSpec`，均返回 `FiniteAnimationSpec<T>`），不是照文档猜的。

## 测试

`app/src/test/.../ui/theme/RmMotionSchemeTest.kt`（JVM 单测，不需要模拟器）：

1. 三档空间动效是 `SpringSpec`，`stiffness`/`dampingRatio` 与 token 逐一对齐；
2. 三档淡入淡出是 `TweenSpec`，`durationMillis` 与 token 一致；
3. 默认空间动效**不等于** `MotionScheme.expressive()` 的数值（防止「接了但接的是库默认」）；
4. 源码守卫：`Theme.kt` 不许再出现 `MotionScheme.expressive(` / `MotionScheme.standard(`，
   且必须把 `motionScheme = motionScheme` 传给 `MaterialExpressiveTheme`——下一轮谁改回去，单测直接红。

## 仍未勾选

这一条只补「动效」这一项。RM-011 的其它缺口（裸间距、裸圆角、写死字号、裸 `Card`）仍在分批迁移，
真机观感按 `docs/acceptance/device-deferral.md` 延期；RM-011 保持未勾选。
