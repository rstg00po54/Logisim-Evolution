# 自研 32 位 CPU — 架构设计笔记 V0.1

> 状态：架构及 Opcode 分配已完成（2026-12-11 更新）。本文件是实现前规范草案，不是经过电路验证的正式 ISA V1.0。第 12 节明确列出为落实已确认架构补充的实现约定；这些约定尚未逐项由作者确认。

## 1. 基本架构

| 项目 | 设计 |
|---|---|
| 数据 / 地址位宽 | 32 bit，按字节寻址 |
| 指令长度 | 固定 32 bit |
| 字节序 | 固定小端 |
| 通用寄存器 | R0～R15，16 个 32 bit 寄存器，全部可读写 |
| 寄存器组 | 双读、单写（2R1W） |
| PC | 完全独立，不占通用寄存器编号 |
| FLAGS | 独立状态寄存器 |
| SP / LR | 暂定 R15 / R14，仍可作为普通寄存器使用 |
| 内存架构 | Load/Store，ALU 不直接操作内存数据 |
| 存储体系 | 冯·诺依曼；指令、数据、内存映射外设共享地址空间及总线 |
| 寻址体系 | 通用寄存器 4 bit、系统寄存器暂定 8 bit、内存与外设 32 bit，彼此独立编码 |
| 执行架构 | 单发射、顺序执行、固定五阶段多周期，非流水线 |
| 特权模式 | 预留用户/内核双模式，第一版仅内核模式，不实现 MMU |

设计原则：优先结构简单、容易调试、汇编语义清晰；以后可升级流水线，不必因此改变 ISA。

## 2. 指令格式

Opcode 固定在 `[7:0]`，8 bit，共 256 个编码。寄存器运算与立即数运算使用独立 Opcode；不要求二级译码。

| 格式 | 31:20 | 19:16 | 15:12 | 11:8 | 7:0 |
|---|---|---|---|---|---|
| R | 保留 12b | RB 4b | RA 4b | RD 4b | OP 8b |
| I | IMM16[15:4] | IMM16[3:0] | RA 4b | RD 4b | OP 8b |
| M | OFFSET16[15:4] | OFFSET16[3:0] | BASE 4b | REG 4b | OP 8b |
| J | OFFSET24[23:12] | OFFSET24[11:8] | OFFSET24[7:4] | OFFSET24[3:0] | OP 8b |
| S | 保留 12b | SYS[7:4] | SYS[3:0] | REG 4b | OP 8b |

- R 型：寄存器运算，例如 `ADD R1, R2, R3`。
- I 型：立即数运算，例如 `ADDI R1, R2, 100`；IMM16 = 指令[31:16]。
- M 型：访存，例如 `LDW R1, [R2 + 4]`；OFFSET16 = 指令[31:16]。
- J 型：相对跳转；OFFSET24 = 指令[31:8]。
- S 型：系统寄存器访问；SYS = 指令[19:12]。

保留位必须为零，否则触发非法指令异常。汇编器必须将保留位置零。专用指令未用字段及合法编码掩码见第 4 节。

## 3. Opcode 分区（已确认）

| 范围 | 功能 | 数量 |
|---|---|---:|
| 00–0F | 数据传送 | 16 |
| 10–2F | 算术运算 | 32 |
| 30–3F | 逻辑运算 | 16 |
| 40–4F | 移位运算 | 16 |
| 50–5F | 比较 | 16 |
| 60–7F | 内存访问 | 32 |
| 80–9F | 跳转与函数调用 | 32 |
| A0–AF | 乘除法（第一版预留） | 16 |
| B0–CF | 保留扩展 | 32 |
| D0–DF | 系统寄存器 | 16 |
| E0–EF | 系统控制 | 16 |
| F0–FF | 保留扩展 | 16 |

具体编号见第 4 节。未定义或未实现的指令触发非法指令异常。00 专门用于 NOP。

## 4. 完整 Opcode 清单（第一版目标）

共 60 条第一版目标指令、13 条预留但尚未实现指令，另外 183 个未分配 Opcode。这里的“实现”是设计目标，不代表电路已经完成。JZ/JNZ 不占独立编码，可作为 JE/JNE 的汇编别名（补充约定）。

