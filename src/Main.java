import java.io.PrintStream;
import java.util.ArrayList;

/**
 * The processor: main memory, register file, program counter and the five
 * pipeline stages.
 *
 * Stage numbers used in Pair: 1 = decode, 2 = execute, 3 = memory,
 * 4 = write back. An instruction enters stage 1 in the cycle after its fetch.
 */
public class Main {
	static final int MEMORY_SIZE = 2048;
	static final int DATA_START = 1024; // 0..1023 instructions, 1024..2047 data
	static final int MAX_CYCLES = 1000000; // guard against endless loops

	// Indexes into stageLines and into the rows of stageTrace.
	static final int IF = 0, ID = 1, EX = 2, MEM = 3, WB = 4;
	static final String[] STAGE_NAMES = { "IF ", "ID ", "EX ", "MEM", "WB " };

	// What pipeline() prints. These are options, not machine state: reset() leaves them alone.
	static boolean showProgram = true; // the assembled program before the run
	static boolean showTrace = true; // the stage lines and events of every cycle
	static boolean showDiagram = false; // the instruction x cycle chart after the run
	static final int DIAGRAM_CYCLES_PER_BLOCK = 16; // keeps the chart under about 100 columns

	static int[] memory = new int[MEMORY_SIZE];
	static int numOfInstructions = 0;
	static int numberOfInstructionsExecuting = 0; // instructions that completed write back
	static int flushedInstructions = 0; // instructions dropped after a taken jump
	static int clock = 0; // number of the current clock cycle; total cycles after the run
	static int[] registers = new int[32]; // registers[0] is R0 and always stays 0
	static int pc = 0;
	static final int R0 = 0;

	static ArrayList<Pair> executingInstructions = new ArrayList<>();

	// Where the trace is printed. Tests replace it to silence the output.
	static PrintStream out = System.out;

	// One row per clock cycle: the address of the instruction in each stage, -1 if the stage is idle.
	static ArrayList<int[]> stageTrace = new ArrayList<>();
	// Same shape as stageTrace: true if the instruction in that stage was flushed in that cycle.
	static ArrayList<boolean[]> flushTrace = new ArrayList<>();
	// One row per fetched instruction, in fetch order. A loop body gets a new row on every pass.
	static ArrayList<ChartRow> chart = new ArrayList<>();
	// Width of the longest "[address] text" label of the program, so the trace columns line up.
	static int labelWidth = 0;

	// State of the cycle being simulated.
	static String[] stageLines = new String[5];
	static int[] stageAddresses = new int[5];
	static boolean[] stageFlushed = new boolean[5];
	static ArrayList<String> updates = new ArrayList<>();
	static boolean flush = false; // a branch or jump was taken in this cycle
	static int branchTarget = 0;
	static Instruction branchSource = null;

	/** Clears memory, registers and all pipeline state. */
	public static void reset() {
		memory = new int[MEMORY_SIZE];
		registers = new int[32];
		numOfInstructions = 0;
		numberOfInstructionsExecuting = 0;
		flushedInstructions = 0;
		clock = 0;
		pc = 0;
		executingInstructions = new ArrayList<>();
		stageTrace = new ArrayList<>();
		flushTrace = new ArrayList<>();
		chart = new ArrayList<>();
		flush = false;
	}

	static boolean canFetch() {
		return pc >= 0 && pc < numOfInstructions;
	}

	/**
	 * IF. Runs on odd cycles only, so it never shares a cycle with MEM. If a
	 * branch was taken in this cycle the fetch still reads the old PC, and the
	 * fetched word is thrown away.
	 */
	public static void fetch() {
		if (clock % 2 == 0) {
			return;
		}
		if (flush) {
			if (canFetch()) {
				String label = "[" + pc + "] " + Instruction.disassemble(memory[pc]);
				stageAddresses[IF] = pc;
				stageFlushed[IF] = true;
				stageLines[IF] = line(label, "", "FLUSHED  fetched from the old PC=" + pc);
				flushedInstructions++;
				ChartRow row = new ChartRow(label, clock);
				row.cells.add("IFx");
				chart.add(row);
			}
			return;
		}
		if (executingInstructions.size() <= 3 && canFetch()) {
			Instruction current = new Instruction(memory[pc], pc);
			pc++;
			executingInstructions.add(new Pair(current, 1));
			current.row = new ChartRow(current.toString(), clock);
			chart.add(current.row);
			current.row.cells.add("IF");
			stageAddresses[IF] = current.location;
			stageLines[IF] = line(current, "", "in: PC=" + current.location + "  out: instruction="
					+ hex(current.value) + ", PC=" + pc);
		}

	}

