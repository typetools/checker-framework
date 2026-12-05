// Test case for subtyping between two @CalledMethodsPredicate annotations:  one predicate is a
// subtype of another if it implies the other.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.common.returnsreceiver.qual.*;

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
    // "!b" describes r before the call, so the call does not give r the contradictory type
    // "(!b) && (b)", which would vacuously imply "a".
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

  void callBThenDisjunction(@CalledMethodsPredicate("a || !b") Req r) {
    // The call does not give r the type "(a || !b) && (b)", which is equivalent to "a && b".
    r.b();
    // :: error: argument
    requiresA(r);
  }

  void contradiction(@CalledMethodsPredicate("b && !b") Req r) {
    // An unsatisfiable predicate vacuously implies "a", but it is not a subtype of "a".
    // :: error: argument
    requiresA(r);
  }

  static class Fluent {
    @This Fluent a() {
      return this;
    }

    @This Fluent b() {
      return this;
    }
  }

  static void requiresA(@CalledMethodsPredicate("a") Fluent f) {}

  static void requiresANotB(@CalledMethodsPredicate("a && !b") Fluent f) {}

  void fluentBThenDisjunction(@CalledMethodsPredicate("a || !b") Fluent f) {
    // The type of f.b() is "b", not "(a || !b) && (b)", which is equivalent to "a && b".
    // :: error: argument
    requiresA(f.b());
  }

  void fluentBAfterA(@CalledMethodsPredicate("a || !b") Fluent f) {
    f.a();
    requiresA(f.b());
  }

  void fluentAThenNegation(@CalledMethodsPredicate("!b") Fluent f) {
    requiresANotB(f.a());
  }

  void fluentBThenNegation(@CalledMethodsPredicate("!b") Fluent f) {
    // :: error: argument
    requiresANotB(f.b().a());
  }
}