### 4.1 合法编码掩码

除 OP 本身必须匹配外，合法指令必须满足 `(IR & reserved_mask) == 0`。下表在五种基本格式上增加若干限制型子格式，不引入新的位域位置。

| 格式 | 有效字段 | 必须为零的位 | reserved_mask |
|---|---|---|---|
| O | 仅 OP | 31:8 | 0xFFFFFF00 |
| U | RD[11:8], RA[15:12], OP | 31:16 | 0xFFFF0000 |
| L | RD[11:8], IMM16[31:16], OP | 15:12 | 0x0000F000 |
| R | RD, RA, RB[19:16], OP | 31:20 | 0xFFF00000 |
| I | RD, RA, IMM16, OP | 无 | 0x00000000 |
| M | REG[11:8], BASE[15:12], OFFSET16, OP | 无 | 0x00000000 |
| J | OFFSET24[31:8], OP | 无 | 0x00000000 |
| S | REG, SYS[19:12], OP | 31:20 | 0xFFF00000 |
| Q | RD, RA, SHAMT[20:16], OP | 31:21 | 0xFFE00000 |
| C | RA, RB, OP | 31:20、11:8 | 0xFFF00F00 |
| K | RA, IMM16, OP | 11:8 | 0x00000F00 |
| P | RA, OP | 31:16、11:8 | 0xFFFF0F00 |

A=旧 RA 值，B=旧 RB 值；所有整数结果及地址运算按 32 位截断。C_old 为指令执行前的进位标志。表中标志列“—”表示不改变 FLAGS；S 型 MSR 显式写 FLAGS 和 IRET 恢复例外。

### 4.2 指令表

