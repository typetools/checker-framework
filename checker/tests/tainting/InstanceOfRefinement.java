// Test that `e instanceof @Untainted T` refines `e` when the `instanceof` is true, and only then.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.dataflow.qual.Pure;

public class InstanceOfRefinement {

  @Pure
  static @Tainted String getTainted() {
    return "hi";
  }

  static void isUntainted(@Untainted String a) {}

  void methodCall() {
    // :: warning: [instanceof.unsafe]
    if (getTainted() instanceof @Untainted String) {
      isUntainted(getTainted());
    }
  }

  void elseBranch(@Tainted String a) {
    // :: warning: [instanceof.unsafe]
    if (a instanceof @Untainted String) {
      isUntainted(a);
    } else {
      // :: error: [argument]
      isUntainted(a);
    }
  }

  void negated(@Tainted String a) {
    // :: warning: [instanceof.unsafe]
    if (!(a instanceof @Untainted String)) {
      // :: error: [argument]
      isUntainted(a);
    }
  }

  static void isUntaintedObject(@Untainted Object a) {}

  void parameterized(@Tainted Object a) {
    // :: warning: [instanceof.unsafe]
    if (a instanceof java.util.@Untainted List<?>) {
      isUntaintedObject(a);
    } else {
      // :: error: [argument]
      isUntaintedObject(a);
    }
  }

  // A qualifier on the reference type that is a supertype of the expression's qualifier does not
  // make the expression's type less specific.
  void noWidening(@Untainted Object a) {
    if (a instanceof @Tainted String) {
      isUntaintedObject(a);
    }
  }
}
