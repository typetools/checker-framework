// Test case for subtyping between two @CalledMethodsPredicate annotations:  one predicate is a
// subtype of another if it implies the other.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.common.returnsreceiver.qual.*;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.qual.ConditionalPostconditionAnnotation;
import org.checkerframework.framework.qual.PostconditionAnnotation;
import org.checkerframework.framework.qual.QualifierArgument;

public class PredicateImplication {

  static class Req {
    void a() {}

    void b() {}

    void b(Object o) {}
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

  void contradictoryDisjunct(@CalledMethodsPredicate("(b && !b) || a") Req r) {
    // The predicate implies "a", but one of its branches is a contradiction, which might be the glb
    // of a fact before a call and a fact after the call.
    // :: error: argument
    requiresA(r);
  }

  void callAWithContradictionInNegatedCofactor(
      @CalledMethodsPredicate("!(((a || b) && !b) && c)") Req r) {
    // When the checker forgets what the predicate says about a, the cofactor for a=false contains
    // "b && !b" below a negation.  The checker folds that contradiction to false, rather than
    // retaining it in the type of r.
    r.a();
    requiresA(r);
  }

  static void requiresNotB(@CalledMethodsPredicate("!b") Req r) {}

  void callBThenNotB(@CalledMethodsPredicate("a && !b") Req r) {
    // After the call, the type of r is "b && (a)", which is incomparable to the declared type.
    r.b();
    // :: error: argument
    requiresNotB(r);
    requiresA(r);
  }

  @EnsuresCalledMethods(value = "#1", methods = "b")
  static void callB(Req r) {
    r.b();
  }

  void postconditionThenDisjunction(@CalledMethodsPredicate("a || !b") Req r) {
    // The postcondition does not give r the type "(a || !b) && (b)", which is equivalent to
    // "a && b".
    callB(r);
    // :: error: argument
    requiresA(r);
  }

  void postconditionThenNegation(@CalledMethodsPredicate("a && !b") Req r) {
    callB(r);
    // :: error: argument
    requiresNotB(r);
    requiresA(r);
  }

  <T extends @CalledMethodsPredicate("a && !b") Req> void typeVariableCallBThenNotB(T r) {
    // After the call, the type of r is "b && (a)", not the upper bound of T.
    r.b();
    requiresA(r);
    // :: error: argument
    requiresNotB(r);
  }

  static class Box {
    @CalledMethodsPredicate("a && !b") Req f;
  }

  static void requiresNotA(@CalledMethodsPredicate("!a") Req r) {}

  void fieldCallBThenNotA(Box h) {
    // The store has no entry for h.f before the call, so the checker accumulates b into the
    // declared type of h.f, giving "b && (a)" rather than @CalledMethods("b").
    h.f.b();
    // A call of requiresA() might assign h.f, so use a local variable.
    Req t = h.f;
    requiresA(t);
    requiresB(t);
    // :: error: argument
    requiresNotA(t);
  }

  static class Sub extends Req {
    void superCallBThenNotB(@CalledMethodsPredicate("a && !b") Sub this) {
      super.b();
      requiresA(this);
      requiresB(this);
      // :: error: argument
      requiresNotB(this);
    }
  }

  static class Fluent {
    @This Fluent a() {
      return this;
    }

    @This Fluent b() {
      return this;
    }

    @This Fluent b(Object o) {
      return this;
    }

    @This Fluent b(Object o1, Object o2) {
      return this;
    }

    @SuppressWarnings("calledmethods") // the body is irrelevant
    @This @CalledMethods("a") Fluent bAfterA() {
      return this;
    }

    @EnsuresCalledMethods(value = "this", methods = "a")
    @This Fluent bThenA() {
      a();
      return this;
    }

    @EnsuresCalledMethods(value = "(this)", methods = "a")
    @This Fluent bThenAParenthesized() {
      a();
      return this;
    }

    @EnsuresCalledMethods(value = "super", methods = "a")
    @SuppressWarnings("calledmethods") // the body is irrelevant
    @This Fluent bThenASuper() {
      a();
      return this;
    }

    @SuppressWarnings("calledmethods") // the body is irrelevant
    @This @CalledMethodsPredicate("a") Fluent establishA() {
      return this;
    }

    @EnsuresCalledMethods(value = "#1", methods = "a")
    @This Fluent touch(Fluent other) {
      other.a();
      return this;
    }