| Opcode | 汇编 | 格式 | FLAGS | 语义 | 状态 |
|---|---|---|---|---|---|
| 0x00 | `NOP` | O | — | 空操作 | 实现 |
| 0x01 | `MOV RD, RA` | U | — | RD=A | 实现 |
| 0x02 | `MOVL RD, imm16` | L | — | RD=zeroext(imm16) | 实现 |
| 0x03 | `MOVH RD, imm16` | L | — | RD=(旧 RD & 0xFFFF) OR (imm16 << 16) | 实现 |
| 0x10 | `ADD RD, RA, RB` | R | ZNCV | RD=A+B | 实现 |
| 0x11 | `ADDI RD, RA, imm16` | I | ZNCV | RD=A+signext(imm16) | 实现 |
| 0x12 | `SUB RD, RA, RB` | R | ZNCV | RD=A-B | 实现 |
| 0x13 | `SUBI RD, RA, imm16` | I | ZNCV | RD=A-signext(imm16) | 实现 |
| 0x14 | `ADDC RD, RA, RB` | R | ZNCV | RD=A+B+C_old | 实现 |
| 0x15 | `ADDCI RD, RA, imm16` | I | ZNCV | RD=A+signext(imm16)+C_old | 实现 |
| 0x16 | `SUBC RD, RA, RB` | R | ZNCV | RD=A-B-(1-C_old) | 实现 |
| 0x17 | `SUBCI RD, RA, imm16` | I | ZNCV | RD=A-signext(imm16)-(1-C_old) | 实现 |
| 0x18 | `NEG RD, RA` | U | ZNCV | RD=0-A | 实现 |
| 0x30 | `AND RD, RA, RB` | R | ZN | RD=A AND B | 实现 |
| 0x31 | `ANDI RD, RA, imm16` | I | ZN | RD=A AND zeroext(imm16) | 实现 |
| 0x32 | `OR RD, RA, RB` | R | ZN | RD=A OR B | 实现 |
| 0x33 | `ORI RD, RA, imm16` | I | ZN | RD=A OR zeroext(imm16) | 实现 |
| 0x34 | `XOR RD, RA, RB` | R | ZN | RD=A XOR B | 实现 |
| 0x35 | `XORI RD, RA, imm16` | I | ZN | RD=A XOR zeroext(imm16) | 实现 |
| 0x36 | `NOT RD, RA` | U | ZN | RD=按位取反 A | 实现 |
| 0x40 | `SHL RD, RA, RB` | R | ZNC | 逻辑左移 A，数量=B[4:0] | 实现 |
| 0x41 | `SHLI RD, RA, shamt` | Q | ZNC | 逻辑左移 A，数量=shamt | 实现 |
| 0x42 | `SHR RD, RA, RB` | R | ZNC | 逻辑右移 A，数量=B[4:0] | 实现 |
| 0x43 | `SHRI RD, RA, shamt` | Q | ZNC | 逻辑右移 A，数量=shamt | 实现 |
| 0x44 | `SAR RD, RA, RB` | R | ZNC | 算术右移 A，数量=B[4:0] | 实现 |
| 0x45 | `SARI RD, RA, shamt` | Q | ZNC | 算术右移 A，数量=shamt | 实现 |
| 0x46 | `ROL RD, RA, RB` | R | 待定 | 循环左移 A，数量=B[4:0] | 预留 |
| 0x47 | `ROLI RD, RA, shamt` | Q | 待定 | 循环左移 A，数量=shamt | 预留 |
| 0x48 | `ROR RD, RA, RB` | R | 待定 | 循环右移 A，数量=B[4:0] | 预留 |
| 0x49 | `RORI RD, RA, shamt` | Q | 待定 | 循环右移 A，数量=shamt | 预留 |
| 0x50 | `CMP RA, RB` | C | ZNCV | A-B，仅更新标志 | 实现 |
| 0x51 | `CMPI RA, imm16` | K | ZNCV | A-signext(imm16)，仅更新标志 | 实现 |
| 0x52 | `TEST RA, RB` | C | ZN | A AND B，仅更新标志 | 实现 |
| 0x53 | `TESTI RA, imm16` | K | ZN | A AND zeroext(imm16)，仅更新标志 | 实现 |
| 0x60 | `LDW RD, [RA+off16]` | M | — | 读32位 | 实现 |
| 0x61 | `LDH RD, [RA+off16]` | M | — | 读16位并符号扩展 | 实现 |
| 0x62 | `LDB RD, [RA+off16]` | M | — | 读8位并符号扩展 | 实现 |
| 0x63 | `LDHU RD, [RA+off16]` | M | — | 读16位并零扩展 | 实现 |
| 0x64 | `LDBU RD, [RA+off16]` | M | — | 读8位并零扩展 | 实现 |
| 0x70 | `STW REG, [RA+off16]` | M | — | 写低32位 | 实现 |
| 0x71 | `STH REG, [RA+off16]` | M | — | 写低16位 | 实现 |
| 0x72 | `STB REG, [RA+off16]` | M | — | 写低8位 | 实现 |
| 0x80 | `JMP target` | J | — | 条件：恒真；成立时 PC=相对目标 | 实现 |
| 0x81 | `JMPR RA` | P | — | PC=A | 实现 |
| 0x82 | `JE target` | J | — | 条件：Z=1；成立时 PC=相对目标 | 实现 |
| 0x83 | `JNE target` | J | — | 条件：Z=0；成立时 PC=相对目标 | 实现 |
| 0x84 | `JLT target` | J | — | 条件：N≠V；成立时 PC=相对目标 | 实现 |
| 0x85 | `JGE target` | J | — | 条件：N=V；成立时 PC=相对目标 | 实现 |
| 0x86 | `JGT target` | J | — | 条件：Z=0 且 N=V；成立时 PC=相对目标 | 实现 |
| 0x87 | `JLE target` | J | — | 条件：Z=1 或 N≠V；成立时 PC=相对目标 | 实现 |
| 0x88 | `JLTU target` | J | — | 条件：C=0；成立时 PC=相对目标 | 实现 |
| 0x89 | `JGEU target` | J | — | 条件：C=1；成立时 PC=相对目标 | 实现 |
| 0x8A | `JGTU target` | J | — | 条件：C=1 且 Z=0；成立时 PC=相对目标 | 实现 |
| 0x8B | `JLEU target` | J | — | 条件：C=0 或 Z=1；成立时 PC=相对目标 | 实现 |
| 0x8C | `JC target` | J | — | 条件：C=1；成立时 PC=相对目标 | 实现 |
| 0x8D | `JNC target` | J | — | 条件：C=0；成立时 PC=相对目标 | 实现 |
| 0x90 | `CALL target` | J | — | LR=PC+4；PC=相对目标 | 实现 |
| 0x91 | `CALLR RA` | P | — | LR=PC+4；PC=A（旧值） | 实现 |
| 0x92 | `RET` | O | — | PC=LR | 实现 |
| 0xA0 | `MUL RD, RA, RB` | R | 待定 | 乘积低32位 | 预留 |
| 0xA1 | `MULH RD, RA, RB` | R | 待定 | 有符号乘积高32位 | 预留 |
| 0xA2 | `MULHU RD, RA, RB` | R | 待定 | 无符号乘积高32位 | 预留 |
| 0xA3 | `MULHSU RD, RA, RB` | R | 待定 | 有符号A乘无符号B的高32位 | 预留 |
| 0xA4 | `DIV RD, RA, RB` | R | 待定 | 有符号除法 | 预留 |
| 0xA5 | `DIVU RD, RA, RB` | R | 待定 | 无符号除法 | 预留 |
| 0xA6 | `REM RD, RA, RB` | R | 待定 | 有符号取余 | 预留 |
| 0xA7 | `REMU RD, RA, RB` | R | 待定 | 无符号取余 | 预留 |
| 0xD0 | `MRS RD, SYS` | S | — | RD=SYS | 实现 |
| 0xD1 | `MSR SYS, REG` | S | 显式写 FLAGS 时更新 | SYS=REG | 实现 |
| 0xE0 | `HALT` | O | — | 停止，等待 RESET | 实现 |
| 0xE1 | `IRET` | O | 恢复 | PC=EPC；恢复 FLAGS、STATUS | 实现 |
| 0xE2 | `SYSCALL` | O | — | 主动触发同步异常 | 实现 |
| 0xE3 | `WFI` | O | 待定 | 等待中断（未来） | 预留 |

