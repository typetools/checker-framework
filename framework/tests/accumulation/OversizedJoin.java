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

  static final String NOT_A0_TO_A11 =
      "!a0 && !a1 && !a2 && !a3 && !a4 && !a5 && !a6 && !a7 && !a8 && !a9 && !a10 && !a11";

  static void requiresZ(@TestAccumulationPredicate("z") Object x) {}

  void joinWithNegationAndManyNames(
      boolean p,
      @TestAccumulationPredicate("z && " + NOT_A0_TO_A11) Object x,
      @TestAccumulationPredicate("z") Object y) {
    // x has too many names, including negated ones, for the checker to decide that it implies z.
    // :: error: argument
    requiresZ(x);
    Object w;
    if (p) {
      w = x;
    } else {
      w = y;
    }
    // The lub is an upper bound of x, so it is not "z".
    // :: error: argument
    requiresZ(w);
  }
}
