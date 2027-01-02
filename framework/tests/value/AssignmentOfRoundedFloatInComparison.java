import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntVal;

// A comparison of an assignment of a `float` that holds a rounded integer does not make the `float`
// bottom in a reachable branch.
public class AssignmentOfRoundedFloatInComparison {

  void assignedFloatVariableFromLargeIntVal(@IntVal(16777217) int i) {
    // `f` is 16777216f.
    float f = i;
    double d;
    if ((d = f) > 0d) {
      // `f` is 16777216f, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }
}
