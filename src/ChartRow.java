import java.util.ArrayList;

/** One row of the pipeline diagram: an instruction and the stage it was in, cycle by cycle. */
class ChartRow {
	String label;
	int firstCycle; // the cycle of the fetch
	ArrayList<String> cells = new ArrayList<>(); // cells.get(i) is the stage in cycle firstCycle + i

	ChartRow(String label, int firstCycle) {
		this.label = label;
		this.firstCycle = firstCycle;
	}
}
