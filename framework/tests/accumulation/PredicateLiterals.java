// A predicate can contain the literals true and false.

import org.checkerframework.framework.testchecker.testaccumulation.qual.*;

public class PredicateLiterals {
  void a() {}

  void needsTrue(@TestAccumulationPredicate("true") PredicateLiterals this) {}

  void needsNotFalse(@TestAccumulationPredicate("!false") PredicateLiterals this) {}

  void needsFalse(@TestAccumulationPredicate("false") PredicateLiterals this) {}

  void needsAOrFalse(@TestAccumulationPredicate("a || false") PredicateLiterals this) {}

  void needsAAndTrue(@TestAccumulationPredicate("a && true") PredicateLiterals this) {}

  static void test(PredicateLiterals p) {
    p.needsTrue();
    p.needsNotFalse();
    // :: error: [method.invocation]
    p.needsFalse();
    // :: error: [method.invocation]
    p.needsAOrFalse();
    // :: error: [method.invocation]
    p.needsAAndTrue();
    p.a();
    p.needsAOrFalse();
    p.needsAAndTrue();
    // :: error: [method.invocation]
    p.needsFalse();
  }

  // The predicate "true" is equivalent to top, and the predicate "false" is equivalent to bottom.
  static void subtyping(
      @TestAccumulationPredicate("a") Object predA,
      @TestAccumulationPredicate("false") Object predFalse,
      @TestAccumulation("a") Object accA) {
    @TestAccumulationPredicate("true") Object t1 = predA;
    @TestAccumulationPredicate("true") Object t2 = accA;
    @TestAccumulationPredicate("a") Object f1 = predFalse;
    @TestAccumulation("a") Object f2 = predFalse;
    @TestAccumulationBottom Object f3 = predFalse;
    // :: error: [assignment]
    @TestAccumulationPredicate("false") Object e1 = predA;
    // :: error: [assignment]
    @TestAccumulationPredicate("false") Object e2 = accA;
  }

  // The least upper bound of "false" and a qualifier Q is Q.
  static void lub(
      @TestAccumulationPredicate("false") Object predFalse,
      @TestAccumulation("a") Object accA,
      boolean b) {
    Object o = b ? predFalse : accA;
    @TestAccumulation("a") Object a = o;
  }

  static void poly(
      @PolyTestAccumulation Object x, @TestAccumulationPredicate("false") Object predFalse) {
    @TestAccumulationPredicate("true") Object t = x;
    @PolyTestAccumulation Object p = predFalse;
  }

  // The least upper bound of "false" and a polymorphic qualifier is the polymorphic qualifier.  The
  // operands flow into an unannotated local variable on separate branches, so that each check
  // after the join depends on the least upper bound rather than on each operand.  (A conditional
  // expression would not suffice:  the checker checks each of its operands against the
  // assignment context.)
  static void polyLub(
      @PolyTestAccumulation Object x,
      @TestAccumulationPredicate("false") Object predFalse,
      boolean b) {
    Object o1;
    if (b) {
      o1 = predFalse;
    } else {
      o1 = x;
    }
    @PolyTestAccumulation Object p1 = o1;
    Object o2;
    if (b) {
      o2 = x;
    } else {
      o2 = predFalse;
    }
    @PolyTestAccumulation Object p2 = o2;
  }
}
