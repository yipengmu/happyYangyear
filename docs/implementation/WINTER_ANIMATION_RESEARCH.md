# 冬季陪伴动画调研

调研日期：2026-12-10。目标是原生 Android 首页里安静、偶发、可读的小动作。本文将平台事实与本项目的设计建议分开；动作节奏是艺术指导参数，不是羊的生理规律，也不把喷嚏解释为患病。

## 现状与选择

代码基线：`StageView` 通过 Canvas 绘制现有小羊位图，复用 32×40 网格处理眼睛和嘴部；设置了 software layer。`WinterScene` 有固定纸纹与 40 枚飘雪，冬季每 50 ms 请求重绘；当前没有角色积雪与自主动作。`app/build.gradle` 的 minSdk 为 26。现有 `artworkBounds()` 每次返回新 `RectF`，加入动画时应一起避免热路径分配。

| 路径 | 适配判断 | 本次结论 |
| --- | --- | --- |
| Canvas 网格＋单一动作状态机＋积雪粒子 | 可以沿用小羊原图、坐标与表情，统一控制身体变形和雪的脱离 | 采用，新增代码与参数均可独立验证 |
| 逐帧位图 / AnimatedVectorDrawable | Android 原生支持位图帧序列及矢量属性动画，但本项目需要额外产出动作素材，并协调积雪挂点 | 将来需要明显转身、遮挡或大幅姿态变化时评估 |
| Lottie | 官方库将 After Effects / Bodymovin JSON 原生渲染；适合有专门动效素材生产流程的场景，现有单张位图与动态积雪仍要额外绑定 | 本次收益不足以引入素材重制与依赖 |
| CSS 动画 | 当前舞台是 Java `View` / Canvas，无 DOM；采用 CSS 需要另加 WebView 或替换渲染层 | 不适用 |