	/** Bits start..end (inclusive, bit 0 is the least significant) of the instruction word, as an unsigned number. */
	public static int getBits(int start, int end, Instruction myInstruction) {
		int j = 0;
		int result = 0;
		for (int i = 0; i < 32; i++) {
			int bit = myInstruction.value & (1 << i);
			if (i >= start && i <= end) {
				if (bit != 0) {
					result = result | (1 << j);
				}
				j++;
			}
		}
		return result;
	}

	/**
	 * ID, two cycles. The first cycle splits the word into its fields, the second
	 * cycle reads the register operands.
	 */
	public static void decode(Instruction myInstruction) {
		myInstruction.cyclesInStage++;
		if (myInstruction.cyclesInStage == 1) {
			myInstruction.opcode = getBits(28, 31, myInstruction);
			myInstruction.r1 = getBits(23, 27, myInstruction);
			myInstruction.r2 = getBits(18, 22, myInstruction);
			myInstruction.r3 = getBits(13, 17, myInstruction);
			myInstruction.shamt = getBits(0, 12, myInstruction);
			// The immediate is an 18-bit two's complement number: sign-extend it.
			myInstruction.immediate = (getBits(0, 17, myInstruction) << 14) >> 14;
			myInstruction.address = getBits(0, 27, myInstruction);
			stageLines[ID] = line(myInstruction, "(1/2)", "in: instruction=" + hex(myInstruction.value) + "  out: "
					+ describeFields(myInstruction));
			return;
		}
		myInstruction.valueR1 = registers[myInstruction.r1];
		myInstruction.valueR2 = registers[myInstruction.r2];
		myInstruction.valueR3 = registers[myInstruction.r3];
		String operands = describeOperands(myInstruction);
		stageLines[ID] = line(myInstruction, "(2/2)", "in: " + describeFields(myInstruction) + "  out: "
				+ (operands.isEmpty() ? "no register operands" : operands));

	}

	/**
	 * EX, two cycles. The ALU result is produced in the second cycle. Write back
	 * of the same cycle has already happened by then, so the operands are
	 * re-read from the register file first. This is the forwarding path that
	 * makes the pipeline correct without stalls.
	 */
	public static void execute(Instruction myInstruction) {
		myInstruction.cyclesInStage++;
		if (myInstruction.cyclesInStage == 1) {
			stageLines[EX] = line(myInstruction, "(1/2)", "in: " + describeExecuteInputs(myInstruction));
			return;
		}
		String forwarded = forwardOperands(myInstruction);
		String result;

		switch (myInstruction.opcode) {

			case 0:
				myInstruction.tempResult = myInstruction.valueR2 + myInstruction.valueR3;
				result = "result=" + myInstruction.tempResult;
				break;
			case 1:
				myInstruction.tempResult = myInstruction.valueR2 - myInstruction.valueR3;
				result = "result=" + myInstruction.tempResult;
				break;
			case 2:
				myInstruction.tempResult = myInstruction.valueR2 * myInstruction.valueR3;
				result = "result=" + myInstruction.tempResult;
				break;
			case 3:
				myInstruction.tempResult = myInstruction.immediate;
				result = "result=" + myInstruction.tempResult;
				break;
			case 4:
				// PC = PC + 1 + IMM, where PC is the address of the JEQ itself.
				if (myInstruction.valueR1 == myInstruction.valueR2) {
					takeBranch(myInstruction, myInstruction.location + 1 + myInstruction.immediate);
					result = "equal, branch taken to " + branchTarget;
				} else {
					result = "not equal, branch not taken";
				}
				break;
			case 5:
				myInstruction.tempResult = myInstruction.valueR2 & myInstruction.valueR3;
				result = "result=" + myInstruction.tempResult;
				break;
			case 6:
				myInstruction.tempResult = myInstruction.valueR2 ^ myInstruction.immediate;
				result = "result=" + myInstruction.tempResult;
				break;
			case 7:
				// PC = PC[31:28] || ADDRESS
				int current = myInstruction.address;
				int nextPc = myInstruction.location + 1;
				for (int i = 28; i < 32; i++) {
					int bit = nextPc & (1 << i);

					if (bit != 0) {
						current = current | (1 << i);
					}
				}
				takeBranch(myInstruction, current);
				result = "jump to " + branchTarget;
				break;
			case 8:
				// Java only uses the low 5 bits of a shift amount; 32 or more clears the word.
				myInstruction.tempResult = myInstruction.shamt >= 32 ? 0 : myInstruction.valueR2 << myInstruction.shamt;
				result = "result=" + myInstruction.tempResult;
				break;
			case 9:
				myInstruction.tempResult = myInstruction.shamt >= 32 ? 0
						: myInstruction.valueR2 >>> myInstruction.shamt;
				result = "result=" + myInstruction.tempResult;
				break;
			case 10:
			case 11:
				myInstruction.tempResult = myInstruction.valueR2 + myInstruction.immediate;
				result = "address=" + myInstruction.tempResult;
				break;
			default:
				throw new IllegalStateException("Invalid opcode " + myInstruction.opcode + " at address "
						+ myInstruction.location);
		}
		stageLines[EX] = line(myInstruction, "(2/2)", "in: " + describeExecuteInputs(myInstruction) + forwarded
				+ "  out: " + result);

	}

