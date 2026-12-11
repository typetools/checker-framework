// Test case for the lub of two predicates whose disjunction would be too large.

import org.checkerframework.framework.testchecker.testaccumulation.qual.*;

public class OversizedJoin {

  static final String A4 = "a && a && a && a";
  static final String A16 = A4 + " && " + A4 + " && " + A4 + " && " + A4;
  static final String A64 = A16 + " && " + A16 + " && " + A16 + " && " + A16;
  static final String A256 = A64 + " && " + A64 + " && " + A64 + " && " + A64;

  static void requiresNotA(@TestAccumulationPredicate("!a") Object x) {}

  void oversizedJoin(
      boolean p,
      @TestAccumulationPredicate(A256) Object x,
      @TestAccumulationPredicate("(a || b) && (a || !b)") Object y) {
    Object z;
    if (p) {
      z = x;
    } else {
      z = y;
    }
    // Both x and y imply a.  The lub does not say that a has not been accumulated.
    // :: error: argument
    requiresNotA(z);
  }
}