### 4.3 机器码示例

| 汇编 | 机器码（32 位字） |
|---|---|
| NOP | 00000000 |
| MOV R1, R2 | 00002101 |
| MOVL R3, 0x5678 | 56780302 |
| MOVH R3, 0x1234 | 12340303 |
| ADD R1, R2, R3 | 00032110 |
| ADDI R1, R2, -1 | FFFF2111 |
| STW R1, [R2+8] | 00082170 |

小端存储示例：ADD R1,R2,R3 的四字节为 10 21 03 00（从低地址到高地址）。

## 5. 立即数与数据通路

| IMM_MODE | 生成方式 |
|---|---|
| 00 | IMM16 零扩展至 32 bit |
| 01 | IMM16 符号扩展至 32 bit |
| 10 | IMM16 左移 16 位 |
| 11 | OFFSET24 符号扩展后左移 2 位 |

ADDI、SUBI、ADDCI、SUBCI、CMPI、访存偏移用符号扩展；ANDI、ORI、XORI、TESTI、MOVL 及立即数移位用零扩展；相对跳转/CALL 用模式 11。

完整 32 位常量使用两条指令：

```asm
MOVL R1, 0x5678   ; R1 = 0x00005678
MOVH R1, 0x1234   ; R1 = 0x12345678，保留低 16 位
```

汇编器可把 `MOV R1, 0x12345678` 展开为上述两条指令。MOVH 的低半字保留由数据通路完成，IMM_GEN 只生成高半字。STORE 的 REG 字段作为数据源，MOVH 需要读取目的寄存器原值；读地址选择器须支持这些情况。

## 6. FLAGS 与条件跳转

FLAGS 暂定 32 bit，低四位：bit0=Z、bit1=N、bit2=C、bit3=V；其余保留。

- Z：结果为零；N：结果最高位为 1。
- C：加法进位；减法时 1 表示无借位。
- V：有符号运算溢出。
- CMP/CMPI 执行减法并更新 FLAGS，不写通用寄存器。
- ADD、SUB、ADDC、SUBC、NEG 及立即数变体更新 Z/N/C/V；CMP 同减法。逻辑运算及 TEST 更新 Z/N，保持 C/V；移位更新 Z/N/C，保持 V。移位数量取低 5 位，立即数移位的其他位必须为零。C 保存最后移出的 bit，移位量为零时保持 C，仍更新 Z/N。MOV、访存、跳转不更新 FLAGS。