	/**
	 * Marks the cycle as a flush cycle. The loop in pipeline() runs the stages
	 * from oldest to youngest, so the instruction in ID and the fetch of this
	 * cycle are handled after this call and see the flag. PC is changed at the
	 * end of the cycle, after the fetch from the old PC has been thrown away.
	 */
	static void takeBranch(Instruction myInstruction, int target) {
		flush = true;
		branchTarget = target;
		branchSource = myInstruction;
	}

	/**
	 * Replaces operands that were read in decode with the current register
	 * values. Decode read them two cycles earlier; the only write back since
	 * then is the one of this cycle, which has already run. Every changed
	 * operand is reported as a FORWARD event. Returns a short note for the
	 * stage line.
	 */
	static String forwardOperands(Instruction myInstruction) {
		String note = "";
		if (usesR1(myInstruction) && myInstruction.valueR1 != registers[myInstruction.r1]) {
			noteForward(myInstruction, myInstruction.r1, myInstruction.valueR1);
			myInstruction.valueR1 = registers[myInstruction.r1];
			note += " R" + myInstruction.r1;
		}
		if (usesR2(myInstruction) && myInstruction.valueR2 != registers[myInstruction.r2]) {
			// The same register can be both operands (JEQ R1 R1, MOVM R1 R1): report it once.
			if (!(usesR1(myInstruction) && myInstruction.r2 == myInstruction.r1)) {
				noteForward(myInstruction, myInstruction.r2, myInstruction.valueR2);
				note += " R" + myInstruction.r2;
			}
			myInstruction.valueR2 = registers[myInstruction.r2];
		}
		if (usesR3(myInstruction) && myInstruction.valueR3 != registers[myInstruction.r3]) {
			if (myInstruction.r3 != myInstruction.r2) {
				noteForward(myInstruction, myInstruction.r3, myInstruction.valueR3);
				note += " R" + myInstruction.r3;
			}
			myInstruction.valueR3 = registers[myInstruction.r3];
		}
		return note.isEmpty() ? "" : "  (forwarded:" + note + ")";
	}

	static void noteForward(Instruction ins, int register, int staleValue) {
		updates.add(event("FORWARD", "R" + register + " = " + registers[register] + " to EX of " + ins
				+ " (decode read " + staleValue + ")"));
	}

	/** MEM, one cycle. Loads for MOVR, stores for MOVM, nothing otherwise. */
	public static void Memory(Instruction myInstruction) {
		if (myInstruction.opcode == 10) {
			int address = myInstruction.tempResult;
			checkAddress(myInstruction, address, 0);
			int memoryValue = memory[address];
			myInstruction.tempResult = memoryValue;
			stageLines[MEM] = line(myInstruction, "", "in: address=" + address + "  out: loaded MEM[" + address
					+ "]=" + memoryValue);
		} else if (myInstruction.opcode == 11) {
			int address = myInstruction.tempResult;
			checkAddress(myInstruction, address, DATA_START);
			int old = memory[address];
			memory[address] = myInstruction.valueR1;
			stageLines[MEM] = line(myInstruction, "", "in: address=" + address + ", value=" + myInstruction.valueR1
					+ "  out: stored MEM[" + address + "]=" + myInstruction.valueR1);
			updates.add(event("MEM", "MEM[" + address + "] = " + myInstruction.valueR1 + " (was " + old + ")"));
		} else {
			stageLines[MEM] = line(myInstruction, "", "in: " + describeResult(myInstruction) + "  out: no memory access");
		}
	}

