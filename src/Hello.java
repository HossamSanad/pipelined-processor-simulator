import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;

/**
 * Assembler and entry point. Reads an assembly text file, encodes every line
 * into a 32-bit word, stores the words in the instruction segment of the main
 * memory and starts the pipeline.
 */
public class Hello {
	static final String DEFAULT_PROGRAM = "test.txt";

	static final int IMMEDIATE_MIN = -(1 << 17);
	static final int IMMEDIATE_MAX = (1 << 17) - 1;
	static final int SHAMT_MAX = (1 << 13) - 1;
	static final int ADDRESS_MAX = (1 << 28) - 1;

	public static void readData() throws IOException {
		readData(DEFAULT_PROGRAM);
	}

	/**
	 * Assembles the file into the instruction segment. Every bad line is
	 * collected, so one run reports all of them. The exception message has one
	 * entry per error: "file:line: reason", then the source line. Nothing is
	 * left in memory if any line fails.
	 */
	public static void readData(String path) throws IOException {
		ArrayList<String> errors = new ArrayList<>();
		try (BufferedReader br = new BufferedReader(new FileReader(path))) {
			int lineNumber = 0;
			String line = br.readLine();
			while (line != null) {
				lineNumber++;
				String code = stripComment(line).trim();
				if (!code.isEmpty()) {
					try {
						int word = assemble(code);
						if (Main.numOfInstructions >= Main.DATA_START) {
							errors.add(path + ":" + lineNumber + ": the program does not fit in the instruction segment ("
									+ Main.DATA_START + " words)\n    " + code);
							break;
						}
						Main.memory[Main.numOfInstructions++] = word;
					} catch (IllegalArgumentException e) {
						errors.add(path + ":" + lineNumber + ": " + e.getMessage() + "\n    " + code);
					}
				}
				line = br.readLine();
			}
		}
		if (!errors.isEmpty()) {
			Main.reset();
			throw new IllegalArgumentException(String.join("\n", errors));
		}
	}

	/** Comments start with '#', ';' or "//" and run to the end of the line. */
	static String stripComment(String line) {
		int end = line.length();
		for (String marker : new String[] { "#", ";", "//" }) {
			int index = line.indexOf(marker);
			if (index >= 0 && index < end) {
				end = index;
			}
		}
		return line.substring(0, end);
	}

	/** Encodes one line of assembly into a 32-bit machine word. */
	public static int assemble(String line) {
		String x[] = line.trim().split("[\\s,]+");
		int currentValue = 0;

		switch (x[0].toUpperCase()) {
			case "ADD":
				currentValue = encodeR(0, x);
				break;
			case "SUB":
				currentValue = encodeR(1, x);
				break;
			case "MUL":
				currentValue = encodeR(2, x);
				break;
			case "MOVI":
				// MOVI R1 IMM: the R2 field stays 0.
				expectOperands(x, 2);
				currentValue = returnValue(28, 31, currentValue, 3);
				currentValue = returnValue(23, 27, currentValue, register(x[1]));
				currentValue = returnValue(0, 17, currentValue, immediate(x[2]));
				break;
			case "JEQ":
				currentValue = encodeI(4, x);
				break;
			case "AND":
				currentValue = encodeR(5, x);
				break;
			case "XORI":
				currentValue = encodeI(6, x);
				break;
			case "JMP":
				expectOperands(x, 1);
				currentValue = returnValue(28, 31, currentValue, 7);
				currentValue = returnValue(0, 27, currentValue, number(x[1], 0, ADDRESS_MAX, "address"));
				break;
			case "LSL":
				currentValue = encodeShift(8, x);
				break;
			case "LSR":
				currentValue = encodeShift(9, x);
				break;
			case "MOVR":
				currentValue = encodeI(10, x);
				break;
			case "MOVM":
				currentValue = encodeI(11, x);
				break;
			default:
				throw new IllegalArgumentException("unknown instruction \"" + x[0] + "\" (known: "
						+ String.join(", ", Instruction.MNEMONICS) + ")");
		}
		return currentValue;
	}

	// R-format: OPCODE(4) R1(5) R2(5) R3(5) SHAMT(13)
	static int encodeR(int opcode, String[] x) {
		expectOperands(x, 3);
		int currentValue = 0;
		currentValue = returnValue(28, 31, currentValue, opcode);
		currentValue = returnValue(23, 27, currentValue, register(x[1]));
		currentValue = returnValue(18, 22, currentValue, register(x[2]));
		currentValue = returnValue(13, 17, currentValue, register(x[3]));
		return currentValue;
	}