| 条件 | 判定 |
|---|---|
| JE / JNE | Z=1 / Z=0 |
| JLT / JGE | N≠V / N=V |
| JLE / JGT | Z=1 或 N≠V / Z=0 且 N=V |
| JLTU / JGEU | C=0 / C=1 |
| JLEU / JGTU | C=0 或 Z=1 / C=1 且 Z=0 |
| JC / JNC | C=1 / C=0 |

## 7. PC、跳转与函数调用

普通指令完成后 PC ← PC+4。JMP 使用当前指令地址作为基准：PC ← PC + sign_extend(OFFSET24)×4。可达范围为 -32 MiB 至 +32 MiB-4。JMPR 直接从寄存器取得 32 位目标地址。所有实际取指地址必须 4 字节对齐。

CALL 将 PC+4 写入 LR（暂定 R14），同时更新 PC；RET 从 LR 恢复 PC。嵌套函数由软件保存/恢复 LR，例如：

```asm
func:
    SUBI SP, SP, 4
    STW  LR, [SP]
    CALL func2
    LDW  LR, [SP]
    ADDI SP, SP, 4
    RET
```

CALL 为相对跳转；CALLR 读取 RA 作为目标，也将 PC+4 写入 LR。

## 8. 内存与总线

基址 + 有符号 16 位字节偏移：ADDR = BASE + sign_extend(OFFSET16)。强制自然对齐：字节任意地址、半字 2 字节对齐、字及指令 4 字节对齐。违规触发地址未对齐异常，不发出错误的读写操作。

### 地址映射（已确认）

| 起始 | 结束 | 用途 |
|---|---|---|
| 00000000 | 0000FFFF | BootROM（64 KiB 窗口） |
| 00010000 | 0FFFFFFF | 保留 |
| 10000000 | 7FFFFFFF | RAM 窗口 |
| 80000000 | 8FFFFFFF | MMIO 外设 |
| 90000000 | FFFFFFFF | 保留 |

地址窗口不等于物理存储器容量。

### 自定义同步总线

| 信号 | 宽度 | CPU 方向 | 用途 |
|---|---:|---|---|
| ADDR | 32 | 输出 | 字节地址 |
| WDATA | 32 | 输出 | 写数据 |
| RDATA | 32 | 输入 | 读数据 |
| WSTRB | 4 | 输出 | 字节写使能 |
| REQ | 1 | 输出 | 访问请求 |
| WE | 1 | 输出 | 读写选择（暂按 1=写） |
| READY | 1 | 输入 | 完成响应 |
| ERR | 1 | 输入 | 访问异常 |

单次仅一个未完成请求；等待期间保持地址、数据和控制稳定，不做突发或并发事务。IF/MEM 等待 READY。读数据字节选取、MMIO 读取宽度、ERR 与 READY 的关系、请求完成及复位取消的精确协议待定义。

## 9. 多周期执行

固定五阶段（非流水线）：

```
IF -> ID -> EX -> MEM -> WB -> IF
```

| 阶段 | 功能 |
|---|---|
| IF | PC 取指，等待总线响应，锁存 IR |
| ID | 译码、读寄存器、生成立即数 |
| EX | ALU 运算、地址或跳转目标计算 |
| MEM | LOAD/STORE 总线访问；其他指令空过 |
| WB | 写回、PC 更新、指令完成与中断检查 |

正常指令最少五个时钟周期；IF/MEM 可等待。精确异常允许提前终止，不得提交故障指令的寄存器写回。具体内部锁存器及异常状态转换尚待硬件设计。

## 10. 系统寄存器、中断与异常

| 名称 | 位宽 | 功能 |
|---|---:|---|
| FLAGS | 32 | 运算状态 |
| EPC | 32 | 异常/中断返回地址 |
| EFLAGS | 32 | 保存的 FLAGS |
| IVEC | 32 | 统一中断/异常入口 |
| STATUS | 32 | 中断使能、特权模式等 |
| CAUSE | 32 | 中断/异常原因 |

PC 单独维护，不映射为系统寄存器。MRS/MSR 使用独立的系统寄存器寻址空间。已确认的编号如下：

