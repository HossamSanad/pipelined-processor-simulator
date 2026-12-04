# Changelog

## 2026-12-04

Changes on top of the 2022 coursework, which provided the assembler and the skeleton of the pipeline: the stage methods and the loop that moves instructions between them.

### Completed in 2026

- Per-cycle output: the instruction in each stage with the inputs and outputs of the stage.
- Final dump of all registers, `PC` and the memory.
- Stage timing: 2 cycles in ID, 2 in EX, 1 in MEM, 1 in WB, a fetch every 2 cycles, IF and MEM never in the same cycle.
- Operand forwarding in the second EX cycle, so no stalls are needed.
- Flushing of the two younger instructions after a taken `JEQ` or `JMP`.
- Fixes to the encoding and to several instructions.
- The sample programs in `programs/`.
- `PipelineTest`, a plain Java test class.

### Added in this round

- Trace: one overview line per cycle with the instruction in each of the five stages. Flushed instructions are marked with `x`.
- Trace: stage lines are aligned in columns.
- Trace: `>> REG`, `>> MEM`, `>> FORWARD`, `>> FLUSH` and `>> PC` event lines replace the old "Register update" lines. Forwarding and flushes were only notes inside the stage lines before.
- `--diagram`: the instruction by cycle pipeline chart for the whole run, in blocks of 16 cycles.
- `--quiet`: the final state only.
- `--help`, and an error with exit status 2 for an unknown option or a second program file.
- Final state: registers in four columns instead of 32 lines. The summary line also counts flushed instructions.
- Assembler: all bad lines of a file are reported, not only the first. Each error shows the source line. The unknown-instruction error lists the known mnemonics. The "program does not fit" error now has file name and line number.
- Assembler: nothing stays in memory after a failed assembly.
- A missing program file gives a one-line error instead of a Java stack trace.
- A runtime error prints the machine state at that point before the error message.
- A warning if the program file has no instructions.
- Comments on the forwarding and flush logic and on the output formats.
- Tests: 36 new checks for the error report, the event lines, the diagram and the quiet mode. 248 checks in total.

### Fixed in this round

- `MOVM R1 R1 0` and `JEQ R1 R1 0` name the same register twice. A forwarded value for it was listed twice in the trace. It is listed once now.
- "1 instruction(s)" style counts are now printed as "1 instruction" or "2 instructions".
