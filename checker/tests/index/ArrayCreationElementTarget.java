import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;

// Assigning a new array to an array element invalidates the facts about the element's old value.
public class ArrayCreationElementTarget {

  void staleRowFact(int[][] rows, @NonNegative int k) {
    if (rows.length > 0 && k < rows[0].length) {
      rows[0] = new int[k];
      @LTEqLengthOf("rows[0]") int ok = k;
      // :: error: (assignment)
      @LTLengthOf("rows[0]") int bad = k;
    }
  }

  void staleAliasFact(int[][] rows, int[][] alias, @NonNegative int k) {
    if (rows.length > 0 && alias.length > 0 && k < alias[0].length) {
      rows[0] = new int[k];
      // :: error: (assignment)
      @LTLengthOf("alias[0]") int bad = k;
    }
  }

  // Assigning `rows[0]` does not change `rows[1]`.
  void distinctRowFact(int[][] rows, @NonNegative int k) {
    if (rows.length > 1 && k < rows[1].length) {
      rows[0] = new int[k];
      @LTEqLengthOf("rows[0]") int ok = k;
      @LTLengthOf("rows[1]") int ok2 = k;
    }
  }

  void distinctRowOperandFact(int[][] rows, @NonNegative int k, @NonNegative int m) {
    if (rows.length > 1 && k < rows[1].length) {
      rows[0] = new int[k + m];
      @LTEqLengthOf("rows[0]") int ok = k;
      @LTLengthOf("rows[1]") int ok2 = k;
    }
  }

  // `i` might be 1.
  void unknownRowFact(int[][] rows, @IndexFor("#1") int i, @NonNegative int k) {
    if (rows.length > 1 && k < rows[1].length) {
      rows[i] = new int[k];
      // :: error: (assignment)
      @LTLengthOf("rows[1]") int bad = k;
    }
  }

  // The fact about an operand of the dimension is also about the old row.
  void staleOperandFact(int[][] rows, @NonNegative int k, @NonNegative int m) {
    if (rows.length > 0 && k < rows[0].length) {
      rows[0] = new int[k + m];
      @LTEqLengthOf("rows[0]") int ok = k;
      // :: error: (assignment)
      @LTLengthOf("rows[0]") int bad = k;
    }
  }
}
