// Test case for subtyping between a predicate and an accumulator whose elements are not names.
// Such an element is an atom, not predicate syntax.

import org.checkerframework.framework.testchecker.testaccumulation.qual.*;

public class PredicateNonNameElement {

  static void requiresA(@TestAccumulation("a") Object x) {}

  static void requiresTrue(@TestAccumulation("true") Object x) {}

  static void requiresAOrB(@TestAccumulation("a || b") Object x) {}

  void test(@TestAccumulationPredicate("a") Object x) {
    requiresA(x);
    // :: error: argument
    requiresTrue(x);
    // :: error: argument
    requiresAOrB(x);
  }
}
