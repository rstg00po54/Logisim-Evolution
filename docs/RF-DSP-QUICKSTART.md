# RF / DSP 采样仿真 v0.1

本版本在原有 CPU / 数字仿真基础上新增 RF / DSP 内置库。它是离散时间行为模型，不是 SPICE，也不模拟真实射频功率、电压单位、阻抗、寄生参数或模拟电气网络。

## 第一次运行

1. 使用 Java 21 构建：`./gradlew shadowJar`（Windows：`gradlew.bat shadowJar`）。
2. 运行 build/libs 中的 all.jar（`java -jar 文件名`），打开 `examples/dsp/rf-mixing.circ`。
3. 启用模拟与自动时钟，建议先设置 1 kHz 或更快的 Logisim tick 频率以便观察；仪器需要 512 个上升沿填满 FFT 帧。
4. 上方两个信号源为 8 kHz 和 12 kHz，采样率 128 kSa/s。四个仪器分别是混频频谱、滤波后频谱、双通道波形、I/Q 星座图。

| 元件 | 端口 | 属性 |
| --- | --- | --- |
| Waveform / IQ Source | CLK，RST，I，Q | 波形（正弦、方波、三角、常量），频率、采样率、幅度、初相、直流偏置 |
| RF Mixer | RF，LO，OUT | 理想实数乘法 |
| Low-pass (RC / IIR) | IN，CLK，RST，OUT | 采样率、极点频率，匹配极点一阶 IIR |
| Scope / FFT / IQ | A/I，B/Q，CLK，CLR | SCOPE/FFT/XY、采样率、纵轴范围、时域显示点数（16–512）、Hann/矩形窗 |

新建项目默认加载该库。旧工程可以通过 Project → Load Library → Built-in Library 加载 RF / DSP，不需要改 CPU 电路。

## 信号与时钟约定

- 所有样本为 IEEE-754 float32，使用现有 Logisim 32 位数据线。可接浮点运算库（32 位）；普通数字整数总线不能直接作为数值样本，须先经数值转换。
- CLK 与 RST/CLR 是独立的 1 位数字信号。RST/CLR 高有效，可以不连接。上升沿采样一次；没有从低到高的明确边沿就不会采样。
- 所有采样组件的 Sample rate 必须一致。采样率是仿真物理时间的标定，而 Logisim tick 频率仅控制计算速度；1 个默认 Clock 周期需要 2 次 tick。这不是实时 128 kSa/s 硬件执行。
- 信号源 I=cos(θ)，Q=sin(θ)，每个上升沿相位增加 2πf/Fs；方波、三角波按同样的四分之一周期关系生成。频率超出 Nyquist 区时发生离散采样混叠。
- Mixer 无时钟，输出 RF×LO，允许超过 ±1 的浮点值。不确定信号保持未知；非有限数值输出错误。
- 低通使用 α=1-exp(-2πfc/Fs)，y[n]=y[n-1]+α(x[n]-y[n-1])。fc 为等效连续时间极点，不等同于高归一化频率下精确的数字 -3 dB 截止。CLK 同源时，接收端读取该边沿之前稳定的输入，因此源、滤波、显示之间存在采样级流水延迟。
- 每个仪器固定 512 样本环形缓冲；FFT 每个完整帧更新，Hann 窗已按相干增益校正。B 未连接时是实数频谱；B 已连接时分析 A+jB。FFT 按 `20log10(|X|/窗权重和)` 显示双边 dBFS（参考幅度 1），不等于 dBm。幅值为 1 的实正弦在正、负频率各有约 -6.02 dBFS。
- XY 需要 A、B 两路都连接；纵轴/XY 范围可调。CLK 上存在未知状态、断线或非有限信号时，仪器不会把错误样本伪造为有效数据；时域跳过无效点，FFT 无效帧显示错误。
- 可用原有模拟复位或 RST/CLR 清除数据。本版样本缓冲不持久化，只有元件参数随 .circ 保存。

## 验证目标

混频输出 cos(2π·8000t)×cos(2π·12000t)=0.5cos(2π·4000t)+0.5cos(2π·20000t)，所以 FFT 应出现 ±4 kHz 和 ±20 kHz 四条主谱线，各约 -12.04 dBFS。使用 5 kHz 极点低通后，20 kHz 分量明显削弱。正交源接 XY 应是单位圆采样点。

测试代码位于 `src/test/java/com/cburch/logisim/std/dsp`，涵盖波形、FFT、IIR 和真实电路传播。运行 `./gradlew test --tests 'com.cburch.logisim.std.dsp.*'`。

## 当前边界

独立实数端口、连续时间 MNA、ADC/DAC、表达式函数绘图、任意阶 FIR/IIR、调制解调器和硬件导出仍待实现。本版 DSP 元件不提供 HDL 综合，不会替代现有数字逻辑工具。
