import org.checkerframework.checker.index.qual.LTLengthOf;

// A comparison does not use a fact about the old value of a variable that an operand assigns.
public class AssignmentInComparison {

  // The fact about `i` names the old value of `z`, which the right operand reassigns.  The
  // comparison must not restore that fact for the new value of `z`.
  void smallerFactNamesVariableAssignedInLarger(int[] a, int i, int z, int r) {
    if (i + z < a.length) {
      @LTLengthOf(value = "a", offset = "z") int before = i;
      if (i < (z = r)) {
        // :: error: [assignment]
        @LTLengthOf(value = "a", offset = "z") int after = i;
      }
    }
  }

  // As above, for a non-strict comparison.
  void rightFactNamesVariableAssignedInLeft(int[] a, int i, int z, int r) {
    if (i + z < a.length) {
      @LTLengthOf(value = "a", offset = "z") int before = i;
      if (i <= (z = r)) {
        // :: error: [assignment]
        @LTLengthOf(value = "a", offset = "z") int after = i;
      }
    }
  }
}