	static void checkAddress(Instruction myInstruction, int address, int lowest) {
		if (address < lowest || address >= MEMORY_SIZE) {
			throw new IllegalStateException(myInstruction + ": memory address " + address + " is outside " + lowest
					+ ".." + (MEMORY_SIZE - 1));
		}
	}

	/** WB, one cycle. Writes the result to R1 unless R1 is the zero register. */
	public static void writeBack(Instruction myInstruction) {

		if (!myInstruction.writesRegister()) {
			stageLines[WB] = line(myInstruction, "", "in: " + describeResult(myInstruction) + "  out: no register write");
		} else if (myInstruction.r1 == 0) {
			stageLines[WB] = line(myInstruction, "", "in: value=" + myInstruction.tempResult
					+ "  out: R0 is hard-wired to 0, write ignored");
		} else {
			int old = registers[myInstruction.r1];
			registers[myInstruction.r1] = myInstruction.tempResult;
			stageLines[WB] = line(myInstruction, "", "in: value=" + myInstruction.tempResult + "  out: R"
					+ myInstruction.r1 + "=" + myInstruction.tempResult);
			updates.add(event("REG", "R" + myInstruction.r1 + " = " + myInstruction.tempResult + " (was " + old + ")"));
		}
		numberOfInstructionsExecuting++;
	}

	/**
	 * Runs the loaded program to completion. In every cycle the stages are
	 * simulated from the oldest instruction to the youngest (WB, MEM, EX, ID,
	 * IF), so each stage sees what the previous cycle left behind.
	 */
	public static void pipeline() {
		labelWidth = 1;
		for (int i = 0; i < numOfInstructions; i++) {
			labelWidth = Math.max(labelWidth, ("[" + i + "] " + Instruction.disassemble(memory[i])).length());
		}
		if (showProgram) {
			out.println("Program: " + count(numOfInstructions, "instruction"));
			for (int i = 0; i < numOfInstructions; i++) {
				out.println("  [" + i + "] " + hex(memory[i]) + "  " + Instruction.disassemble(memory[i]));
			}
		}

		while (!executingInstructions.isEmpty() || canFetch()) {
			clock++;
			if (clock > MAX_CYCLES) {
				throw new IllegalStateException("Program did not finish within " + MAX_CYCLES + " clock cycles");
			}
			stageLines = new String[5];
			stageAddresses = new int[] { -1, -1, -1, -1, -1 };
			stageFlushed = new boolean[5];
			updates.clear();
			flush = false;
			String flushedInDecode = null;

			ArrayList<Pair> temo = new ArrayList<>();
			for (Pair element : executingInstructions) {

				Instruction currentInstruction = element.currentInstruction;
				int stage = element.stage;
				switch (stage) {
					case 1:
						stageAddresses[ID] = currentInstruction.location;
						if (flush) {
							// Fetched after a taken branch: dropped before it changes anything.
							stageFlushed[ID] = true;
							stageLines[ID] = line(currentInstruction, "", "FLUSHED");
							flushedInDecode = currentInstruction.toString();
							flushedInstructions++;
							currentInstruction.row.cells.add("IDx");
							break;
						}
						decode(currentInstruction);
						currentInstruction.row.cells.add("ID");
						if (currentInstruction.cyclesInStage == 2) {
							currentInstruction.cyclesInStage = 0;
							temo.add(new Pair(currentInstruction, 2));
						} else {
							temo.add(element);
						}
						break;
					case 2:
						stageAddresses[EX] = currentInstruction.location;
						currentInstruction.row.cells.add("EX");
						execute(currentInstruction);
						if (currentInstruction.cyclesInStage == 2) {
							currentInstruction.cyclesInStage = 0;
							temo.add(new Pair(currentInstruction, 3));
						} else {
							temo.add(element);
						}
						break;
					case 3:
						stageAddresses[MEM] = currentInstruction.location;
						currentInstruction.row.cells.add("MEM");
						Memory(currentInstruction);
						temo.add(new Pair(currentInstruction, 4));
						break;
					case 4:
						stageAddresses[WB] = currentInstruction.location;
						currentInstruction.row.cells.add("WB");
						writeBack(currentInstruction);
						break;
					default:
						throw new IllegalStateException("Invalid pipeline stage " + stage);
				}
			}
			executingInstructions = temo;
			fetch();
			if (flush) {
				ArrayList<String> dropped = new ArrayList<>();
				if (flushedInDecode != null) {
					dropped.add(flushedInDecode + " in ID");
				}
				if (stageFlushed[IF]) {
					dropped.add("[" + stageAddresses[IF] + "] " + Instruction.disassemble(memory[stageAddresses[IF]])
							+ " in IF");
				}
				updates.add(event("FLUSH", (dropped.isEmpty() ? "nothing to drop" : "dropped " + String.join(" and ", dropped))
						+ ", because " + branchSource + " was taken"));
				updates.add(event("PC", "PC = " + branchTarget + " (was " + pc + ")"));
				pc = branchTarget;
			}
			stageTrace.add(stageAddresses);
			flushTrace.add(stageFlushed);
			if (showTrace) {
				printCycle();
			}
		}

		if (showDiagram) {
			printDiagram();
		}
		printFinalState("Finished after " + count(clock, "clock cycle"));
	}

