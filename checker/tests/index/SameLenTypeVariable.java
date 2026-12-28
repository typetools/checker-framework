// Test that the Index Checker does not crash on a sequence whose type is a type variable, which has
// no primary annotation in the SameLen hierarchy.

import org.checkerframework.checker.index.qual.SameLen;

public class SameLenTypeVariable {

  <T extends String> void equalTo(T t, String s) {
    if (t == s) {
      // TODO: This is a false positive.  Dataflow does not refine `t`, because its type is a type
      // variable.
      // :: error: (assignment)
      @SameLen("s") String x = t;
      @SameLen("t") String y = s;
    }
  }

  <T extends String> void equalToAssignment(T t, T u, String s) {
    if ((t = u) == s) {
      // TODO: This is a false positive.  Dataflow does not refine `t`, because its type is a type
      // variable.
      // :: error: (assignment)
      @SameLen("s") String x = t;
      @SameLen("t") String y = s;
    }
  }

  <T extends String> void notSameLength(T t, String s) {
    // :: error: (assignment)
    @SameLen("s") String x = t;
  }
}
