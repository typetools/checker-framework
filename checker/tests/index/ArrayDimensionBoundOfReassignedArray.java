import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;

// The type of an array dimension describes the arrays as they were when the dimension was
// evaluated.  If the assignment of the new array reassigns an array that the type mentions, then
// that part of the type does not hold afterward.
public class ArrayDimensionBoundOfReassignedArray {

  // If `a` has length 6 and `i` is 2, then the cast holds, but afterward `a` has length 2.
  void reassignedArray(int[] a, int i) {
    // :: warning: [cast.unsafe]
    a = new int[(@LTLengthOf("a") int) i];
    // :: error: [assignment]
    @LTLengthOf("a") int j = i;
    @LTEqLengthOf("a") int k = i;
  }

  // The bound for `b` still holds after the assignment to `a`.
  void otherArray(int[] a, int[] b, int i) {
    // :: warning: [cast.unsafe]
    a = new int[(@LTLengthOf("b") int) i];
    @LTLengthOf("b") int j = i;
    @LTEqLengthOf("a") int k = i;
  }
}
