public class Instruction {

    static final String[] MNEMONICS = { "ADD", "SUB", "MUL", "MOVI", "JEQ", "AND", "XORI", "JMP", "LSL", "LSR",
            "MOVR", "MOVM" };

    // Fields of the 32-bit word, filled in by Main.decode.
    int opcode = 0;
    int r1 = 0;
    int r2 = 0;
    int r3 = 0;
    int shamt = 0;
    int immediate = 0; // sign-extended 18-bit immediate
    int address = 0; // 28-bit jump address

    // The raw word and the memory address it was fetched from.
    int value = 0;
    int location = 0;

    // Register operands, read in decode and refreshed (forwarded) in execute.
    int valueR1 = 0;
    int valueR2 = 0;
    int valueR3 = 0;

    // ALU result, effective memory address, or the loaded word after MEM.
    int tempResult = 0;

    // How many clock cycles the instruction has spent in its current stage.
    int cyclesInStage = 0;

    // Row of this instruction in the pipeline diagram, set by Main.fetch.
    ChartRow row;

    public Instruction(int value, int location) {
        this.value = value;
        this.location = location;
    }

    /** True if the instruction writes a destination register in write back. */
    public boolean writesRegister() {
        return opcode != 4 && opcode != 7 && opcode != 11;
    }

    /** Assembly text of a machine word. */
    public static String disassemble(int word) {
        int opcode = (word >>> 28) & 0xF;
        int r1 = (word >>> 23) & 0x1F;
        int r2 = (word >>> 18) & 0x1F;
        int r3 = (word >>> 13) & 0x1F;
        int shamt = word & 0x1FFF;
        int immediate = (word << 14) >> 14;
        int address = word & 0x0FFFFFFF;
        if (opcode >= MNEMONICS.length) {
            return "??? (opcode " + opcode + ")";
        }
        String name = MNEMONICS[opcode];
        switch (opcode) {
            case 0:
            case 1:
            case 2:
            case 5:
                return name + " R" + r1 + " R" + r2 + " R" + r3;
            case 3:
                return name + " R" + r1 + " " + immediate;
            case 7:
                return name + " " + address;
            case 8:
            case 9:
                return name + " R" + r1 + " R" + r2 + " " + shamt;
            default:
                return name + " R" + r1 + " R" + r2 + " " + immediate;
        }
    }

    /** Label used in the trace: memory address and assembly text. */
    public String toString() {
        return "[" + location + "] " + disassemble(value);
    }
}