	/**
	 * One cycle of the trace. The first line is a one-line overview of the five
	 * stages ("x" marks a flushed instruction), so "grep ^Cycle" on the output
	 * gives the whole run at a glance. Then one line per stage with its inputs
	 * and outputs, then one ">>" line per event of the cycle.
	 */
	static void printCycle() {
		out.println();
		StringBuilder overview = new StringBuilder(String.format("Cycle %-4d", clock));
		for (int i = 0; i < 5; i++) {
			String cell = stageAddresses[i] < 0 ? "-" : "[" + stageAddresses[i] + "]" + (stageFlushed[i] ? "x" : "");
			overview.append(String.format(" | %-3s %-5s", STAGE_NAMES[i].trim(), cell));
		}
		out.println(overview.toString().trim());
		for (int i = 0; i < 5; i++) {
			out.println("  " + STAGE_NAMES[i] + "  " + (stageLines[i] == null ? "-" : stageLines[i]));
		}
		for (String update : updates) {
			out.println("  " + update);
		}
	}

	/** A stage line: label and "(n/2)" phase padded so the in/out text starts in one column. */
	static String line(Object label, String phase, String detail) {
		return String.format("%-" + labelWidth + "s  %-5s  %s", label, phase, detail);
	}

	/** An event line. The tag (REG, MEM, PC, FORWARD, FLUSH) is padded to one width. */
	static String event(String tag, String text) {
		return String.format(">> %-7s  %s", tag, text);
	}

	static String count(int n, String noun) {
		return n + " " + noun + (n == 1 ? "" : "s");
	}

	/**
	 * The classic pipeline chart: one row per fetched instruction, one column
	 * per clock cycle, the stage name in the cell. A long run does not fit on
	 * one line, so the chart is cut into blocks of DIAGRAM_CYCLES_PER_BLOCK
	 * cycles. A block lists only the instructions that are in the pipeline
	 * during its cycles; an instruction that crosses a border appears in both
	 * blocks.
	 */
	static void printDiagram() {
		out.println();
		out.println("Pipeline diagram (one row per fetched instruction, x = flushed in that cycle)");
		int cellWidth = Math.max(4, String.valueOf(clock).length() + 1);
		for (int first = 1; first <= clock; first += DIAGRAM_CYCLES_PER_BLOCK) {
			int last = Math.min(clock, first + DIAGRAM_CYCLES_PER_BLOCK - 1);
			out.println();
			StringBuilder header = new StringBuilder(String.format("  %-" + labelWidth + "s  ", "Cycle"));
			for (int c = first; c <= last; c++) {
				header.append(String.format("%-" + cellWidth + "d", c));
			}
			out.println(header.toString().stripTrailing());
			for (ChartRow row : chart) {
				int rowLast = row.firstCycle + row.cells.size() - 1;
				if (rowLast < first || row.firstCycle > last) {
					continue;
				}
				StringBuilder text = new StringBuilder(String.format("  %-" + labelWidth + "s  ", row.label));
				for (int c = first; c <= Math.min(last, rowLast); c++) {
					String cell = c < row.firstCycle ? "" : row.cells.get(c - row.firstCycle);
					text.append(String.format("%-" + cellWidth + "s", cell));
				}
				out.println(text.toString().stripTrailing());
			}
		}
	}

