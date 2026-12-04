import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;

/**
 * Plain Java tests, no test framework. Run from the project folder:
 *
 * javac -d out src/*.java test/*.java
 * java -cp out PipelineTest
 *
 * Expected values are computed by hand from the instruction set definition.
 */
public class PipelineTest {
	static int checks = 0;
	static int failures = 0;

	public static void main(String[] args) throws IOException {
		Main.out = new PrintStream(OutputStream.nullOutputStream());

		testEncoding();
		testAssemblerErrors();
		testDefaultProgram();
		testArithmetic();
		testShifts();
		testMemory();
		testLoop();
		testJump();
		testStraightLineCycleCount();
		testStageTable();
		testPipelineInvariants();
		testBranchNotTaken();
		testBackwardBranchWithNegativeImmediate();
		testZeroRegister();
		testMemoryBounds();
		testAssemblerErrorReport();
		testTraceEvents();
		testDiagram();
		testQuiet();

		System.out.println(checks + " checks, " + failures + " failed");
		if (failures > 0) {
			System.exit(1);
		}
	}

	// ---- assembler ----

	static void testEncoding() {
		// R-format: opcode(4) r1(5) r2(5) r3(5) shamt(13)
		checkHex("ADD R1 R2 R3", 0x00886000, Hello.assemble("ADD R1 R2 R3"));
		checkHex("SUB R31 R30 R29", 0x1FFBA000, Hello.assemble("SUB R31 R30 R29"));
		checkHex("MUL R5 R3 R4", 0x228C8000, Hello.assemble("MUL R5 R3 R4"));
		checkHex("AND R6 R5 R1", 0x53142000, Hello.assemble("AND R6 R5 R1"));
		checkHex("LSL R2 R1 4", 0x81040004, Hello.assemble("LSL R2 R1 4"));
		checkHex("LSR R4 R3 31", 0x920C001F, Hello.assemble("LSR R4 R3 31"));
		// I-format: opcode(4) r1(5) r2(5) immediate(18)
		checkHex("MOVI R2 2", 0x31000002, Hello.assemble("MOVI R2 2"));
		checkHex("MOVI R2 -3", 0x3103FFFD, Hello.assemble("MOVI R2 -3"));
		checkHex("JEQ R1 R0 3", 0x40800003, Hello.assemble("JEQ R1 R0 3"));
		checkHex("XORI R7 R5 255", 0x639400FF, Hello.assemble("XORI R7 R5 255"));
		checkHex("MOVR R3 R1 0", 0xA1840000, Hello.assemble("MOVR R3 R1 0"));
		checkHex("MOVM R2 R0 1024", 0xB1000400, Hello.assemble("MOVM R2 R0 1024"));
		// J-format: opcode(4) address(28)
		checkHex("JMP 3", 0x70000003, Hello.assemble("JMP 3"));
		checkHex("JMP max", 0x7FFFFFFF, Hello.assemble("JMP 268435455"));
		// Lower case, commas and extra spaces are accepted.
		checkHex("add r1, r2, r3", 0x00886000, Hello.assemble("  add r1,  r2, r3 "));
		// Disassembly gives back the source text.
		checkText("disassemble MOVI", "MOVI R2 -3", Instruction.disassemble(0x3103FFFD));
		checkText("disassemble LSR", "LSR R4 R3 31", Instruction.disassemble(0x920C001F));
	}

	static void testAssemblerErrors() {
		checkRejected("unknown mnemonic", "NOP");
		checkRejected("missing operand", "ADD R1 R2");
		checkRejected("register out of range", "ADD R32 R1 R2");
		checkRejected("not a register", "ADD 1 R1 R2");
		checkRejected("immediate too large", "MOVI R1 131072");
		checkRejected("immediate too small", "MOVI R1 -131073");
		checkRejected("negative shift amount", "LSL R1 R2 -1");
		checkRejected("negative jump address", "JMP -1");
		check("largest immediate accepted", Hello.assemble("MOVI R1 131071") == 0x3081FFFF);
		check("smallest immediate accepted", Hello.assemble("MOVI R1 -131072") == 0x30820000);
	}

	// ---- sample programs ----

	static void testDefaultProgram() throws IOException {
		run("test.txt");
		checkInt("test.txt cycles", 7 + (3 - 1) * 2, Main.clock);
		checkReg(1, 6);
		checkReg(2, 2);
		checkReg(3, 4);
		checkInt("test.txt PC", 3, Main.pc);
	}