	// R-format shift: the R3 field stays 0, the amount goes in SHAMT.
	static int encodeShift(int opcode, String[] x) {
		expectOperands(x, 3);
		int currentValue = 0;
		currentValue = returnValue(28, 31, currentValue, opcode);
		currentValue = returnValue(23, 27, currentValue, register(x[1]));
		currentValue = returnValue(18, 22, currentValue, register(x[2]));
		currentValue = returnValue(0, 12, currentValue, number(x[3], 0, SHAMT_MAX, "shift amount"));
		return currentValue;
	}

	// I-format: OPCODE(4) R1(5) R2(5) IMMEDIATE(18)
	static int encodeI(int opcode, String[] x) {
		expectOperands(x, 3);
		int currentValue = 0;
		currentValue = returnValue(28, 31, currentValue, opcode);
		currentValue = returnValue(23, 27, currentValue, register(x[1]));
		currentValue = returnValue(18, 22, currentValue, register(x[2]));
		currentValue = returnValue(0, 17, currentValue, immediate(x[3]));
		return currentValue;
	}

	static void expectOperands(String[] x, int count) {
		if (x.length - 1 != count) {
			throw new IllegalArgumentException(
					x[0].toUpperCase() + " takes " + count + (count == 1 ? " operand" : " operands") + ", found "
							+ (x.length - 1));
		}
	}

	static int register(String name) {
		if (name.length() < 2 || Character.toUpperCase(name.charAt(0)) != 'R') {
			throw new IllegalArgumentException("expected a register R0..R31, found \"" + name + "\"");
		}
		return number(name.substring(1), 0, 31, "register number");
	}

	static int immediate(String text) {
		return number(text, IMMEDIATE_MIN, IMMEDIATE_MAX, "immediate");
	}

	static int number(String text, int min, int max, String what) {
		int n;
		try {
			n = Integer.parseInt(text);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("invalid " + what + " \"" + text + "\"");
		}
		if (n < min || n > max) {
			throw new IllegalArgumentException(what + " " + n + " is out of range " + min + ".." + max);
		}
		return n;
	}

	static final String USAGE = "Usage: java -cp out Hello [--diagram] [--quiet] [program]\n"
			+ "  program    assembly file, default " + DEFAULT_PROGRAM + "\n"
			+ "  --diagram  print the instruction x cycle pipeline chart instead of the per-cycle trace\n"
			+ "  --quiet    print only the final registers and memory\n"
			+ "  --help     print this text";

	public static void main(String[] args) {
		String path = null;
		boolean diagram = false;
		boolean quiet = false;
		for (String arg : args) {
			if (arg.equals("--diagram")) {
				diagram = true;
			} else if (arg.equals("--quiet")) {
				quiet = true;
			} else if (arg.equals("--help") || arg.equals("-h")) {
				System.out.println(USAGE);
				return;
			} else if (arg.startsWith("-")) {
				System.err.println("Unknown option " + arg);
				System.err.println(USAGE);
				System.exit(2);
			} else if (path != null) {
				System.err.println("Only one program file can be given, found " + path + " and " + arg);
				System.err.println(USAGE);
				System.exit(2);
			} else {
				path = arg;
			}
		}
		if (path == null) {
			path = DEFAULT_PROGRAM;
		}
		Main.showProgram = !quiet;
		Main.showTrace = !quiet && !diagram;
		Main.showDiagram = diagram;

		Main.reset();
		try {
			readData(path);
		} catch (IllegalArgumentException e) {
			String[] lines = e.getMessage().split("\n");
			System.err.println("Assembly failed, nothing was run:");
			for (String line : lines) {
				System.err.println("  " + line);
			}
			System.exit(1);
		} catch (IOException e) {
			System.err.println("Cannot read the program file: " + e.getMessage());
			System.exit(1);
		}
		if (Main.numOfInstructions == 0) {
			System.err.println("Warning: " + path + " has no instructions");
		}
		try {
			Main.pipeline();
		} catch (IllegalStateException e) {
			// Show what the machine looked like when it stopped, then the reason last so it is not missed.
			if (Main.showDiagram) {
				Main.printDiagram();
			}
			Main.printFinalState("Stopped in clock cycle " + Main.clock);
			System.out.flush();
			System.err.println();
			System.err.println("Runtime error in cycle " + Main.clock + " of " + path + ": " + e.getMessage());
			System.exit(1);
		}
	}

	/**
	 * Writes the low bits of valueToAdd into bits start..end (inclusive, bit 0 is
	 * the least significant) of currentValue. Negative values are stored in
	 * two's complement, truncated to the width of the field.
	 */
	public static int returnValue(int start, int end, int currentValue, int valueToAdd) {
		int j = 0;
		for (int i = 0; i < 32; i++) {
			if (i >= start && i <= end) {
				int bit = valueToAdd & (1 << j);
				if (bit != 0) {
					currentValue = currentValue | (1 << i);

				}
				j++;
			}
		}

		return currentValue;

	}

}
