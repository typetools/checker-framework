// Test case for subtyping between two @CalledMethodsPredicate annotations:  one predicate is a
// subtype of another if it implies the other.

import org.checkerframework.checker.calledmethods.qual.*;

public class PredicateImplication {

  static class Req {
    void a() {}

    void b() {}
  }

  static void requiresA(@CalledMethodsPredicate("a") Req r) {}

  static void requiresANotB(@CalledMethodsPredicate("a && !b") Req r) {}

  static void requiresAOrB(@CalledMethodsPredicate("a || b") Req r) {}

  void conjunction(@CalledMethodsPredicate("a && b") Req r) {
    requiresA(r);
    requiresAOrB(r);
  }

  void disjunction(@CalledMethodsPredicate("a || b") Req r) {
    // :: error: argument
    requiresA(r);
  }

  void negation(@CalledMethodsPredicate("!b") Req r) {
    // :: error: argument
    requiresA(r);
  }

  void callAThenNegation(@CalledMethodsPredicate("!b") Req r) {
    r.a();
    requiresA(r);
    requiresANotB(r);
  }

  void callBThenNegation(@CalledMethodsPredicate("!b") Req r) {
    // The type of r becomes the contradiction "(!b) && (b)", which must not imply "a".
    r.b();
    // :: error: argument
    requiresA(r);
  }

  void callBThenAThenNegation(@CalledMethodsPredicate("!b") Req r) {
    r.b();
    r.a();
    // :: error: argument
    requiresANotB(r);
  }
}
