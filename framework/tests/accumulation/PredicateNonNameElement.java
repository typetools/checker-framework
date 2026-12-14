// Test case for subtyping between a predicate and an accumulator whose elements are not names.
// Such an element is an atom, not predicate syntax.

import org.checkerframework.common.returnsreceiver.qual.*;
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

  void sameText(
      @TestAccumulationPredicate("true") Object x, @TestAccumulationPredicate("a || b") Object y) {
    // A predicate cannot say that an opaque value has been accumulated, even if its text is the
    // same.
    // :: error: argument
    requiresTrue(x);
    // :: error: argument
    requiresAOrB(y);
  }

  static void requiresAPredicate(@TestAccumulationPredicate("a") Object x) {}

  void join(
      boolean p, @TestAccumulation("a && b") Object x, @TestAccumulationPredicate("a") Object y) {
    Object z;
    if (p) {
      z = x;
    } else {
      z = y;
    }
    // The value "a && b" is an atom, so x does not establish a.
    // :: error: argument
    requiresAPredicate(z);
  }

  static void requiresAAndB(@TestAccumulation("a && b") Object x) {}

  void joinDoesNotKeepAtom(
      boolean p, @TestAccumulation("a && b") Object x, @TestAccumulationPredicate("a") Object y) {
    Object z;
    if (p) {
      z = x;
    } else {
      z = y;
    }
    // y does not establish that the atom "a && b" has been accumulated.
    // :: error: argument
    requiresAAndB(z);
  }

  interface FluentWithPredicateReturn {
    @This @TestAccumulationPredicate("c") FluentWithPredicateReturn id();
  }

  static void requiresAOrBPredicate(@TestAccumulationPredicate("a || b") Object x) {}

  void fluentResultOmitsAtom(@TestAccumulation("a || b") FluentWithPredicateReturn r) {
    // The type of r.id() combines the declared return type "c" with the type of r, which has
    // accumulated the atom "a || b" but neither a nor b.  The atom is not predicate syntax.
    // :: error: argument
    requiresAOrBPredicate(r.id());
  }
}
