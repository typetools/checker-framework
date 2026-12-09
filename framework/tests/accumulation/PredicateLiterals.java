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
}
