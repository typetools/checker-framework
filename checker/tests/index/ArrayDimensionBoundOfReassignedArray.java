import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// The type of an array dimension describes the arrays as they were when the dimension was
// evaluated.  If the assignment of the new array reassigns an array that the type mentions, then
// that part of the type does not hold afterward.
//
// Do not write an annotated cast in an array dimension, as in `new int[(@LTLengthOf("a") int) i]`:
// it makes javac crash (as of JDK 25), and then the Index Checker does not check any later file.
public class ArrayDimensionBoundOfReassignedArray {

  // If `a` has length 6 and `i` is 2, then the comparison is true, but afterward `a` has length 2.
  void reassignedArray(int[] a, @NonNegative int i) {
    if (i < a.length) {
      a = new int[(int) i];
      // :: error: [assignment]
      @LTLengthOf("a") int j = i;
      @LTEqLengthOf("a") int k = i;
    }
  }

  // The bound for `b` still holds after the assignment to `a`.
  void otherArray(int[] a, int[] b, @NonNegative int i) {
    if (i < b.length) {
      a = new int[(int) i];
      @LTLengthOf("b") int j = i;
      @LTEqLengthOf("a") int k = i;
    }
  }

  int[] field = new int[10];

  @Positive int resetField() {
    field = new int[0];
    return 1;
  }

  // The length of `a` is `i`, even though the second dimension reassigns an array that the type of
  // `i` mentions.
  void laterDimensionReassignsArray(@NonNegative int i) {
    if (i < this.field.length) {
      int[][] a = new int[i][resetField()];
      @LTEqLengthOf("a") int k = i;
    }
  }
}