	static void testArithmetic() throws IOException {
		run("programs/arithmetic.txt");
		checkInt("arithmetic cycles", 7 + (10 - 1) * 2, Main.clock);
		checkReg(0, 0);
		checkReg(1, 10);
		checkReg(2, -3);
		checkReg(3, 7); // 10 + -3
		checkReg(4, 13); // 10 - -3
		checkReg(5, 91); // 7 * 13
		checkReg(6, 10); // 1011011 & 0001010
		checkReg(7, 164); // 91 ^ 255
		checkReg(8, -11); // 10 ^ -1 = ~10
		checkReg(9, 10); // 0 + 10, R0 still 0 after MOVI R0 5
		checkInt("arithmetic PC", 10, Main.pc);
	}

	static void testShifts() throws IOException {
		run("programs/shifts.txt");
		checkInt("shifts cycles", 7 + (9 - 1) * 2, Main.clock);
		checkReg(2, 16);
		checkReg(3, Integer.MIN_VALUE);
		checkReg(4, 1); // logical shift of 0x80000000 by 31
		checkReg(5, -8);
		checkReg(6, 15); // 0xFFFFFFF8 >>> 28
		checkReg(7, -16);
		checkReg(8, 4);
		checkReg(9, 0);
	}

	static void testMemory() throws IOException {
		run("programs/memory.txt");
		checkInt("memory cycles", 7 + (8 - 1) * 2, Main.clock);
		checkReg(3, 42);
		checkReg(4, 1024);
		checkReg(5, 1066);
		checkMem(1024, 42);
		checkMem(1025, 1066);
		checkMem(1029, 1024);
		checkMem(1026, 0);
		// The instruction segment still holds the program.
		checkHex("MEM[0] unchanged", 0x30800400, Main.memory[0]);
	}

	static void testLoop() throws IOException {
		run("programs/loop.txt");
		// JEQ is fetched in cycles 7, 19, 31, 43, 55 and 67: every pass through
		// the loop costs 4 instructions (8 cycles) plus 4 cycles for the two
		// instructions flushed by JMP. The sixth JEQ is taken and resolves in
		// cycle 71, MOVM is fetched in cycle 73 and leaves write back in 79.
		checkInt("loop cycles", 79, Main.clock);
		checkReg(1, 0);
		checkReg(2, 15);
		checkReg(3, -1);
		checkMem(1024, 15);
		checkInt("loop PC", 8, Main.pc);
		// 3 setup + 5 passes of 4 + the last JEQ + MOVM
		checkInt("loop completed instructions", 25, Main.numberOfInstructionsExecuting);
	}

	static void testJump() throws IOException {
		run("programs/jump.txt");
		// JMP is fetched in cycle 3 and resolves in cycle 7. The fetches of
		// cycles 5 and 7 are flushed, the target is fetched in cycle 9.
		checkInt("jump cycles", 9 + 6, Main.clock);
		checkReg(1, 1);
		checkReg(2, 0);
		checkReg(3, 0);
		checkReg(4, 4);
		checkInt("jump PC", 5, Main.pc);
		checkInt("jump completed instructions", 3, Main.numberOfInstructionsExecuting);
	}

	// ---- pipeline timing ----

	static void testStraightLineCycleCount() throws IOException {
		for (int n : new int[] { 1, 2, 4, 7, 20 }) {
			String[] lines = new String[n];
			for (int i = 0; i < n; i++) {
				lines[i] = "MOVI R" + (i % 31 + 1) + " " + i;
			}
			runSource(lines);
			checkInt("cycles for n=" + n, 7 + (n - 1) * 2, Main.clock);
			checkInt("completed for n=" + n, n, Main.numberOfInstructionsExecuting);
		}
		runSource();
		checkInt("cycles for an empty program", 0, Main.clock);
	}