	/** Registers in four columns, then the memory with runs of zero words folded into one line. */
	static void printFinalState(String headline) {
		if (showProgram || showTrace || showDiagram) {
			out.println(); // separates the dump from what was printed before it; --quiet prints nothing before
		}
		out.println(headline + ", " + count(numberOfInstructionsExecuting, "instruction") + " completed, "
				+ flushedInstructions + " flushed");
		out.println();
		out.println("Registers");
		out.println("  PC  = " + pc);
		for (int i = 0; i < registers.length; i += 4) {
			StringBuilder row = new StringBuilder(" ");
			for (int j = i; j < i + 4; j++) {
				row.append(String.format(" %-3s = %-12d", "R" + j, registers[j]));
			}
			out.println(row.toString().stripTrailing());
		}
		out.println();
		out.println("Memory (runs of zero words are printed as one line)");
		int i = 0;
		while (i < MEMORY_SIZE) {
			if (memory[i] == 0) {
				int j = i;
				// A run of zeros does not cross the border between the two segments.
				while (j + 1 < MEMORY_SIZE && memory[j + 1] == 0 && j + 1 != DATA_START) {
					j++;
				}
				out.println(i == j ? "  MEM[" + i + "] = 0" : "  MEM[" + i + ".." + j + "] = 0");
				i = j + 1;
			} else {
				if (i < DATA_START) {
					out.println("  MEM[" + i + "] = " + hex(memory[i]) + "  " + Instruction.disassemble(memory[i]));
				} else {
					out.println("  MEM[" + i + "] = " + memory[i]);
				}
				i++;
			}
		}
	}

	static String hex(int word) {
		return String.format("0x%08X", word);
	}

	// Which register operands an instruction reads.
	static boolean usesR1(Instruction ins) {
		return ins.opcode == 4 || ins.opcode == 11;
	}

	static boolean usesR2(Instruction ins) {
		return ins.opcode != 3 && ins.opcode != 7;
	}

	static boolean usesR3(Instruction ins) {
		return ins.opcode == 0 || ins.opcode == 1 || ins.opcode == 2 || ins.opcode == 5;
	}

	static String describeFields(Instruction ins) {
		String text = "opcode=" + ins.opcode;
		switch (ins.opcode) {
			case 0:
			case 1:
			case 2:
			case 5:
				return text + ", r1=" + ins.r1 + ", r2=" + ins.r2 + ", r3=" + ins.r3;
			case 3:
				return text + ", r1=" + ins.r1 + ", imm=" + ins.immediate;
			case 7:
				return text + ", address=" + ins.address;
			case 8:
			case 9:
				return text + ", r1=" + ins.r1 + ", r2=" + ins.r2 + ", shamt=" + ins.shamt;
			default:
				return text + ", r1=" + ins.r1 + ", r2=" + ins.r2 + ", imm=" + ins.immediate;
		}
	}

	static String describeOperands(Instruction ins) {
		ArrayList<String> parts = new ArrayList<>();
		if (usesR1(ins)) {
			parts.add("R" + ins.r1 + "=" + ins.valueR1);
		}
		if (usesR2(ins) && !(usesR1(ins) && ins.r2 == ins.r1)) {
			parts.add("R" + ins.r2 + "=" + ins.valueR2);
		}
		if (usesR3(ins) && ins.r3 != ins.r2) {
			parts.add("R" + ins.r3 + "=" + ins.valueR3);
		}
		return String.join(", ", parts);
	}

	static String describeExecuteInputs(Instruction ins) {
		ArrayList<String> parts = new ArrayList<>();
		String operands = describeOperands(ins);
		if (!operands.isEmpty()) {
			parts.add(operands);
		}
		if (ins.opcode == 8 || ins.opcode == 9) {
			parts.add("shamt=" + ins.shamt);
		} else if (ins.opcode == 7) {
			parts.add("address=" + ins.address);
		} else if (!usesR3(ins)) {
			parts.add("imm=" + ins.immediate);
		}
		return String.join(", ", parts);
	}

	static String describeResult(Instruction ins) {
		if (ins.opcode == 4 || ins.opcode == 7) {
			return "nothing";
		}
		if (ins.opcode == 11) {
			return "address=" + ins.tempResult;
		}
		return "value=" + ins.tempResult;
	}

}

class Pair {
	Instruction currentInstruction;
	Integer stage;

	public Pair(Instruction currentInstruction, Integer stage) {
		this.currentInstruction = currentInstruction;
		this.stage = stage;
	}

	public String toString() {
		return currentInstruction + " " + stage;
	}
}