    @EnsuresCalledMethods(value = "#2", methods = "a")
    @This Fluent touch2(Object ignored, Fluent other) {
      other.a();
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

  static void requiresNotA(@CalledMethodsPredicate("!a") Fluent f) {}

  void fluentBThenNotA(@CalledMethodsPredicate("!b") Fluent f) {
    // "!b" does not say whether a was called before the call, so the type of f.b() is the
    // predicate "b", not the accumulator @CalledMethods("b"), which would satisfy "!a".
    // :: error: argument
    requiresNotA(f.b());
  }

  void fluentWithSideEffectingArgument(@CalledMethodsPredicate("!a") Fluent f) {
    // The argument calls a() before b() is called.
    // :: error: argument
    requiresNotA(f.b(f.a()));
  }

  void fluentWithArgument(@CalledMethodsPredicate("!a") Fluent f, Object x) {
    requiresNotA(f.b(x));
  }

  static void requiresC(@CalledMethodsPredicate("c") Fluent f) {}

  void fluentWithAccumulatingReturnType(@CalledMethodsPredicate("!a || c") Fluent f) {
    // The return type of bAfterA() says that a() was called, so "!a || c" does not imply c after
    // the call.
    // :: error: argument
    requiresC(f.bAfterA());
  }

  void fluentWithPostcondition(@CalledMethodsPredicate("!a") Fluent f) {
    // The postcondition of bThenA() says that a() was called.
    // :: error: argument
    requiresNotA(f.bThenA());
  }

  void fluentWithParenthesizedPostcondition(@CalledMethodsPredicate("!a") Fluent f) {
    // The postcondition of bThenAParenthesized() says that a() was called.
    // :: error: argument
    requiresNotA(f.bThenAParenthesized());
  }

  void fluentWithPredicateReturnType(@CalledMethodsPredicate("!a || c") Fluent f) {
    // The return type of establishA() says that a() was called, so "!a || c" does not imply c
    // after the call.
    // :: error: argument
    requiresC(f.establishA());
  }

  void fluentWithPostconditionOnReceiverArgument(@CalledMethodsPredicate("!a") Fluent f) {
    // The postcondition of touch() says that a() was called on its argument, which is f.
    // :: error: argument
    requiresNotA(f.touch(f));
  }

  void fluentWithPostconditionOnCastReceiverArgument(@CalledMethodsPredicate("!a") Fluent f) {
    // A cast does not change which object the argument denotes.
    // :: error: argument
    requiresNotA(f.touch((Fluent) f));
    requiresA(f.touch(((Fluent) (f))));
  }

  void fluentWithPostconditionOnConditionalArgument(
      @CalledMethodsPredicate("!a") Fluent f, Fluent g, boolean cond) {
    // The argument might be f.
    // :: error: argument
    requiresNotA(f.touch(cond ? f : g));
    // :: error: argument
    requiresA(f.touch(cond ? f : g));
  }

  void fluentWithPostconditionOnOtherCastArgument(
      @CalledMethodsPredicate("!a") Fluent f, Object g) {
    requiresNotA(f.touch((Fluent) g));
  }

  void fluentWithPostconditionOnOtherArgument(@CalledMethodsPredicate("!a") Fluent f, Fluent g) {
    requiresNotA(f.touch(g));
  }

  void fluentWithPostconditionOnArrayElementWithIncrement(
      @CalledMethodsPredicate("!a") Fluent[] arr, int i) {
    // The receiver is arr[0] but the argument is arr[1], when i is 0 initially.
    // :: error: argument
    requiresA(arr[i++].touch(arr[i++]));
  }

  void fluentWithPostconditionOnSameArrayElement(
      @CalledMethodsPredicate("!a") Fluent[] arr, int i) {
    requiresA(arr[i].touch(arr[i]));
  }

  static class FluentBox {
    @CalledMethodsPredicate("c && !a") Fluent f;
  }

  void fieldReceiverWithSideEffectingArgument(FluentBox h) {
    // The argument calls a() on h.f before b() is called.
    h.f.b(h.f.a());
    // :: error: argument
    requiresNotA(h.f);
  }

  void fieldReceiverWithoutArgument(FluentBox h) {
    h.f.b();
    requiresNotA(h.f);
  }

  static class FluentWithReturnType {
    // An implementation of b() might call an overload b(int) before returning this.
    @SuppressWarnings("calledmethods")
    @This @CalledMethods("b") FluentWithReturnType b() {
      return this;
    }
  }

  static void requiresA(@CalledMethodsPredicate("a") FluentWithReturnType f) {}

  void fluentWithReturnTypeBThenDisjunction(
      @CalledMethodsPredicate("a || !b") FluentWithReturnType f) {
    // The declared return type describes f after the call, so it is not combined with "a || !b",
    // which describes f before the call.
    // :: error: argument
    requiresA(f.b());
  }

  static class FluentWithPredicateReturnType {
    // The body satisfies the declared return type, because "b" has not yet been accumulated into
    // the receiver when the body returns, and "!b" is true then.
    @This @CalledMethodsPredicate("a || !b") FluentWithPredicateReturnType b() {
      return this;
    }
  }

  static void requiresA(@CalledMethodsPredicate("a") FluentWithPredicateReturnType f) {}

  static void requiresB(@CalledMethodsPredicate("b") FluentWithPredicateReturnType f) {}

  void fluentWithPredicateReturnTypeOnOwnName(FluentWithPredicateReturnType f) {
    // The declared return type describes the value before b is accumulated into it, so the type
    // of f.b() is "b", not "(a || !b) && (b)", which is equivalent to "a && b".
    requiresB(f.b());
    // :: error: argument
    requiresA(f.b());
  }

  static class FluentWithLiteralReturnType {
    void a() {}

    @This @CalledMethodsPredicate("a || false") FluentWithLiteralReturnType m() {
      a();
      return this;
    }

    // The method never returns normally, so it vacuously satisfies the return type "false".
    @This @CalledMethodsPredicate("false") FluentWithLiteralReturnType fail() {
      throw new RuntimeException();
    }
  }

  static void requiresA(@CalledMethodsPredicate("a") FluentWithLiteralReturnType f) {}

  void fluentWithLiteralReturnType(FluentWithLiteralReturnType f) {
    // The return type "a || false" requires a, so after the call, a has been called on f.
    f.m();
    requiresA(f);
  }

  void fluentWithFalseReturnType(FluentWithLiteralReturnType f) {
    // The return type "false" is bottom, and it remains bottom after fail is accumulated into it.
    requiresA(f.fail());
  }

  static void requiresB(@CalledMethodsPredicate("b") Req r) {}

  void manyNamesThenCallB(
      @CalledMethodsPredicate(
              "a0 || a1 || a2 || a3 || a4 || a5 || a6 || a7 || a8 || a9 || a10 || a11")
          Req r) {
    // The predicate after the call has more names than the checker enumerates, but it still
    // establishes b.
    r.b();
    requiresB(r);
    // :: error: argument
    requiresA(r);
  }

  void manyNamesWithNegationThenCallB(
      @CalledMethodsPredicate(
              "!a0 || a1 || a2 || a3 || a4 || a5 || a6 || a7 || a8 || a9 || a10 || a11")
          Req r) {
    r.b();
    requiresB(r);
    // :: error: argument
    requiresA(r);
  }

  static class GenericBox<T extends Req> {
    final T f;

    GenericBox(T f) {
      this.f = f;
    }
  }

  void genericFieldCallB(GenericBox<@CalledMethodsPredicate("a && !b") Req> h) {
    // The type of h.f, adapted to the type of h, is "a && !b".  The checker accumulates b into it.
    h.f.b();
    requiresA(h.f);
    requiresB(h.f);
    // :: error: argument
    requiresNotB(h.f);
  }

  void genericFieldPostcondition(GenericBox<@CalledMethodsPredicate("a && !b") Req> h) {
    // The type of h.f, adapted to the type of h, is "a && !b".  The checker accumulates b into it.
    callB(h.f);
    requiresA(h.f);
    requiresB(h.f);
    // :: error: argument
    requiresNotB(h.f);
  }

  <B extends GenericBox<@CalledMethodsPredicate("a && !b") Req>> void typeVarGenericFieldCallB(
      B h) {
    // The type of h.f, adapted to the upper bound of the type of h, is "a && !b".  The checker
    // accumulates b into it.
    h.f.b();
    requiresA(h.f);
    requiresB(h.f);
    // :: error: argument
    requiresNotB(h.f);
  }

  <B extends GenericBox<@CalledMethodsPredicate("a && !b") Req>> void typeVarFieldPostcondition(
      B h) {
    // The type of h.f, adapted to the upper bound of the type of h, is "a && !b".  The checker
    // accumulates b into it.
    callB(h.f);
    requiresA(h.f);
    requiresB(h.f);
    // :: error: argument
    requiresNotB(h.f);
  }

  void literalFalseThenCallB(@CalledMethodsPredicate("a || false") Req r) {
    // The literal is folded, so the type after the call is "b && (a)".
    r.b();
    requiresB(r);
    requiresA(r);
  }

  void contradictionFromSubstitutionThenCallA(
      @CalledMethodsPredicate("((a || b) && !b) || c") Req r) {
    // Forgetting a yields the cofactors "!b || c" and "(b && !b) || c".  The contradiction
    // "b && !b" in the latter is dropped, so the type after the call establishes a.
    r.a();
    requiresA(r);
  }

  void joinOfManyNames(
      @CalledMethodsPredicate("a1 && a2 && a3 && a4 && a5 && a6 && a7") Req x,
      @CalledMethodsPredicate("b1 && b2 && b3 && b4 && b5 && b6 && b7") Req y,
      boolean cond) {
    // The disjunction of the two predicates has more names than the checker enumerates, so each
    // of them would not be a subtype of it.
    Req r = cond ? x : y;
    if (cond) {
      r = x;
    } else {
      r = y;
    }
    // :: error: argument
    requiresA(r);
  }

  <T extends Req> void typeVariableEqualityThenCallB(
      @CalledMethodsPredicate("a || !b") T x, @CalledMethods("c") T y) {
    if (x == y) {
      // The predicate describes x before the call, so it is not conjoined with "b".
      x.b();
      // :: error: argument
      requiresA(x);
    }
  }

  static class Many {
    void x1() {}

    void x2() {}

    void x3() {}

    void x4() {}

    void x5() {}

    void x6() {}

    void x7() {}

    void x8() {}

    void x9() {}

    void x10() {}
  }

  static void requiresX1AndX10(@CalledMethodsPredicate("x1 && x10") Many m) {}

  static void requiresZ(@CalledMethodsPredicate("z") Many m) {}

  void manyTautologies(
      @CalledMethodsPredicate(
              "(x1 || !x1) && (x2 || !x2) && (x3 || !x3) && (x4 || !x4) && (x5 || !x5)"
                  + " && (x6 || !x6) && (x7 || !x7) && (x8 || !x8) && (x9 || !x9)"
                  + " && (x10 || !x10) && z")
          Many m) {
    // Each call doubles the size of the predicate, until the predicate becomes too large.  Then
    // the checker retains only the names that the predicate requires.
    m.x1();
    m.x2();
    m.x3();
    m.x4();
    m.x5();
    m.x6();
    m.x7();
    m.x8();
    m.x9();
    m.x10();
    requiresX1AndX10(m);
    requiresZ(m);
  }

  void fluentWithPostconditionOnReassignedReceiver(
      @CalledMethodsPredicate("!a") Fluent f, @CalledMethodsPredicate("!a") Fluent g) {
    // The receiver is the original f, but the second argument is g, so the postcondition of
    // touch2() does not apply to the receiver.
    // :: error: argument
    requiresA(f.touch2(f = g, f));
  }

  void fluentWithPostconditionOnReceiverAfterArgument(
      @CalledMethodsPredicate("!a") Fluent f, Object x) {
    requiresA(f.touch2(x, f));
  }

  void fieldPostconditionThenNotA(Box h) {
    // The store has no entry for h.f before the call, so the checker accumulates b into the
    // declared type of h.f, giving "b && (a)" rather than @CalledMethods("b").
    callB(h.f);
    // A call of requiresA() might assign h.f, so use a local variable.
    Req t = h.f;
    requiresA(t);
    requiresB(t);
    // :: error: argument
    requiresNotA(t);
  }

  void accumulatingReturnTypeThenNotA(@CalledMethodsPredicate("c && !a") Fluent f) {
    // The return type of bAfterA() says that a() was called on its receiver, which is f.
    f.bAfterA();
    requiresC(f);
    // :: error: argument
    requiresNotA(f);
  }

  void predicateReturnTypeThenNotA(@CalledMethodsPredicate("c && !a") Fluent f) {
    // The return type of establishA() says that a() was called on its receiver, which is f.
    f.establishA();
    requiresC(f);
    // :: error: argument
    requiresNotA(f);
  }

  static class Thrower {
    void a() {}

    void b() throws java.io.IOException {}

    void a(Object o) throws java.io.IOException {}
  }

  static class ThrowerBox {
    @CalledMethodsPredicate("a && !b") Thrower f;
  }

  static void requiresNotA(@CalledMethodsPredicate("!a") Thrower t) {}

  static void requiresB(@CalledMethodsPredicate("b") Thrower t) {}

  void fieldThrowsThenNotA(ThrowerBox h) {
    try {
      h.f.b();
    } catch (java.io.IOException e) {
      // The checker accumulates b into the declared type of h.f on the exceptional path, too.
      // A call of requiresNotA() might assign h.f, so use a local variable.
      Thrower t = h.f;
      // :: error: argument
      requiresNotA(t);
      requiresA(t);
      requiresB(t);
    }
  }

  static void requiresA(@CalledMethodsPredicate("a") Thrower t) {}

  // The predicate "!a" means that a() has not definitely been called.  After "r.a(r = s)", a() has
  // not definitely been called on the object that r denotes, even though that object might be the
  // original r.

  void reassignAccumulatorReceiverThenThrow(
      @CalledMethods("c") Thrower r, @CalledMethods("c") Thrower s) {
    try {
      r.a(r = s);
    } catch (java.io.IOException e) {
      requiresNotA(r);
    }
  }

  void selfAssignPredicateReceiver(@CalledMethodsPredicate("!a") Thrower r)
      throws java.io.IOException {
    // Assigning r to itself does not change which object r denotes, so a() has been called on it.
    r.a(r = r);
    // :: error: argument
    requiresNotA(r);
  }

  void reassignReceiverInArgumentThenThrow(
      Thrower r, @CalledMethodsPredicate("c && !a") Thrower s) {
    try {
      // a() is called on the original r, which might or might not be the same object as s.
      r.a(r = s);
    } catch (java.io.IOException e) {
      requiresNotA(r);
    }
  }

  void reassignReceiverInArgument(
      @CalledMethodsPredicate("!b") Req r, @CalledMethodsPredicate("!b") Req s) {
    // b() is called on the original r, not on s, which r refers to after the call.
    r.b(r = s);
    // :: error: argument
    requiresB(r);
  }

  void receiverWithArgument(@CalledMethodsPredicate("!b") Req r, Req s) {
    r.b(s);
    requiresB(r);
  }

  static void requiresManyNames(
      @CalledMethodsPredicate(
              "a && !b && a1 && a2 && a3 && a4 && a5 && a6" + " && a7 && a8 && a9 && a10 && a11")
          Req r) {}

  void manyRequiredNamesThenCallA(
      @CalledMethodsPredicate(
              "a && !b && a1 && a2 && a3 && a4 && a5 && a6" + " && a7 && a8 && a9 && a10 && a11")
          Req r) {
    // The predicate requires a, so the call does not change it.  The predicate has more names
    // than the checker enumerates, so after any change it would not be a subtype of itself.
    r.a();
    requiresManyNames(r);
  }

  static void requiresManyNames(
      @CalledMethodsPredicate(
              "a && !b && a1 && a2 && a3 && a4 && a5 && a6" + " && a7 && a8 && a9 && a10 && a11")
          Fluent f) {}

  void manyRequiredNamesThenFluentCallA(
      @CalledMethodsPredicate(
              "a && !b && a1 && a2 && a3 && a4 && a5 && a6" + " && a7 && a8 && a9 && a10 && a11")
          Fluent f) {
    // The predicate requires a, so the type of f.a() is the same predicate, not its conjunction
    // with "a".
    requiresManyNames(f.a());
  }

  static class Join {
    void m1() {}

    void m2() {}

    void m3() {}

    void m4() {}

    void m5() {}

    void m6() {}

    void m7() {}

    void m8() {}

    void m9() {}

    void m10() {}

    void m11() {}

    void m12() {}

    void m13() {}

    void m14() {}

    void m15() {}

    void m16() {}

    void m17() {}

    void m18() {}

    void m19() {}

    void m20() {}

    void m21() {}

    void m22() {}

    void m23() {}

    void m24() {}
  }

  static void requiresZ(@CalledMethodsPredicate("z") Join j) {}

  void manyJoins(@CalledMethodsPredicate("z") Join j, boolean p) {
    // Each join would double the size of the predicate, until the predicate becomes too large.
    // Then the checker retains only the names that both predicates require.
    if (p) {
      j.m1();
    } else {
      j.m2();
    }
    if (p) {
      j.m3();
    } else {
      j.m4();
    }
    if (p) {
      j.m5();
    } else {
      j.m6();
    }
    if (p) {
      j.m7();
    } else {
      j.m8();
    }
    if (p) {
      j.m9();
    } else {
      j.m10();
    }
    if (p) {
      j.m11();
    } else {
      j.m12();
    }
    if (p) {
      j.m13();
    } else {
      j.m14();
    }
    if (p) {
      j.m15();
    } else {
      j.m16();
    }
    if (p) {
      j.m17();
    } else {
      j.m18();
    }
    if (p) {
      j.m19();
    } else {
      j.m20();
    }
    if (p) {
      j.m21();
    } else {
      j.m22();
    }
    if (p) {
      j.m23();
    } else {
      j.m24();
    }
    requiresZ(j);
  }

  void assignUnrelatedLocalInArgument(
      @CalledMethodsPredicate("!b") Req r, @CalledMethodsPredicate("!b") Req s) {
    Object x;
    r.b(x = 5);
    requiresB(r);
    int n = 0;
    s.b(n += 1);
    requiresB(s);
  }

  void reassignReceiverInArrayIndex(
      @CalledMethodsPredicate("!b") Req r, @CalledMethodsPredicate("!b") Req s, Object[] arr) {
    // b() is called on the original r.  The assignment to r is in the left-hand side of the
    // assignment in the argument.
    r.b(arr[(r = s) == s ? 0 : 1] = new Object());
    // :: error: argument
    requiresB(r);
  }

  static class ReqBox {
    @CalledMethodsPredicate("c && !a") Req f;
  }

  void callAThenPostconditionThenNotA(ReqBox h) {
    h.f.a();
    // The call removes the store's entry for h.f, but the declared type of h.f no longer describes
    // it.
    callB(h.f);
    // :: error: argument
    requiresNotA(h.f);
  }

  void predicateReturnTypeThenA(Fluent f) {
    // The return type of establishA() says that a() was called on its receiver, which is f.
    f.establishA();
    requiresA(f);
  }

  void impossibleCofactor(@CalledMethodsPredicate("(!a || !b) && b") Req r) {
    // Before the call, a had not been called, because b had been called.
    r.a();
    requiresA(r);
  }

  static Object checkA(@CalledMethodsPredicate("a") Fluent f) {
    return f;
  }

  void reassignReceiverInLaterArgument(@CalledMethodsPredicate("!a") Fluent r, Fluent s) {
    // The assignment to r is evaluated after a() is called on r.
    r.a().b(checkA(r), r = s);
  }

  void reassignFieldInAnonymousInitializer(Box h, @CalledMethodsPredicate("a && !b") Req s) {
    // b() is called on the original h.f.  The anonymous class's initializer assigns h.f.
    h.f.b(
        new Object() {
          {
            h.f = s;
          }
        });
    // :: error: argument
    requiresB(h.f);
  }

  void anonymousClassWithoutReassignment(Box h) {
    h.f.b(
        new Object() {
          int x = 1;
        });
    requiresB(h.f);
  }

  void fieldReceiverChain(FluentBox h) {
    // The call to a() is accumulated into h.f before b() is called.
    h.f.a().b();
    // :: error: argument
    requiresNotA(h.f);
  }

  static class Outer {
    void a() {}

    class Inner {
      @EnsuresCalledMethods(value = "Outer.this", methods = "a")
      @This Inner touchOuter() {
        Outer.this.a();
        return this;
      }
    }
  }

  static void requiresNotA(@CalledMethodsPredicate("!a") Outer.Inner inner) {}

  void enclosingInstancePostcondition(@CalledMethodsPredicate("!a") Outer.Inner inner) {
    // The postcondition of touchOuter() is about the enclosing instance, not about inner.
    requiresNotA(inner.touchOuter());
  }

  static class DisjunctionBox {
    @CalledMethodsPredicate("a || !b") Req f;
  }

  void accumulatorSeedThenCallB(DisjunctionBox h, @CalledMethods("a") Req x) {
    h.f = x;
    // The call removes the store's entry for h.f, but a() had been called on it.
    h.f.b();
    // :: error: argument
    requiresNotA(h.f);
  }

  void refinedFieldThenCallB(DisjunctionBox h) {
    // After the call to a(), the store's estimate for h.f is stronger than its declared type.
    h.f.a();
    // The call removes the store's entry for h.f, because b() might assign h.f.  The new value of
    // h.f satisfies only the declared type of h.f, not the estimate before the call.
    h.f.b();
    // :: error: argument
    requiresA(h.f);
  }

  static class FinalDisjunctionBox {
    final @CalledMethodsPredicate("a || !b") Req f;

    FinalDisjunctionBox(@CalledMethodsPredicate("a || !b") Req f) {
      this.f = f;
    }
  }

  void refinedFinalFieldThenCallB(FinalDisjunctionBox h) {
    h.f.a();
    // h.f is final, so the call to b() cannot assign it, and the store retains its estimate.
    h.f.b();
    requiresA(h.f);
  }

  static class SideEffectFreeReq {
    void a() {}

    @org.checkerframework.dataflow.qual.SideEffectFree
    void b() {}
  }

  static void requiresA(@CalledMethodsPredicate("a") SideEffectFreeReq r) {}

  static class SideEffectFreeReqBox {
    @CalledMethodsPredicate("a || !b") SideEffectFreeReq f;
  }

  void refinedFieldThenCallSideEffectFreeB(SideEffectFreeReqBox h) {
    h.f.a();
    // b() is side-effect-free, so it cannot assign h.f, and the store retains its estimate.
    h.f.b();
    requiresA(h.f);
  }

  void loopAccumulatesIntoPredicate(@CalledMethodsPredicate("z") Join j, boolean p) {
    // The analysis reaches a fixed point at the head of the loop.
    while (p) {
      j.m1();
    }
    requiresZ(j);
  }

  static void requiresZAccumulator(@CalledMethods("z") Req r) {}

  void joinPastImplicationLimit(
      boolean p,
      @CalledMethodsPredicate("z && !a") Req x,
      @CalledMethodsPredicate(
              "z && !b0 && !b1 && !b2 && !b3 && !b4 && !b5 && !b6 && !b7 && !b8 && !b9 && !b10")
          Req y) {
    Req r;
    if (p) {
      r = x;
    } else {
      r = y;
    }
    // The disjunction would have more names than the checker enumerates, but both operands
    // require z.
    requiresZAccumulator(r);
  }

  void falseLiteralDisjunct(@CalledMethodsPredicate("a || false") Req r) {
    requiresA(r);
  }

  static class ReplacingFluent {
    @SuppressWarnings("calledmethods") // the body is irrelevant
    @This @CalledMethods("a") ReplacingFluent bAfterA(Object o) {
      return this;
    }
  }

  static void requiresA(@CalledMethodsPredicate("a") ReplacingFluent f) {}

  static class ReplacingFluentBox {
    @CalledMethodsPredicate("!a") ReplacingFluent f;

    Object replace() {
      f = new ReplacingFluent();
      return this;
    }
  }

  void returnTypeAfterReplacingArgument(ReplacingFluentBox h) {
    // replace() might assign h.f before bAfterA() is invoked.  The return type of bAfterA()
    // describes the original value of h.f, not the new one.
    h.f.bAfterA(h.replace());
    // :: error: argument
    requiresA(h.f);
  }

  static class MightCallA {
    void a() {}

    // The body might call a() before returning this.
    @This @CalledMethodsPredicate("z || !z") MightCallA m() {
      return this;
    }
  }

  static void requiresNotA(@CalledMethodsPredicate("!a") MightCallA x) {}

  void predicateReturnTypeThenDeclaredNegation(@CalledMethodsPredicate("m && !a") MightCallA x) {
    // After the call, the store's estimate for x does not say that a() has not been called.  The
    // declared type of x, which does, describes x before the call.
    x.m();
    // :: error: argument
    requiresNotA(x);
  }

  static class NondeterministicReq {
    void a() {}

    @EnsuresCalledMethods(value = "this", methods = "a")
    void m() {
      a();
    }

    // Each invocation might return a different object.
    @org.checkerframework.dataflow.qual.SideEffectFree
    static @CalledMethodsPredicate("!b") NondeterministicReq choose() {
      return new NondeterministicReq();
    }
  }

  static void requiresM(@CalledMethodsPredicate("m") NondeterministicReq r) {}

  void nondeterministicReceiver() {
    // The store's estimate for choose() comes from the postcondition of m(), which describes the
    // object that the first invocation of choose() returns.  The second invocation might return a
    // different object, on which m() has not been called.
    NondeterministicReq.choose().m();
    // :: error: argument
    requiresM(NondeterministicReq.choose());
  }

  static void requiresA(@CalledMethodsPredicate("a") NondeterministicReq r) {}

  void nondeterministicReceiverPostcondition() {
    // The postcondition of m() describes the object that the first invocation of choose() returns.
    // The second invocation might return a different object, on which a() has not been called.
    NondeterministicReq.choose().m();
    // :: error: argument
    requiresA(NondeterministicReq.choose());
  }

  static void tick() {}

  void callAThenTickThenNotA(ReqBox h) {
    h.f.a();
    // The call removes the store's entry for h.f.  The declared type of h.f no longer describes
    // the object that h.f denoted, and the call need not have assigned h.f.
    tick();
    // :: error: argument
    requiresNotA(h.f);
  }

  void assignThenTickThenNotA(ReqBox h, @CalledMethodsPredicate("c && !a") Req x) {
    h.f = x;
    // The value of h.f satisfied its declared type before the call.
    tick();
    requiresNotA(h.f);
  }

  void loopJoinsAccumulatorIntoPredicate(
      @CalledMethodsPredicate("a || b") Req r, @CalledMethods("a") Req x, boolean p) {
    // The join of "a || b" and @CalledMethods("a") at the head of the loop is "a || b".
    while (p) {
      r = x;
    }
    requiresAOrB(r);
  }

  static class FluentNotZ {
    // The body satisfies the declared return type, because z() has not been called on the
    // receiver.
    @This @CalledMethodsPredicate("!z") FluentNotZ b() {
      return this;
    }
  }

  static void requiresB(@CalledMethodsPredicate("b") FluentNotZ f) {}

  void fluentPredicateReturnTypeWithManyNames(
      @CalledMethodsPredicate("x1 && x2 && x3 && x4 && x5 && x6 && x7 && x8 && x9 && x10 && x11") FluentNotZ f) {
    // The conjunction of the receiver's predicate and the return type has more names than the
    // checker enumerates, and it contains a negation.  The type of f.b() still establishes b.
    requiresB(f.b());
  }

  static void requiresAOrZ(@CalledMethodsPredicate("a || z") Req r) {}

  static void requiresAAndZ(@CalledMethodsPredicate("a && z") Req r) {}

  static void requiresNotZ(@CalledMethodsPredicate("!z") Req r) {}

  void manyRequiredNamesThenDisjunction(
      @CalledMethodsPredicate(
              "a && x1 && x2 && x3 && x4 && x5 && x6 && x7 && x8 && x9 && x10 && x11 && x12")
          Req r) {
    // The predicates together have more names than the checker enumerates.  The predicate of r
    // requires a, which establishes "a || z", but not "a && z" or "!z".
    requiresA(r);
    requiresAOrZ(r);
    // :: error: argument
    requiresAAndZ(r);
    // :: error: argument
    requiresNotZ(r);
  }

  abstract static class GenericFluent<B> {
    @SuppressWarnings("unchecked") // the body is irrelevant
    @This B m() {
      return (@This B) this;
    }
  }

  static class Impl extends GenericFluent<Impl> {}

  static void requiresNotA(@CalledMethodsPredicate("!a") GenericFluent<?> r) {}

  void genericReturnTypeThenNotA(
      @CalledMethodsPredicate("c && !a") GenericFluent<@CalledMethodsPredicate("a") Impl> r) {
    // The return type of m(), adapted to the type of r, says that a() was called on its receiver.
    r.m();
    // :: error: argument
    requiresNotA(r);
  }

  @EnsuresCalledMethods(value = "#1", methods = "b")
  static void callB(Req r, Object o) {
    r.b();
  }

  static class SwapBox {
    @CalledMethodsPredicate("!b") Req f;

    Object swap() {
      f = new Req();
      return this;
    }
  }

  void postconditionThenReplacingArgument(SwapBox h) {
    // swap() might assign h.f after the first argument is evaluated.  The postcondition describes
    // the original value of h.f.
    callB(h.f, h.swap());
    // :: error: argument
    requiresB(h.f);
  }

  void postconditionWithUnrelatedArgument(SwapBox h, Object x) {
    callB(h.f, x);
    requiresB(h.f);
  }

  static class GenericBoxSub extends GenericBox<@CalledMethodsPredicate("a && !b") Req> {
    GenericBoxSub(@CalledMethodsPredicate("a && !b") Req f) {
      super(f);
    }

    void inheritedGenericFieldCallB() {
      // The type of f, adapted to this class, is "a && !b".  The checker accumulates b into it.
      f.b();
      requiresA(f);
      requiresB(f);
      // :: error: argument
      requiresNotB(f);
    }

    void inheritedGenericFieldThroughSuperCallB() {
      // The type of super.f, adapted to this class, is also "a && !b".
      super.f.b();
      requiresA(super.f);
      requiresB(super.f);
      // :: error: argument
      requiresNotA(super.f);
    }
  }

  static void requiresA(OuterFluent.@CalledMethodsPredicate("a") InnerFluent inner) {}

  static class OuterFluent {
    void a() {}

    class InnerFluent extends OuterFluent {
      @EnsuresCalledMethods(value = "#1", methods = "a")
      @This InnerFluent touch(OuterFluent o) {
        o.a();
        return this;
      }

      void touchThis(@CalledMethodsPredicate("c || d") InnerFluent this) {
        requiresA(this.touch(this));
      }

      void touchOuterThis(@CalledMethodsPredicate("c || d") InnerFluent this) {
        // The postcondition of touch() is about the enclosing instance, not about `this`.
        // :: error: argument
        requiresA(this.touch(OuterFluent.this));
      }

      void touchPickThis(@CalledMethodsPredicate("c || d") InnerFluent this) {
        requiresA(pick(this, this).touch(pick(this, this)));
      }

      void touchPickOuterThis(@CalledMethodsPredicate("c || d") InnerFluent this) {
        // The receiver and the argument differ only in their second `this`.
        // :: error: argument
        requiresA(pick(this, this).touch(pick(this, OuterFluent.this)));
      }
    }

    @Pure
    @SuppressWarnings("calledmethods") // the body is irrelevant
    static @CalledMethodsPredicate("c || d") InnerFluent pick(InnerFluent x, OuterFluent y) {
      return x;
    }
  }

  @PostconditionAnnotation(qualifier = CalledMethodsPredicate.class)
  @interface EnsuresPredicate {
    String[] value();

    @QualifierArgument("value")
    String predicate();
  }

  @ConditionalPostconditionAnnotation(qualifier = CalledMethodsPredicate.class)
  @interface EnsuresPredicateIf {
    boolean result();

    String[] expression();

    @QualifierArgument("value")
    String predicate();
  }

  @EnsuresPredicate(value = "#1", predicate = "b")
  static void ensuresPredicateB(Req r) {
    r.b();
  }

  @EnsuresPredicateIf(expression = "#1", result = true, predicate = "b")
  static boolean ensuresPredicateBIf(Req r) {
    r.b();
    return true;
  }

  void predicatePostconditionThenDisjunction(@CalledMethodsPredicate("a || !b") Req r) {
    // "a || !b" describes r before the call, so it must not be conjoined with "b".
    ensuresPredicateB(r);
    requiresB(r);
    // :: error: argument
    requiresA(r);
  }

  void conditionalPredicatePostcondition(@CalledMethodsPredicate("a || !b") Req r) {
    if (ensuresPredicateBIf(r)) {
      requiresB(r);
      // :: error: argument
      requiresA(r);
    }
  }

  void predicatePostconditionRetainsPositive(@CalledMethodsPredicate("a && !b") Req r) {
    ensuresPredicateB(r);
    requiresA(r);
    requiresB(r);
    // :: error: argument
    requiresNotB(r);
  }

  void predicatePostconditionOnField(Box h) {
    // The declared type of h.f is "a && !b".
    ensuresPredicateB(h.f);
    Req t = h.f;
    requiresA(t);
    requiresB(t);
    // :: error: argument
    requiresNotB(t);
  }

  @EnsuresPredicate(value = "#1", predicate = "a && !b")
  @EnsuresPredicateIf(expression = "#1", result = true, predicate = "a")
  static boolean ensuresANotBAndAIf(@CalledMethodsPredicate("!b") Req r) {
    r.a();
    return true;
  }

  void twoPredicatePostconditions(@CalledMethodsPredicate("!b") Req r) {
    if (ensuresANotBAndAIf(r)) {
      // Both postconditions hold here.  The conditional one does not invalidate the "!b" that the
      // unconditional one guarantees.
      requiresANotB(r);
    }
  }

  @EnsuresPredicate(value = "#1", predicate = "a || !b")
  @EnsuresCalledMethodsIf(expression = "#1", result = true, methods = "b")
  @SuppressWarnings("calledmethods") // the body is irrelevant
  static boolean ensuresAOrNotBAndBIf(Req r) {
    return true;
  }

  void predicateAndAccumulatorPostconditions(Req r) {
    if (ensuresAOrNotBAndBIf(r)) {
      // Both postconditions hold here, and together they imply "a".
      requiresA(r);
      requiresB(r);
    } else {
      // :: error: argument
      requiresA(r);
    }
  }

  @EnsuresPredicate(value = "#1", predicate = "true")
  @EnsuresCalledMethodsIf(expression = "#1", result = true, methods = "b")
  @SuppressWarnings("calledmethods") // the body is irrelevant
  static boolean ensuresTrueAndBIf(Req r) {
    return true;
  }

  void trivialPredicateAndAccumulatorPostconditions(@CalledMethodsPredicate("a || !b") Req r) {
    if (ensuresTrueAndBIf(r)) {
      requiresB(r);
      // The predicate that holds before the call is not conjoined with "b".
      // :: error: argument
      requiresA(r);
      // Methods other than b might have been called.
      // :: error: argument
      requiresNotZ(r);
    }
  }

  @EnsuresPredicate(value = "#1", predicate = "true")
  static void ensuresTrue(Req r) {}

  @EnsuresPredicate(value = "#1", predicate = "c")
  @SuppressWarnings("calledmethods") // the body is irrelevant
  static void ensuresC(Req r) {}

  static void requiresC(@CalledMethodsPredicate("c") Req r) {}

  void accumulatorThenTrivialPredicatePostcondition(@CalledMethods("a") Req r) {
    requiresNotB(r);
    ensuresTrue(r);
    requiresA(r);
    // Methods other than a might have been called.
    // :: error: argument
    requiresNotB(r);
  }

  void accumulatorThenPredicatePostcondition(@CalledMethods("a") Req r) {
    ensuresC(r);
    requiresA(r);
    requiresC(r);
    // :: error: argument
    requiresNotB(r);
  }

  void noMethodsThenTrivialPredicatePostcondition(Req r) {
    ensuresTrue(r);
    // :: error: argument
    requiresNotB(r);
  }

  static class AccumulatorBox {
    @CalledMethods("a") Req f;
  }

  void accumulatorFieldThenTrivialPredicatePostcondition(AccumulatorBox h) {
    ensuresTrue(h.f);
    Req t = h.f;
    requiresA(t);
    // :: error: argument
    requiresNotB(t);
  }

  @EnsuresCalledMethods(value = "#1", methods = "a")
  @EnsuresPredicateIf(expression = "#1", result = true, predicate = "true")
  static boolean ensuresAAndTrueIf(Req r) {
    r.a();
    return true;
  }

  void accumulatorAndTrivialPredicatePostconditions(Req r) {
    if (ensuresAAndTrueIf(r)) {
      requiresA(r);
      // :: error: argument
      requiresNotB(r);
    }
  }

  static class SuperReceiverBase {
    @EnsuresPredicate(value = "this", predicate = "!b")
    @EnsuresPredicateIf(expression = "#1", result = true, predicate = "true")
    native boolean ensure(SuperReceiverBase x);
  }

  static void requiresNotB(@CalledMethodsPredicate("!b") SuperReceiverBase r) {}

  static class SuperReceiverSub extends SuperReceiverBase {
    void superAndThisPostconditions() {
      if (super.ensure(this)) {
        // Both postconditions are about the same object, and both hold here.
        requiresNotB(this);
      }
    }
  }

  static class FluentTrue {
    void a() {}

    // The return type says that unknown methods might have been called on the receiver.
    @This @CalledMethodsPredicate("true") FluentTrue m(Object unused) {
      return this;
    }
  }

  static void requiresNotA(@CalledMethodsPredicate("!a") FluentTrue f) {}

  void reassignReceiverOfPredicateReturn(FluentTrue r, @CalledMethodsPredicate("!a") FluentTrue s) {
    // m() is called on the original r, not on s, which r refers to after the call.
    r.m(r = s);
    requiresNotA(r);
  }

  void predicateReturnWithoutReassignment(
      @CalledMethodsPredicate("!a") FluentTrue r, @CalledMethodsPredicate("!a") FluentTrue s) {
    r.m(s);
    requiresNotA(s);
    // :: error: argument
    requiresNotA(r);
  }

  void callAWithContradictoryDisjunct(@CalledMethodsPredicate("(a && !a) || b") Req r) {
    r.a();
    requiresA(r);
    // The predicate is not a subtype of "b", because of the contradiction in it.  Calling a() does
    // not establish b.
    // :: error: argument
    requiresB(r);
  }

  static class GenericContainer<T extends Req> {
    T[] items;
    GenericBox<T> box;

    GenericContainer(T[] items, GenericBox<T> box) {
      this.items = items;
      this.box = box;
    }
  }

  void genericArrayFieldCallB(GenericContainer<@CalledMethodsPredicate("a && !b") Req> h) {
    // The type of h.items[0], adapted to the type of h, is "a && !b".  The checker accumulates b
    // into it.
    h.items[0].b();
    // A call of requiresA() might assign h.items[0], so use a local variable.
    Req t = h.items[0];
    requiresA(t);
    requiresB(t);
    // :: error: argument
    requiresNotB(t);
  }

  static void mightAssign() {}

  void genericArrayFieldCallBThenOtherCall(
      GenericContainer<@CalledMethodsPredicate("a && !b") Req> h) {
    h.items[0].b();
    // The call might assign h.items[0], but it might not, in which case b has been called on it.
    mightAssign();
    requiresA(h.items[0]);
    // :: error: argument
    requiresB(h.items[0]);
    // :: error: argument
    requiresNotB(h.items[0]);
  }

  void arrayCallBThenOtherCall(@CalledMethodsPredicate("a && !b") Req[] arr) {
    arr[0].b();
    // The call might assign arr[0], but it might not, in which case b has been called on it.
    mightAssign();
    requiresA(arr[0]);
    // :: error: argument
    requiresB(arr[0]);
    // :: error: argument
    requiresNotB(arr[0]);
  }

  void arrayCallBThenAssignOtherElement(
      @CalledMethodsPredicate("a && !b") Req[] arr, @CalledMethodsPredicate("a && !b") Req x) {
    arr[0].b();
    arr[1] = x;
    // :: error: argument
    requiresNotB(arr[0]);
  }

  void arrayCallBThenAssignOtherArray(
      @CalledMethodsPredicate("a && !b") Req[] arr1,
      @CalledMethodsPredicate("a && !b") Req[] arr2,
      @CalledMethodsPredicate("a && !b") Req x) {
    arr1[0].b();
    // arr2 might be an alias of arr1, but it might not.
    arr2[0] = x;
    // :: error: argument
    requiresNotB(arr1[0]);
  }

  void arrayCallBThenAssignSameElement(
      @CalledMethodsPredicate("a && !b") Req[] arr, @CalledMethodsPredicate("a && !b") Req x) {
    arr[0].b();
    arr[0] = x;
    requiresANotB(arr[0]);
  }

  void arrayAssignOtherElement(
      @CalledMethodsPredicate("a && !b") Req[] arr, @CalledMethodsPredicate("a && !b") Req x) {
    arr[1] = x;
    requiresANotB(arr[0]);
  }

  static class PredicateArrayBox {
    @CalledMethodsPredicate("a && !b") Req[] items;

    PredicateArrayBox(@CalledMethodsPredicate("a && !b") Req[] items) {
      this.items = items;
    }
  }

  void arrayCallBThenAssignFieldOfOtherObject(
      PredicateArrayBox h1, PredicateArrayBox h2, @CalledMethodsPredicate("a && !b") Req[] arr) {
    h1.items[0].b();
    // h2 might be an alias of h1, but it might not.
    h2.items = arr;
    // :: error: argument
    requiresNotB(h1.items[0]);
  }

  void arrayCallBThenAssignSameField(
      PredicateArrayBox h, @CalledMethodsPredicate("a && !b") Req[] arr) {
    h.items[0].b();
    h.items = arr;
    requiresANotB(h.items[0]);
  }

  static class PredicateNestedBox {
    PredicateFieldBox box;

    PredicateNestedBox(PredicateFieldBox box) {
      this.box = box;
    }
  }

  static class PredicateFieldBox {
    @CalledMethodsPredicate("a && !b") Req f;

    PredicateFieldBox(@CalledMethodsPredicate("a && !b") Req f) {
      this.f = f;
    }
  }

  void nestedFieldCallBThenAssignFieldOfOtherObject(
      PredicateNestedBox h1, PredicateNestedBox h2, PredicateFieldBox box) {
    h1.box.f.b();
    // h2 might be an alias of h1, but it might not.
    h2.box = box;
    // :: error: argument
    requiresNotB(h1.box.f);
  }

  void nestedFieldCallBThenAssignSameField(PredicateNestedBox h, PredicateFieldBox box) {
    h.box.f.b();
    h.box = box;
    requiresANotB(h.box.f);
  }

  void arrayOtherCall(@CalledMethodsPredicate("a && !b") Req[] arr) {
    mightAssign();
    requiresANotB(arr[0]);
  }

  void genericNestedFieldCallB(GenericContainer<@CalledMethodsPredicate("a && !b") Req> h) {
    // The type of h.box.f, adapted to the type of h, is "a && !b".  The checker accumulates b into
    // it.
    h.box.f.b();
    // A call of requiresA() might assign h.box, so use a local variable.
    Req t = h.box.f;
    requiresA(t);
    requiresB(t);
    // :: error: argument
    requiresNotB(t);
  }

  static class GenericOuter<T extends Req> {
    Inner inner = new Inner();

    class Inner {
      T f;
    }
  }

  void genericEnclosingTypeCallB(GenericOuter<@CalledMethodsPredicate("a && !b") Req> h) {
    // The type of h.inner.f, adapted to the type of h, is "a && !b", even though the type of
    // h.inner has no type arguments of its own.  The checker accumulates b into it.
    h.inner.f.b();
    // A call of requiresA() might assign h.inner, so use a local variable.
    Req t = h.inner.f;
    requiresA(t);
    requiresB(t);
    // :: error: argument
    requiresNotB(t);
  }

  <T extends @CalledMethodsPredicate("a && !b") Req> void boundedArrayCallBThenAssignOtherElement(
      T[] arr, T x) {
    arr[0].b();
    arr[1] = x;
    // :: error: argument
    requiresNotB(arr[0]);
  }

  <T extends @CalledMethodsPredicate("a && !b") Req> void boundedArrayCallBThenOtherCall(T[] arr) {
    arr[0].b();
    // The call might assign arr[0], but it might not, in which case b has been called on it.
    mightAssign();
    requiresA(arr[0]);
    // :: error: argument
    requiresB(arr[0]);
    // :: error: argument
    requiresNotB(arr[0]);
  }

  <T extends @CalledMethodsPredicate("a && !b") Req>
      void boundedArrayCallBThenAssignOtherElementThenCallB(T[] arr, T x) {
    arr[0].b();
    arr[1] = x;
    arr[0].b();
    Req t = arr[0];
    requiresA(t);
    requiresB(t);
    // :: error: argument
    requiresNotB(t);
  }

  <T extends @CalledMethodsPredicate("a && !b") Req> void boundedArrayCallAThenAssignOtherElement(
      T[] arr, T x) {
    // Calling a() does not falsify the bound.
    arr[0].a();
    arr[1] = x;
    requiresANotB(arr[0]);
  }

  <T extends @CalledMethodsPredicate("a && !b") Req> void boundedArrayCallBThenAssignSameElement(
      T[] arr, T x) {
    arr[0].b();
    arr[0] = x;
    requiresANotB(arr[0]);
  }

  static class BoundedFieldBox<T extends @CalledMethodsPredicate("a && !b") Req> {
    T f;

    BoundedFieldBox(T f) {
      this.f = f;
    }

    void callBThenOtherCall() {
      this.f.b();
      mightAssign();
      // :: error: argument
      requiresNotB(this.f);
    }
  }

  static class FluentWithPostcondition {
    void a() {}

    void b() {}

    // The return type says that unknown methods might have been called on the receiver, but the
    // postcondition says that a() has not been called on it.
    @EnsuresPredicate(value = "this", predicate = "!a")
    @SuppressWarnings("calledmethods") // the body is irrelevant
    @This @CalledMethodsPredicate("true") FluentWithPostcondition m() {
      return this;
    }
  }

  static void requiresNotA(@CalledMethodsPredicate("!a") FluentWithPostcondition f) {}

  static void requiresNotB(@CalledMethodsPredicate("!b") FluentWithPostcondition f) {}

  void predicateReturnWithPostcondition(FluentWithPostcondition f) {
    f.m();
    // The predicate return type does not discard what the postcondition says.
    requiresNotA(f);
  }

  void predicateReturnDiscardsEarlierNegativeFact(
      @CalledMethodsPredicate("!a && !b") FluentWithPostcondition f) {
    f.m();
    requiresNotA(f);
    // The postcondition does not say whether b() has been called.
    // :: error: argument
    requiresNotB(f);
  }

  static class GetterBox<T extends Req> {
    final T f;

    GetterBox(T f) {
      this.f = f;
    }

    @Pure
    T get() {
      return f;
    }
  }

  void genericGetterCallB(GetterBox<@CalledMethodsPredicate("a") Req> h) {
    // The return type of get(), adapted to the type of h, is "a".  The checker accumulates b into
    // it.
    h.get().b();
    requiresA(h.get());
  }

  static class Identity {
    @Pure
    static <T extends Req> T id(T t) {
      return t;
    }
  }

  void genericMethodCallB(@CalledMethodsPredicate("a && !b") Req r) {
    // The declared return type of id() is a type variable, so the checker does not accumulate b
    // into "a && !b".  But, it does not conclude that a() was not called.
    Identity.<@CalledMethodsPredicate("a && !b") Req>id(r).b();
    // :: error: argument
    requiresNotA(Identity.<@CalledMethodsPredicate("a && !b") Req>id(r));
  }

  void genericMethodPostcondition(@CalledMethodsPredicate("a && !b") Req r) {
    callB(Identity.<@CalledMethodsPredicate("a && !b") Req>id(r));
    // :: error: argument
    requiresNotA(Identity.<@CalledMethodsPredicate("a && !b") Req>id(r));
  }

  static class Picker {
    static @CalledMethodsPredicate("c || d") Fluent current;

    @Pure
    static @CalledMethodsPredicate("c || d") Fluent pick() {
      return current;
    }

    static Object swap(@CalledMethodsPredicate("c || d") Fluent other) {
      current = other;
      return other;
    }
  }

  void postconditionAfterSwap(@CalledMethodsPredicate("c || d") Fluent other) {
    // swap() might change what pick() returns, so the postcondition of touch2() might not be about
    // its receiver.
    // :: error: argument
    requiresA(Picker.pick().touch2(Picker.swap(other), Picker.pick()));
  }

  void postconditionWithoutSwap(Object x) {
    requiresA(Picker.pick().touch2(x, Picker.pick()));
  }

  void superPostconditionFluent(@CalledMethodsPredicate("c && !a") Fluent f) {
    // In the postcondition of bThenASuper(), `super` denotes the receiver.
    // :: error: argument
    requiresNotA(f.bThenASuper());
  }

  void superPostcondition(@CalledMethodsPredicate("c && !a") Fluent f) {
    f.bThenASuper();
    requiresA(f);
    // :: error: argument
    requiresNotA(f);
  }

  void selfAssignThroughCast(@CalledMethodsPredicate("!a") FluentTrue r) {
    // The assignment does not change which object r denotes.
    r.m(r = (FluentTrue) r);
    // :: error: argument
    requiresNotA(r);
  }

  // A cast does not change which object the receiver or an argument denotes.

  void castReceiverCallA(@CalledMethodsPredicate("c && !a") Req r) {
    ((Req) r).a();
    requiresC(r);
    // :: error: argument
    requiresNotA(r);
  }

  void castReceiverPredicateReturnType(@CalledMethodsPredicate("c && !a") Fluent f) {
    ((Fluent) f).establishA();
    requiresC(f);
    // :: error: argument
    requiresNotA(f);
  }

  void castReceiverPostcondition(@CalledMethodsPredicate("c && !a") Fluent f) {
    ((Fluent) f).bThenA();
    requiresC(f);
    // :: error: argument
    requiresNotA(f);
  }

  void castReceiverInChain(@CalledMethodsPredicate("c && !a") Fluent f) {
    ((Fluent) f.b()).a();
    // :: error: argument
    requiresNotA(f);
  }

  void castArgumentPostcondition(@CalledMethodsPredicate("a && !b") Req r) {
    callB((Req) r);
    requiresA(r);
    // :: error: argument
    requiresNotB(r);
  }

  void reassignCastReceiverInArgument(
      @CalledMethodsPredicate("!b") Req r, @CalledMethodsPredicate("!b") Req s) {
    // b() is called on the original r, not on s, which r refers to after the call.
    ((Req) r).b(r = s);
    // :: error: argument
    requiresB(r);
  }

  void callBOnEachElement(@CalledMethodsPredicate("a && !b") Req[] arr) {
    // After the increment, arr[i] denotes a different element, so it has its declared type.  (If an
    // assignment to an index leaves the index's value unchanged, then the checker misses the call,
    // just as it misses a call through any other alias.)
    for (int i = 0; i < arr.length; i++) {
      requiresANotB(arr[i]);
      arr[i].b();
    }
  }

  void repeatedEqualityTests(
      @CalledMethodsPredicate("a || b || c || d || e || f || g") Req x,
      @CalledMethodsPredicate("h || i || j || k || l || m || n") Req y) {
    // Each test conjoins the predicates of x and y.  The size of the result must not double each
    // time.
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    if (x != y) return;
    // :: error: argument
    requiresA(x);
  }
}