	/** The 7-instruction, 19-cycle pattern of the project description. */
	static void testStageTable() throws IOException {
		runSource("MOVI R1 1", "MOVI R2 2", "MOVI R3 3", "MOVI R4 4", "MOVI R5 5", "MOVI R6 6", "MOVI R7 7");
		// Instruction numbers 1..7 per stage, 0 = idle. Columns: IF ID EX MEM WB.
		int[][] expected = {
				{ 1, 0, 0, 0, 0 }, // cycle 1
				{ 0, 1, 0, 0, 0 },
				{ 2, 1, 0, 0, 0 },
				{ 0, 2, 1, 0, 0 },
				{ 3, 2, 1, 0, 0 },
				{ 0, 3, 2, 1, 0 },
				{ 4, 3, 2, 0, 1 },
				{ 0, 4, 3, 2, 0 },
				{ 5, 4, 3, 0, 2 },
				{ 0, 5, 4, 3, 0 },
				{ 6, 5, 4, 0, 3 },
				{ 0, 6, 5, 4, 0 },
				{ 7, 6, 5, 0, 4 },
				{ 0, 7, 6, 5, 0 },
				{ 0, 7, 6, 0, 5 },
				{ 0, 0, 7, 6, 0 },
				{ 0, 0, 7, 0, 6 },
				{ 0, 0, 0, 7, 0 },
				{ 0, 0, 0, 0, 7 }, // cycle 19
		};
		checkInt("stage table length", expected.length, Main.stageTrace.size());
		for (int c = 0; c < expected.length && c < Main.stageTrace.size(); c++) {
			for (int s = 0; s < 5; s++) {
				// The trace holds addresses (0-based), -1 when idle.
				checkInt("cycle " + (c + 1) + " stage " + Main.STAGE_NAMES[s].trim(), expected[c][s],
						Main.stageTrace.get(c)[s] + 1);
			}
		}
	}

	/** IF and MEM never share a cycle and at most 4 instructions are in flight. */
	static void testPipelineInvariants() throws IOException {
		for (String program : new String[] { "programs/arithmetic.txt", "programs/memory.txt", "programs/loop.txt",
				"programs/jump.txt" }) {
			run(program);
			boolean exclusive = true;
			boolean atMostFour = true;
			boolean fetchOnOddOnly = true;
			for (int c = 0; c < Main.stageTrace.size(); c++) {
				int[] row = Main.stageTrace.get(c);
				int active = 0;
				for (int address : row) {
					if (address >= 0) {
						active++;
					}
				}
				if (row[Main.IF] >= 0 && row[Main.MEM] >= 0) {
					exclusive = false;
				}
				if (active > 4) {
					atMostFour = false;
				}
				if (row[Main.IF] >= 0 && (c + 1) % 2 == 0) {
					fetchOnOddOnly = false;
				}
			}
			check(program + ": IF and MEM never in the same cycle", exclusive);
			check(program + ": at most 4 instructions per cycle", atMostFour);
			check(program + ": fetch only in odd cycles", fetchOnOddOnly);
		}
	}

	// ---- control flow and special cases ----

	static void testBranchNotTaken() throws IOException {
		// R1 != R2, so nothing is flushed and the formula for straight-line code holds.
		runSource("MOVI R1 1", "MOVI R2 2", "JEQ R1 R2 1", "MOVI R3 3", "MOVI R4 4");
		checkInt("not taken cycles", 7 + (5 - 1) * 2, Main.clock);
		checkReg(3, 3);
		checkReg(4, 4);
	}

	static void testBackwardBranchWithNegativeImmediate() throws IOException {
		// Counts R1 up to 3 with a backward branch.
		runSource(
				"MOVI R2 3", // 0
				"MOVI R3 1", // 1
				"ADD R1 R1 R3", // 2
				"JEQ R1 R2 1", // 3: when R1 == 3 go to 3 + 1 + 1 = 5
				"JEQ R0 R0 -3", // 4: always taken, to 4 + 1 - 3 = 2
				"MOVI R4 7"); // 5
		checkReg(1, 3);
		checkReg(4, 7);
		checkInt("backward branch PC", 6, Main.pc);
		// ADD is fetched in cycles 5, 15 and 25 (a pass is 3 instructions plus
		// 2 flushed ones = 10 cycles). The third JEQ at address 3 is fetched in
		// cycle 27 and taken in cycle 31, MOVI is fetched in 33 and ends in 39.
		checkInt("backward branch cycles", 39, Main.clock);
		// 2 setup + 2 full passes of 3 + ADD + JEQ + MOVI
		checkInt("backward branch completed instructions", 11, Main.numberOfInstructionsExecuting);
	}

	static void testZeroRegister() throws IOException {
		runSource("MOVI R0 7", "ADD R0 R0 R0", "MOVI R1 5", "ADD R2 R0 R1", "XORI R0 R1 1", "SUB R3 R1 R0");
		checkReg(0, 0);
		checkReg(2, 5);
		checkReg(3, 5);
	}

	static void testMemoryBounds() throws IOException {
		checkRunFails("store into the instruction segment", "MOVI R1 5", "MOVM R1 R0 3");
		checkRunFails("store above the memory", "MOVI R1 5", "MOVM R1 R0 2048");
		checkRunFails("load below the memory", "MOVR R1 R0 -1");
		runSource("MOVR R1 R0 0", "MOVI R2 9", "MOVM R2 R0 2047", "MOVR R3 R0 2047");
		checkHex("load from the instruction segment", 0xA0800000, Main.registers[1]);
		checkMem(2047, 9);
		checkReg(3, 9);
	}

