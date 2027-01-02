// Test case for the lub of two predicates, one of which has an unsatisfiable operand.  The
// disjunction of the two predicates would not be an upper bound of that one, because an
// unsatisfiable predicate is not a subtype of any predicate other than itself and top.  Repeated
// joins at the head of a loop must reach a fixed point.

import org.checkerframework.framework.testchecker.testaccumulation.qual.*;

public class JoinUnsatisfiable {

  static void requiresA(@TestAccumulationPredicate("a") Object x) {}

  void joinWithLiteralContradictionInLoop(
      boolean p,
      @TestAccumulationPredicate("a") Object x,
      @TestAccumulationPredicate("!true") Object y) {
    Object z = x;
    while (p) {
      z = y;
    }
    // :: error: argument
    requiresA(z);
  }

  void joinWithContradictionInLoop(
      boolean p,
      @TestAccumulationPredicate("a") Object x,
      @TestAccumulationPredicate("b && !b") Object y) {
    Object z = x;
    while (p) {
      z = y;
    }
    // :: error: argument
    requiresA(z);
  }

  void joinWithoutContradiction(
      boolean p,
      @TestAccumulationPredicate("a && b") Object x,
      @TestAccumulationPredicate("a && c") Object y) {
    Object z;
    if (p) {
      z = x;
    } else {
      z = y;
    }
    requiresA(z);
  }
}