平台依据：[Canvas.drawBitmapMesh](https://developer.android.com/reference/android/graphics/Canvas#drawBitmapMesh(android.graphics.Bitmap,int,int,float[],int,int[],int,android.graphics.Paint)) 支持指定网格顶点；网格抗锯齿不受 `ANTI_ALIAS_FLAG` 控制，应靠小幅变形与真机画面检查保护边缘。[Android Drawable 动画](https://developer.android.com/develop/ui/views/animations/drawable-animation)说明逐帧与矢量两条原生路径；[Lottie 官方仓库](https://github.com/airbnb/lottie-android)说明其素材格式及原生渲染方式。

## 动作设计建议

采用互斥状态 `IDLE → 动作 → RECOVER → IDLE`，动作由前台可见时间和冷却间隔触发，避免三个独立定时器碰巧同时播放。状态机只输出姿态参数；绘制与粒子复用同一组参数。录制、实时换脸、校准或换装时不争用表情和身体姿态。

- **冷颤**：先轻收肩，再有两三次小幅、衰减的左右颤动，最后缓慢放松。脚底权重接近零，头、耳、躯干有少量相位差；不持续整张图等幅平移。建议总长 0.8–1.4 秒，横向峰值约角色宽度 0.4%–0.8%。
- **喷嚏**：用 0.4–0.7 秒短蓄力（眼微眯、头微抬）建立可读性，再用约 0.12–0.20 秒向前的小低头及 0.3–0.6 秒回弹恢复；身体跟随头部但幅度更小。一次动作只触发一次释放事件，保留较长静息间隔；不增加文字气泡、声音或震动。
- **积雪**：在头顶、肩部、外露毛团等少数经过原图确认的向上轮廓上设置局部坐标挂点，缓慢增长覆盖量并设上限；不在眼、嘴、角的前方铺白条。积雪必须跟随对应身体变形，不能悬停在屏幕坐标。
- **抖雪**：短暂收身后，头和躯干错相摆动，振幅衰减回中；足部保持接地。达到释放时刻后，从当前积雪挂点的变形后位置释放有限颗粒，方向与当时摆动方向一致，并加小范围离散、向下加速度与淡出。同步扣减挂点覆盖量，留下少量残雪后重新积累。

这些形态是“动作可读、节奏克制”的动画方案，没有引用或推断真实动物的冷颤频率、喷嚏成因或抖雪生物力学。

## 时间、可访问性与性能

1. **用单调时间，另做前台累计。** `SystemClock.uptimeMillis()` 单调且不计深睡；它仍会在应用处于后台、CPU 醒着时增长，因此不能直接把它当可见陪伴时长。仅在 Activity 已恢复、View 已附着且可见、窗口可见时累计 `activeMs`，暂停时清空上次采样基准，恢复后不补播漏掉的动作。不要使用墙上时钟。依据：[SystemClock](https://developer.android.com/reference/android/os/SystemClock)。
2. **自绘动画需主动尊重系统动画设置。** minSdk 26 可用 `ValueAnimator.areAnimatorsEnabled()`；禁用时冻结自主动作与动态粒子，显示稳定的中立角色和静态雪景。API 33+ 可读取 `getDurationScale()`，并按比例延长动作时长；API 26–32 可读 `Settings.Global.ANIMATOR_DURATION_SCALE` 补充比例支持，或明确只保证开关。自定义 Canvas 公式不应假设系统会自动缩放。非零动画比例仅调动作速度，不压缩两次动作之间的休息。依据：[ValueAnimator](https://developer.android.com/reference/android/animation/ValueAnimator)、[ANIMATOR_DURATION_SCALE](https://developer.android.com/reference/android/provider/Settings.Global#ANIMATOR_DURATION_SCALE)。
3. **帧率与动作进度分离。** 50 ms 间隔约为 20 fps，喷嚏的快速阶段容易只剩两三帧。建议动作或飞雪期间请求 `postInvalidateOnAnimation()`，静息时保留低频雪景刷新；进度按时间计算，不能按画了多少帧推进。[View](https://developer.android.com/reference/android/view/View#postInvalidateOnAnimation()) 明确该方法通常在下一显示帧请求重绘。先保留现有 software layer，再以设备数据决定是否调整。
4. **不在每帧创建对象。** 复用网格、`Paint`、`Path`、`RectF`、固定容量粒子数组；尺寸、位图或 rig 变化时才重算静态权重与挂点。随机值在动作开始/粒子释放时生成，避免每帧随机抖动；渲染中不解码素材或读取位图像素。Android 官方要求消除 `onDraw()` 的分配，减少无必要的 invalidate，以免 GC 和绘制负担造成停顿。依据：[Optimize a custom view](https://developer.android.com/develop/ui/views/layout/custom-views/optimizing-view)。

## 可度量验收建议

以下为建议验收阈值，最终动作间隔与幅度应统一放入参数，允许视觉验证后调整。

- 以前台可见时间播放 120 秒：至少看见一次冷颤、喷嚏与完整积雪→抖雪过程；同一时刻最多一个自主动作，每次结束后静息至少 8 秒。不得出现固定几秒一次的机械循环。
- 固定时刻截图覆盖静息、蓄力、动作峰值、释放、恢复：脚底相对地面位移不超过角色高度 0.5%，眼嘴不被雪覆盖，恢复姿态回到基线。
- 固定种子或可注入时间验证：跳帧跨过释放时刻仍只释放一次；同一输入时间给出同一姿态；雪量不为负且不超过上限，飞雪数量不超过池容量。
- 进入后台或锁屏 30 秒后返回：自主动作不连播补账，积雪与动作保持暂停语义。离开冬季、校准及实时换脸时不触发冬季动作。
- 系统动画比例设为 0：角色与雪保持静态；恢复为 1 后重新进入平缓节奏，不立即集中触发历史事件。API 33+ 在比例 2 时动作时间约翻倍。
- 真机连续播放至少 2 分钟：动画热路径不新增持续分配；记录动作期间帧时间与卡顿。60 Hz 设备以大多数动作帧在 16.7 ms 预算内为目标，若现有 software layer 超预算，先减少静态背景重绘及热路径计算，再讨论渲染迁移。

## 取舍与待视觉验证项

首版只在正面原图上做有限变形。若要大角度头转动、耳朵独立翻面或明显轮廓变化，单图网格会拉伸纹理；届时应增加分层素材或经过美术确认的动画资产。需要在实际小羊图上验证肩、头顶挂点与轻微变形，不能凭坐标数值宣布“自然”。