| SYS | 名称 |
|---|---|
| 00 | STATUS |
| 01 | FLAGS |
| 02 | EPC |
| 03 | EFLAGS |
| 04 | IVEC |
| 05 | CAUSE |
| 06 | ESTATUS |
| 07–FF | 保留 |

ESTATUS 保存进入异常前的 STATUS，32 位。访问权限和位定义的补充约定见第 12 节。

中断采用单 IRQ 输入、上升沿触发，IRQ_PENDING 挂起锁存。IE 关闭时也能记录请求；指令完成时检查挂起与 IE，响应时清除挂起；若同一周期出现新边沿则优先保留。高电平持续不重复触发。异步 IRQ 须同步，过短脉冲可能漏检，单挂起位不能累计事件次数。

所有中断与异常使用 IVEC 入口。外部中断保存下一条应执行的 PC（若当前指令跳转，则是实际跳转目标），同步异常保存故障指令地址的规则待正式确定。保存 FLAGS 与进入前的中断使能/模式，关闭中断，更新 CAUSE、PC；IRET 恢复保存状态。第一版不支持中断嵌套，系统寄存器须留出旧 IE 等状态的保存位置（确切位定义待定）。软件负责保存通用寄存器。同步异常在异常处理程序内部再次发生时的处理策略尚未确定。

## 11. 复位

高电平有效同步复位；PC=00000000，FLAGS/EPC/EFLAGS/IVEC/CAUSE=0，STATUS 为内核模式且中断关闭，ESTATUS=0，清除 IRQ_PENDING 和内部执行状态。R0～R15 不强制清零，由启动程序初始化。复位取消内部尚未完成的指令，已完成的外部写入不撤销；未完成总线请求的取消行为须与总线协议一致。

## 12. 实现前补充约定（本轮拟定，尚待电路验证）

这些细节是为避免硬件和汇编器各自解释而给出的建议，不改变已确认的 Opcode、基本格式和五阶段架构。

### 12.1 运算与控制字

- 加法使用足够宽的中间结果，C 为无符号进位；减法含 SUBC 用 C=1 表示无借位。V 根据精确有符号结果是否超出 [-2^31, 2^31-1] 判定，必须包含进位/借位输入。NEG 等价于 0-A。Z/N 根据截断后的 32 位结果判断。
- FLAGS 更新采用 4 位写掩码（Z/N/C/V），不是仅一个总写使能，避免逻辑和移位误改保留标志。
- 两个读地址选择：A 可选 RA、REG/RD、固定 R14；B 可选 RB、REG/RD。写地址可选 RD、固定 R14。MSR 从 REG 读取；MOVH 读取旧 RD；STORE 从 BASE 与 REG 分别读取地址基数和写入数据。CALLR 即使 RA=R14 也使用旧 LR 作为目标。
- **CPU Decoder V1.0 物理接口冻结（字段编码值仍待数据通路验证）**：输入为 CTRL[31:0]，Opcode 为 [7:0]。控制输出固定为 18 个字段、合计 44 位：ALU_OP:5、RF_A_ADDR_SEL:2、RF_B_ADDR_SEL:2、ALU_A_SEL:2、ALU_B_SEL:2、IMM_MODE:2、REG_WE:1、REG_DST:1、WB_SEL:3、FLAGS_MASK:4、MEM_CMD:2、MEM_SIZE:2、LOAD_UNSIGNED:1、BRANCH_COND:4、PC_SEL:2、SYS_CMD:3、SPECIAL:3、VALID:1。ALU_OP 使用 5 位以预留扩展空间；各选择器的具体数值编码在对应数据通路确定后填写，不因新增指令改变端口宽度。
- 指令原始字段输出固定为 IR_31_16:16（CTRL[31:16]）、IR_19_16:4（CTRL[19:16]）、IR_15_12:4（CTRL[15:12]）、IR_11_8:4（CTRL[11:8]）。这些是原始位段，允许重叠且不随指令格式改变含义；语义字段（IMM16、OFFSET16、BASE、REG、SHAMT、SYS 等）只在上方格式预览中解释。
- 物理引脚顺序固定：ALU_OP、REG_WE、四个原始指令位段、其余 16 个控制字段。为减少现有电路返工，旧 ALU/WE/IMM/RB/RA/WA 六个输出槽位保持原坐标；ALU 改为 5 位，WE 更名 REG_WE，四个原始位段更名，新增控制端口追加在右侧。旧 32 位 CPU 译码器实例自动迁移列定义并保留旧表格中的 ALU/WE 数据。
- RESERVED_MASK 作为译码器内部的指令格式/保留位检查元数据，不占独立外部引脚；VALID 对已定义且非保留的指令输出 1，对未定义或明确保留的 Opcode 输出 0。新增控制字段的初始表值为 0，随后按指令逐项填写。CTRL 指令位域保持固定提取，不需要每个 Opcode 一套位域定义。
- 现有 ALU 需支持 ADDC/SUBC、移位移出位、MOVH 合并（可用独立简单组合逻辑）。通用寄存器组需从当前原型扩为 16×32，保持 2R1W。
- 固定五阶段可锁存 IR、操作数 A/B、IMM、EX_RESULT、MEM_DATA、候选 next_PC 与候选 FLAGS。PC 在正常 WB 才提交更新；跳转目标必须先检查对齐。EX 可通过一个 ALU 计算目标，PC+4 可用专用加法器，避免 CALL 同时要求两次 ALU 运算。
- HALT 正常完成后停止取指，只允许 RESET 退出；WFI 暂未实现。