	// ---- error report and output modes ----

	static void testAssemblerErrorReport() throws IOException {
		File file = File.createTempFile("bad", ".txt");
		try {
			try (FileWriter writer = new FileWriter(file)) {
				writer.write("# comment\nMOVI R1 1\n\nFOO R1\nADD R1 R2   // short\n");
			}
			Main.reset();
			String message = "";
			try {
				Hello.readData(file.getPath());
			} catch (IllegalArgumentException e) {
				message = e.getMessage();
			}
			// Line numbers count comment and blank lines. Both bad lines are reported.
			check("error names file and line 4", message.contains(file.getPath() + ":4: unknown instruction \"FOO\""));
			check("error names file and line 5", message.contains(file.getPath() + ":5: ADD takes 3 operands, found 2"));
			check("error shows the source line without the comment", message.contains("\n    ADD R1 R2\n")
					|| message.endsWith("\n    ADD R1 R2"));
			checkInt("nothing is loaded after an assembly error", 0, Main.numOfInstructions);
			checkHex("memory is clear after an assembly error", 0, Main.memory[0]);
		} finally {
			file.delete();
		}
		boolean missing = false;
		try {
			Main.reset();
			Hello.readData("no-such-program.txt");
		} catch (IOException e) {
			missing = true;
		}
		check("a missing file is an IOException", missing);
	}

	static void testTraceEvents() throws IOException {
		String trace = capture("test.txt", true, true, false);
		check("trace: cycle overview line", trace.contains("Cycle 7    | IF  -     | ID  [2]   | EX  [1]   | MEM -     | WB  [0]"));
		check("trace: register event", trace.contains(">> REG      R2 = 2 (was 0)"));
		check("trace: forward event", trace.contains(">> FORWARD  R3 = 4 to EX of [2] ADD R1 R2 R3 (decode read 0)"));
		checkInt("trace: one forward in test.txt", 1, occurrences(trace, ">> FORWARD"));
		check("trace: no flush in test.txt", !trace.contains("FLUSH"));

		trace = capture("programs/jump.txt", true, true, false);
		check("trace: flushed stages marked in the overview", trace.contains("Cycle 7    | IF  [3]x  | ID  [2]x  | EX  [1] "));
		check("trace: flush event",
				trace.contains(">> FLUSH    dropped [2] MOVI R2 2 in ID and [3] MOVI R3 3 in IF, because [1] JMP 4 was taken"));
		check("trace: PC event", trace.contains(">> PC       PC = 4 (was 3)"));
		checkInt("jump flushed instructions", 2, Main.flushedInstructions);
		check("flush trace marks IF and ID in cycle 7", Main.flushTrace.get(6)[Main.IF] && Main.flushTrace.get(6)[Main.ID]
				&& !Main.flushTrace.get(6)[Main.EX]);

		trace = capture("programs/memory.txt", true, true, false);
		check("trace: memory event", trace.contains(">> MEM      MEM[1024] = 42 (was 0)"));

		// MOVM R1 R1 0 reads R1 as value and as base: one forward event, not two.
		File file = File.createTempFile("program", ".txt");
		try {
			try (FileWriter writer = new FileWriter(file)) {
				writer.write("MOVI R1 1024\nMOVM R1 R1 0\n");
			}
			trace = capture(file.getPath(), true, true, false);
			checkInt("trace: same register forwarded once", 1, occurrences(trace, ">> FORWARD"));
			checkMem(1024, 1024);
		} finally {
			file.delete();
		}

		run("programs/loop.txt");
		// MOVM is flushed in ID by each of the 5 JMPs; the last JEQ flushes two ADDs.
		checkInt("loop flushed instructions", 7, Main.flushedInstructions);
	}

