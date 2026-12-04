# Pipelined Processor Simulator

A Java simulation of a fictional 32-bit Von Neumann processor with a five-stage pipeline.
Project for the Computer System Architecture course at the German University in Cairo, Spring 2022.

The pipeline diagram of a five-instruction program with a jump (`java -cp out Hello --diagram programs/jump.txt`). The two instructions after the `JMP` are fetched and flushed:

```
Pipeline diagram (one row per fetched instruction, x = flushed in that cycle)

  Cycle          1   2   3   4   5   6   7   8   9   10  11  12  13  14  15
  [0] MOVI R1 1  IF  ID  ID  EX  EX  MEM WB
  [1] JMP 4              IF  ID  ID  EX  EX  MEM WB
  [2] MOVI R2 2                  IF  ID  IDx
  [3] MOVI R3 3                          IFx
  [4] MOVI R4 4                                  IF  ID  ID  EX  EX  MEM WB
```

## Architecture

![Datapath: PC, register file, IF, ID, EX, MEM and WB stages, shared main memory, assembler, forwarding and the flush path of taken jumps](docs/architecture.drawio.svg)

- 2048-word main memory, 32 bits per word, word addressable
- Addresses 0 to 1023 hold the instructions, addresses 1024 to 2047 hold the data
- 31 general-purpose registers `R1` to `R31`, a zero register `R0` and a program counter `PC`
- `R0` is hard-wired to zero. A write to it is ignored.
- Five stages: fetch (IF), decode (ID), execute (EX), memory (MEM), write back (WB)
- An assembler that turns text assembly into 32-bit machine words

The code is four classes in `src/`:

- `Hello` is the assembler and the entry point. It reads the program, encodes it and stores it in memory.
- `Main` is the processor: memory, registers, the five stages and the pipeline loop.
- `Instruction` holds one instruction while it moves through the pipeline.
- `ChartRow` is one row of the pipeline diagram.

## Instruction set

Every instruction is 32 bits. There are three formats:

```
R-format   OPCODE(4) R1(5) R2(5) R3(5) SHAMT(13)
I-format   OPCODE(4) R1(5) R2(5) IMMEDIATE(18)
J-format   OPCODE(4) ADDRESS(28)
```

| Opcode | Mnemonic | Format | Syntax | Operation |
|---|---|---|---|---|
| 0 | `ADD` | R | `ADD R1 R2 R3` | `R1 = R2 + R3` |
| 1 | `SUB` | R | `SUB R1 R2 R3` | `R1 = R2 - R3` |
| 2 | `MUL` | R | `MUL R1 R2 R3` | `R1 = R2 * R3` |
| 3 | `MOVI` | I | `MOVI R1 IMM` | `R1 = IMM` |
| 4 | `JEQ` | I | `JEQ R1 R2 IMM` | `if (R1 == R2) PC = PC + 1 + IMM` |
| 5 | `AND` | R | `AND R1 R2 R3` | `R1 = R2 & R3` |
| 6 | `XORI` | I | `XORI R1 R2 IMM` | `R1 = R2 ^ IMM` |
| 7 | `JMP` | J | `JMP ADDRESS` | `PC = PC[31:28] \|\| ADDRESS` |
| 8 | `LSL` | R | `LSL R1 R2 SHAMT` | `R1 = R2 << SHAMT` |
| 9 | `LSR` | R | `LSR R1 R2 SHAMT` | `R1 = R2 >>> SHAMT` |
| 10 | `MOVR` | I | `MOVR R1 R2 IMM` | `R1 = MEM[R2 + IMM]` |
| 11 | `MOVM` | I | `MOVM R1 R2 IMM` | `MEM[R2 + IMM] = R1` |

Notes:

- The immediate is an 18-bit two's complement number, from -131072 to 131071. It is sign-extended for every I-format instruction, `XORI` included.
- In `JEQ`, `PC` is the address of the `JEQ` itself. `JEQ R1 R2 0` goes to the next instruction either way.
- `JMP` keeps the top 4 bits of the address of the next instruction and replaces the low 28 bits.
- `LSR` is a logical shift. A shift amount of 32 or more gives 0.
- `MOVI` leaves the R2 field at 0. `LSL` and `LSR` leave the R3 field at 0.
- `MOVR` can read any address from 0 to 2047. `MOVM` can only write to the data segment, 1024 to 2047. Any other address stops the run with an error.

## Assembly files

One instruction per line. Operands are separated by spaces or commas. Mnemonics and register names are not case sensitive. Immediates, shift amounts and addresses are decimal. Blank lines are skipped. A comment starts with `#`, `;` or `//`. There are no labels: `JEQ` takes a relative offset and `JMP` takes an absolute address.

If a line is not valid, the assembler prints the file name, the line number, the reason and the source line. It checks the whole file and reports every bad line. Nothing is run. The exit status is 1.

```
$ java -cp out Hello broken.txt
Assembly failed, nothing was run:
  broken.txt:2: unknown instruction "MOVE" (known: ADD, SUB, MUL, MOVI, JEQ, AND, XORI, JMP, LSL, LSR, MOVR, MOVM)
      MOVE R2 R1
  broken.txt:3: ADD takes 3 operands, found 2
      ADD R3 R1
  broken.txt:4: register number 40 is out of range 0..31
      JEQ R1 R40 2
```

## Pipeline timing

- An instruction is fetched every 2 clock cycles, starting in cycle 1.
- An instruction stays 2 cycles in ID, 2 cycles in EX, 1 cycle in MEM and 1 cycle in WB.
- IF and MEM use the same memory, so they never run in the same cycle. IF runs in odd cycles, MEM in even cycles.
- At most 4 instructions are in the pipeline in one cycle.
- A program of `n` instructions without taken jumps needs `7 + (n - 1) * 2` cycles.

```
          IF   ID   EX   MEM  WB
Cycle 1   I1
Cycle 2        I1
Cycle 3   I2   I1
Cycle 4        I2   I1
Cycle 5   I3   I2   I1
Cycle 6        I3   I2   I1
Cycle 7   I4   I3   I2        I1
Cycle 8        I4   I3   I2
Cycle 9   I5   I4   I3        I2
```

What each stage does:

- IF reads the word at `PC` and increments `PC`.
- ID splits the word into its fields in the first cycle and reads the register operands in the second cycle.
- EX computes the result in its second cycle. It also decides `JEQ` and `JMP` there.
- MEM loads for `MOVR` and stores for `MOVM`.
- WB writes the result to `R1` for every instruction except `JEQ`, `JMP` and `MOVM`.

The run ends when `PC` is past the last instruction of the program and the pipeline is empty.

### Data hazards

The cycle formula leaves no room for stalls, so operands are forwarded. In the second EX cycle the instruction reads its register operands again, after the write back of that cycle. The previous instruction is in WB in exactly that cycle, so every older result is visible. The trace marks this with `(forwarded: R3)` on the EX line and with a `>> FORWARD` event.

### Control hazards

The project description does not say how to handle them. This implementation does the following:

- `JEQ` and `JMP` are resolved in the second EX cycle, 4 cycles after their fetch.
- By then one younger instruction is in ID and another one is being fetched from the old `PC`. Both are flushed. They never reach EX, so they change no register and no memory word.
- The target is fetched 2 cycles later. A taken jump therefore costs 4 extra cycles.
- A `JEQ` that is not taken costs nothing.

## Run

```bash
javac -d out src/*.java
java -cp out Hello
```

The program is read from `test.txt` in the working directory:

```
MOVI R2 2
MOVI R3 4
ADD R1 R2 R3
```

Pass a path to run another program:

```bash
java -cp out Hello programs/loop.txt
```

Sample programs in `programs/`:

| File | What it shows | Cycles |
|---|---|---|
| `arithmetic.txt` | `ADD`, `SUB`, `MUL`, `AND`, `XORI`, negative immediates, the zero register | 25 |
| `shifts.txt` | `LSL` and `LSR`, also on negative values | 23 |
| `memory.txt` | `MOVM` and `MOVR`, a load used by the next instruction | 21 |
| `jump.txt` | a forward `JMP` and the two flushed instructions | 15 |
| `loop.txt` | a loop with `JEQ` and `JMP` that sums 5 down to 1 | 79 |

## Output

There are three output modes:

| Command | What it prints |
|---|---|
| `java -cp out Hello [program]` | the assembled program, the trace of every clock cycle, the final state |
| `java -cp out Hello --diagram [program]` | the assembled program, the pipeline diagram of the whole run, the final state |
| `java -cp out Hello --quiet [program]` | the final state only |

`--help` prints the options. An unknown option stops with exit status 2.

### Trace

Every cycle starts with one overview line: the address of the instruction in each stage. An `x` after the address means the instruction was flushed in that cycle. `grep '^Cycle'` on the output gives the overview of the whole run.

Then there is one line per stage with the inputs and outputs of the stage. `(1/2)` and `(2/2)` are the first and second cycle of a two-cycle stage. `[2]` is the memory address of the instruction.

Then there is one `>>` line for every event of the cycle:

| Event | Meaning |
|---|---|
| `>> REG` | write back changed a register |
| `>> MEM` | a store changed a memory word |
| `>> FORWARD` | EX took a register value that was written after decode read it |
| `>> FLUSH` | a taken jump dropped the instructions in ID and IF |
| `>> PC` | a taken jump changed `PC` |

Excerpt from `java -cp out Hello` with the default `test.txt`:

```
Program: 3 instructions
  [0] 0x31000002  MOVI R2 2
  [1] 0x31800004  MOVI R3 4
  [2] 0x00886000  ADD R1 R2 R3

Cycle 1    | IF  [0]   | ID  -     | EX  -     | MEM -     | WB  -
  IF   [0] MOVI R2 2            in: PC=0  out: instruction=0x31000002, PC=1
  ID   -
  EX   -
  MEM  -
  WB   -

...

Cycle 7    | IF  -     | ID  [2]   | EX  [1]   | MEM -     | WB  [0]
  IF   -
  ID   [2] ADD R1 R2 R3  (2/2)  in: opcode=0, r1=1, r2=2, r3=3  out: R2=2, R3=0
  EX   [1] MOVI R3 4     (2/2)  in: imm=4  out: result=4
  MEM  -
  WB   [0] MOVI R2 2            in: value=2  out: R2=2
  >> REG      R2 = 2 (was 0)

Cycle 8    | IF  -     | ID  -     | EX  [2]   | MEM [1]   | WB  -
  IF   -
  ID   -
  EX   [2] ADD R1 R2 R3  (1/2)  in: R2=2, R3=0
  MEM  [1] MOVI R3 4            in: value=4  out: no memory access
  WB   -

Cycle 9    | IF  -     | ID  -     | EX  [2]   | MEM -     | WB  [1]
  IF   -
  ID   -
  EX   [2] ADD R1 R2 R3  (2/2)  in: R2=2, R3=4  (forwarded: R3)  out: result=6
  MEM  -
  WB   [1] MOVI R3 4            in: value=4  out: R3=4
  >> REG      R3 = 4 (was 0)
  >> FORWARD  R3 = 4 to EX of [2] ADD R1 R2 R3 (decode read 0)
```

A taken jump, from `programs/loop.txt`:

```
Cycle 71   | IF  [5]x  | ID  [4]x  | EX  [3]   | MEM -     | WB  -
  IF   [5] ADD R1 R1 R3            FLUSHED  fetched from the old PC=5
  ID   [4] ADD R2 R2 R1            FLUSHED
  EX   [3] JEQ R1 R0 3      (2/2)  in: R1=0, R0=0, imm=3  out: equal, branch taken to 7
  MEM  -
  WB   -
  >> FLUSH    dropped [4] ADD R2 R2 R1 in ID and [5] ADD R1 R1 R3 in IF, because [3] JEQ R1 R0 3 was taken
  >> PC       PC = 7 (was 5)
```

A store, from `programs/memory.txt`:

```
Cycle 10   | IF  -     | ID  [4]   | EX  [3]   | MEM [2]   | WB  -
  IF   -
  ID   [4] MOVR R3 R1 0     (1/2)  in: instruction=0xA1840000  out: opcode=10, r1=3, r2=1, imm=0
  EX   [3] MOVM R1 R1 5     (1/2)  in: R1=1024, imm=5
  MEM  [2] MOVM R2 R1 0            in: address=1024, value=42  out: stored MEM[1024]=42
  WB   -
  >> MEM      MEM[1024] = 42 (was 0)
```

### Pipeline diagram

`--diagram` prints one row per fetched instruction and one column per clock cycle. An instruction that runs several times in a loop gets one row per pass. `IDx` and `IFx` mark the cycle in which an instruction was flushed. A run longer than 16 cycles is printed in blocks of 16 cycles.

The diagram at the top of this page is the output of `java -cp out Hello --diagram programs/jump.txt`.

### Final state

Every mode ends with the cycle count, all registers, `PC` and the whole memory. Output of `java -cp out Hello --quiet`:

```
Finished after 11 clock cycles, 3 instructions completed, 0 flushed

Registers
  PC  = 3
  R0  = 0            R1  = 6            R2  = 2            R3  = 4
  R4  = 0            R5  = 0            R6  = 0            R7  = 0
  R8  = 0            R9  = 0            R10 = 0            R11 = 0
  R12 = 0            R13 = 0            R14 = 0            R15 = 0
  R16 = 0            R17 = 0            R18 = 0            R19 = 0
  R20 = 0            R21 = 0            R22 = 0            R23 = 0
  R24 = 0            R25 = 0            R26 = 0            R27 = 0
  R28 = 0            R29 = 0            R30 = 0            R31 = 0

Memory (runs of zero words are printed as one line)
  MEM[0] = 0x31000002  MOVI R2 2
  MEM[1] = 0x31800004  MOVI R3 4
  MEM[2] = 0x00886000  ADD R1 R2 R3
  MEM[3..1023] = 0
  MEM[1024..2047] = 0
```

If the program fails while it runs, for example with a store outside the data segment, the simulator prints the state at that point and then the cycle and the reason. The exit status is 1. A program that is still running after 1000000 cycles is stopped the same way.

## Tests

The tests are one plain Java class with a `main` method. No test framework is needed.

```bash
javac -d out src/*.java test/*.java
java -cp out PipelineTest
```

It prints the number of checks and exits with status 1 if any check fails. The expected values are computed by hand. The tests cover:

- the encoding of every instruction and the assembler's error cases
- the final registers, memory, `PC` and cycle count of `test.txt` and of every sample program
- the cycle formula for straight-line programs of several lengths
- the stage of every instruction in every cycle of a 7-instruction program
- that IF and MEM never share a cycle and that at most 4 instructions are in flight
- taken and not taken branches, a backward branch, the zero register and the memory bounds
- the file name, line number and reason in assembler errors
- the event lines of the trace, the rows of the pipeline diagram and the `--quiet` output

## History

The 2022 coursework provided the assembler and the skeleton of the pipeline: the stage methods and the loop that moves instructions between them. In 2026 the project was completed with the per-cycle output and the final dump, the stage timing, operand forwarding, flushing after taken jumps, fixes to the encoding, the sample programs and the tests, followed by the reworked trace, the `--diagram` and `--quiet` modes and the extended assembler errors. [CHANGELOG.md](CHANGELOG.md) has the list.