### 12.2 总线及子字访问

建议 ADDR 保留真实字节地址，32 位数据线按对齐字地址组织（lane 0 对应最低地址）。为避免新增读宽度引脚，建议 WSTRB 在读和写事务均表示有效字节 lane（名字保持原样，读时也有效）；IF 使用 1111。若外设控制器坚持 WSTRB 仅写有效，应改用独立读 lane 信号，而不是让字节读触发不应发生的 MMIO 副作用。

- byte mask = 1 << ADDR[1:0]；halfword mask = 3 << ADDR[1:0]；word mask = 15。写数据按地址低两位左移 8×lane，读数据右移同样位数后截取并扩展。对齐检查通过后才允许发 REQ。
- REQ=1 且 READY=1 的上升沿完成一次请求；ERR 仅在该完成沿有效，ERR=1 表示失败。成功写入仅在完成沿提交一次，等待期间不得重复写入；失败事务不应产生写副作用。未映射区域或不支持的 MMIO 宽度由从设备返回 ERR。
- 等待期间 ADDR/WDATA/WSTRB/WE 保持稳定；完成后 REQ 撤销。RESET 同步取消未完成请求，CPU 与从设备共享取消规则；已完成写入不可撤销。

### 12.3 系统状态及异常

建议 STATUS bit0=IE；bit1=MODE（0 内核、1 用户，第一版只允许 0）；其余位保留为零。FLAGS/EFLAGS 仅低四位有效。ESTATUS 与 STATUS 同布局。保留位读取零，MSR 写入时屏蔽保留位；第一版尝试设置用户模式触发非法指令异常。CAUSE 建议只读；未定义 SYS 编号或非法写入触发非法指令异常。EPC/IVEC 写入地址须自然对齐，否则地址未对齐异常。

| CAUSE 建议编码 | 原因 |
|---|---|
| 0x00000000 | 复位 / 无记录 |
| 0x00000001 | 非法或未实现指令 |
| 0x00000002 | 指令地址未对齐 |
| 0x00000003 | 数据地址未对齐 |
| 0x00000004 | 取指总线错误 |
| 0x00000005 | 读数据总线错误 |
| 0x00000006 | 写数据总线错误 |
| 0x00000007 | SYSCALL |
| 0x80000000 | 外部 IRQ |