	static void testDiagram() throws IOException {
		String text = capture("test.txt", false, false, true);
		check("diagram: no per-cycle trace", !text.contains("Cycle 1 "));
		// The label column is as wide as the longest label, "[2] ADD R1 R2 R3" (16), plus 2 spaces.
		check("diagram: header", text.contains("  Cycle             1   2   3   4   5   6   7   8   9   10  11\n"));
		check("diagram: first row", text.contains("  [0] MOVI R2 2     IF  ID  ID  EX  EX  MEM WB\n"));
		check("diagram: last row", text.contains("  [2] ADD R1 R2 R3                  IF  ID  ID  EX  EX  MEM WB\n"));
		check("diagram: final state follows", text.contains("Finished after 11 clock cycles, 3 instructions completed, 0 flushed"));

		text = capture("programs/jump.txt", false, false, true);
		check("diagram: instruction flushed in ID", text.contains("  [2] MOVI R2 2                  IF  ID  IDx\n"));
		check("diagram: instruction flushed in IF", text.contains("  [3] MOVI R3 3                          IFx\n"));
		// Rows: 5 real fetches (addresses 0, 1, 2, 4 and the dropped fetch of 3).
		checkInt("diagram rows for jump.txt", 5, Main.chart.size());

		run("programs/loop.txt");
		// Every row is a stage sequence that matches the stage trace, and a completed row has 7 cells.
		int completed = 0;
		boolean consistent = true;
		for (ChartRow row : Main.chart) {
			if (row.cells.size() == 7) {
				completed++;
				consistent &= String.join(" ", row.cells).equals("IF ID ID EX EX MEM WB");
			} else {
				consistent &= row.cells.get(row.cells.size() - 1).endsWith("x");
			}
		}
		check("loop diagram rows are complete or end in a flush", consistent);
		checkInt("loop diagram completed rows", Main.numberOfInstructionsExecuting, completed);
		checkInt("loop diagram rows", 25 + 7, Main.chart.size());
	}

	static void testQuiet() throws IOException {
		String text = capture("programs/memory.txt", false, false, false);
		check("quiet: starts with the summary", text.trim().startsWith("Finished after 21 clock cycles"));
		check("quiet: no program listing", !text.contains("Program:"));
		check("quiet: no trace", !text.contains("| IF"));
		check("quiet: registers in columns", text.contains("  R4  = 1024         R5  = 1066         R6  = 0            R7  = 0\n"));
		check("quiet: memory", text.contains("  MEM[1025] = 1066\n") && text.contains("  MEM[1030..2047] = 0\n"));
	}

	// ---- helpers ----

	/** Runs a program with the given output options and returns everything it printed. */
	static String capture(String path, boolean program, boolean trace, boolean diagram) throws IOException {
		PrintStream saved = Main.out;
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		Main.out = new PrintStream(buffer);
		Main.showProgram = program;
		Main.showTrace = trace;
		Main.showDiagram = diagram;
		try {
			run(path);
		} finally {
			Main.out.flush();
			Main.out = saved;
			Main.showProgram = true;
			Main.showTrace = true;
			Main.showDiagram = false;
		}
		return buffer.toString().replace("\r\n", "\n");
	}

	static int occurrences(String text, String part) {
		int count = 0;
		for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
			count++;
		}
		return count;
	}

	static void run(String path) throws IOException {
		Main.reset();
		Hello.readData(path);
		Main.pipeline();
	}

	static void runSource(String... lines) throws IOException {
		File file = File.createTempFile("program", ".txt");
		try {
			try (FileWriter writer = new FileWriter(file)) {
				for (String line : lines) {
					writer.write(line + "\n");
				}
			}
			run(file.getPath());
		} finally {
			file.delete();
		}
	}

	static void check(String name, boolean ok) {
		checks++;
		if (!ok) {
			failures++;
			System.out.println("FAIL " + name);
		}
	}

	static void checkInt(String name, int expected, int actual) {
		checks++;
		if (expected != actual) {
			failures++;
			System.out.println("FAIL " + name + ": expected " + expected + ", got " + actual);
		}
	}

	static void checkHex(String name, int expected, int actual) {
		checks++;
		if (expected != actual) {
			failures++;
			System.out.println(String.format("FAIL %s: expected 0x%08X, got 0x%08X", name, expected, actual));
		}
	}

	static void checkText(String name, String expected, String actual) {
		check(name + ": expected \"" + expected + "\", got \"" + actual + "\"", expected.equals(actual));
	}

	static void checkReg(int register, int expected) {
		checkInt("R" + register, expected, Main.registers[register]);
	}

	static void checkMem(int address, int expected) {
		checkInt("MEM[" + address + "]", expected, Main.memory[address]);
	}

	static void checkRejected(String name, String line) {
		try {
			Hello.assemble(line);
			check(name + ": \"" + line + "\" should be rejected", false);
		} catch (IllegalArgumentException e) {
			check(name, true);
		}
	}

	static void checkRunFails(String name, String... lines) throws IOException {
		try {
			runSource(lines);
			check(name + ": should fail", false);
		} catch (IllegalStateException e) {
			check(name, true);
		}
	}
}
