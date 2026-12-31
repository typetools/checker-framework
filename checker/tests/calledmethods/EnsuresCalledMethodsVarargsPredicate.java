// Test case for @EnsuresCalledMethodsVarargs when the type of an argument is a predicate.  The
// predicate describes the argument before the call, so it must not be conjoined with the
// postcondition, which describes the argument after the call.

import org.checkerframework.checker.calledmethods.qual.*;

public class EnsuresCalledMethodsVarargsPredicate {

  static class Req {
    void a() {}

    void b() {}
  }

  @CalledMethods("a") Req fieldA;

  EnsuresCalledMethodsVarargsPredicate(@CalledMethods("a") Req r) {
    fieldA = r;
  }

  @SuppressWarnings("ensuresvarargs.unverified")
  @EnsuresCalledMethodsVarargs("b")
  static void ensureB(Req... rs) {
    for (Req r : rs) {
      r.b();
    }
  }

  static void requiresA(@CalledMethods("a") Req r) {}

  static void requiresB(@CalledMethods("b") Req r) {}

  void implication(@CalledMethodsPredicate("a || !b") Req r) {
    ensureB(r);
    requiresB(r);
    // :: error: [argument]
    requiresA(r);
  }

  void negation(@CalledMethodsPredicate("!b") Req r) {
    ensureB(r);
    requiresB(r);
    // :: error: [argument]
    requiresA(r);
  }

  void positive(@CalledMethodsPredicate("a && !b") Req r) {
    ensureB(r);
    requiresA(r);
    requiresB(r);
  }

  void accumulator(@CalledMethods("a") Req r) {
    ensureB(r);
    requiresA(r);
    requiresB(r);
  }

  // These are two methods because requiresA() and requiresB() are not side-effect-free, so a call
  // to
  // either one discards the refined type of the field.

  void fieldWithDeclaredAccumulatorA() {
    ensureB(fieldA);
    requiresA(fieldA);
  }

  void fieldWithDeclaredAccumulatorB() {
    ensureB(fieldA);
    requiresB(fieldA);
  }
}