- 通过内部 TRAP_ACTIVE 锁存禁止嵌套；同步异常优先于外部 IRQ。普通故障在提交前进入统一入口，EPC 保存故障指令 PC，SYSCALL 保存 PC+4；IRQ 保存已完成指令的实际 next_PC（含跳转）。IRQ 保存提交后的 FLAGS/STATUS。
- 进入异常原子保存 EPC/EFLAGS/ESTATUS，写 CAUSE，关闭 IE，进入内核模式，PC=IVEC。同步异常不受 IE 屏蔽。IRQ 只在正常指令提交边界受理，挂起请求仅在实际受理 IRQ 时清除。
- IRET 只允许 TRAP_ACTIVE=1 时执行，原子恢复 PC、FLAGS、STATUS 并清除 TRAP_ACTIVE。若恢复 IE 后有挂起请求，可在该提交边界立即受理，保存恢复后的上下文。处理程序内部再发生同步异常时建议进入故障停止态，仅 RESET 退出，防止覆盖唯一的异常现场。
- IRQ 采用同步后的上升沿置位，置位优先于清除；异步输入脉冲需满足同步采样条件。RESET 清零挂起及同步链；若复位结束后 IRQ 已高，允许同步链检测到一次上升沿。

## 13. 检查结果与实施顺序

本次用脚本检查 Opcode 重复、助记符重复、编码范围与保留掩码低八位；全部通过。60 条目标指令均可在双读单写寄存器组上表达，每条最多写一个 GPR；CALL/CALLR 同时更新独立 PC，不需要增加 GPR 写端口。共享总线在 IF/MEM 分阶段访问，不需要指令/数据同时请求。

仍未验证：ALU_OP 与各选择器的具体枚举值、实际 ALU 进位行为、Logisim 状态机、总线时序、精确异常和硬件资源/频率；乘除法、循环移位和 WFI 暂不实现。V1.0 的物理端口名称、顺序和位宽已冻结，具体字段编码值仍需随数据通路逐项验证。

### 13.1 实现优先级（P0 → P6）

[指令集速查表 PDF（含优先级）](CPU-ISA-Reference-v0.1.pdf)

| 优先级 | 新增 | 累计目标 | 目标 | 指令 |
|---|---:|---:|---|---|
| P0 | 6 | 6 | 跑通取指、译码、ALU、写回 | NOP, MOV, MOVL, MOVH, ADD, ADDI |
| P1 | 7 | 13 | 循环、条件跳转、字访存 | SUB, CMP, LDW, STW, JMP, JE, JNE |
| P2 | 5 | 18 | 系统寄存器、中断、异常、停止 | MRS, MSR, HALT, IRET, SYSCALL |
| P3 | 22 | 40 | 补齐整数运算、逻辑、移位、比较 | SUBI, ADDC, ADDCI, SUBC, SUBCI, NEG, AND, ANDI, OR, ORI, XOR, XORI, NOT, SHL, SHLI, SHR, SHRI, SAR, SARI, CMPI, TEST, TESTI |
| P4 | 14 | 54 | 条件跳转、间接跳转与函数调用 | JMPR, JLT, JGE, JGT, JLE, JLTU, JGEU, JGTU, JLEU, JC, JNC, CALL, CALLR, RET |
| P5 | 6 | 60 | 补齐字节与半字访存 | LDH, LDB, LDHU, LDBU, STH, STB |
| P6 | 13 | 不计入第一版 | 预留扩展 | ROL, ROLI, ROR, RORI, MUL, MULH, MULHU, MULHSU, DIV, DIVU, REM, REMU, WFI |

P0：构建寄存器组、PC/IR、ALU、立即数生成器、五阶段状态机，验证逐条取指及正确写回。P1：接入共享总线，验证字读写、循环计数、条件真假分支及 PC 对齐。P2：优先研究外部 IRQ 与精确异常，检查挂起、屏蔽、EPC/EFLAGS/ESTATUS 保存及 IRET 恢复；使用现有 STW/LDW 由软件保存 GPR（不依赖 CALL/RET 或子字访存）。P3：验证算术进位、借位、溢出、移位及比较。P4：验证条件跳转、有符号/无符号条件与嵌套函数 LR 保存。P5：验证字节 lane、符号扩展及未对齐异常。P6 保留，执行仍触发非法指令异常。

优先级仅表示实现顺序，不修改任何 Opcode、指令语义或格式。第一版功能跑通前不追求流水线；各阶段配套机器码测试。

本文件仍为独立 Markdown，未来可由 Logisim 工程内 README 功能管理。本次同步更新 CPU Decoder V1.0 的 Logisim 元件接口、旧实例迁移逻辑和对应单元测试；电路连线需在本次接口升级后按新增引脚接入。
