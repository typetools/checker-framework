// Tests that the Called Methods Checker accounts for both the methods that have been called on an
// expression whose type is a type variable and the annotation on the type variable's bound.

import java.util.List;
import org.checkerframework.checker.calledmethods.qual.CalledMethods;
import org.checkerframework.checker.calledmethods.qual.CalledMethodsPredicate;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.calledmethods.qual.RequiresCalledMethods;

public class TypeVariableBound {

  interface Foo {
    void a();

    void b();
  }

  interface SelfBounded<S extends SelfBounded<S>> {
    void b();
  }

  static void requiresA(@CalledMethods("a") Foo foo) {}

  static void requiresB(@CalledMethods("b") Foo foo) {}

  static void requiresAB(@CalledMethods({"a", "b"}) Foo foo) {}

  static void requiresNotB(@CalledMethodsPredicate("!b") Foo foo) {}

  static <S extends SelfBounded<S>> void requiresSelfBoundedB(@CalledMethods("b") S s) {}

  static <S extends SelfBounded<S>> void acceptsSelfBounded(SelfBounded<S> s) {}

  static <U> U identity(U u) {
    return u;
  }

  static <U> void acceptsElement(U u, List<U> list) {}

  @EnsuresCalledMethods(value = "#1", methods = "b")
  static void callB(Foo foo) {
    foo.b();
  }

  // A method call or a postcondition refines a type variable, as an argument.

  <T extends Foo> void unannotatedBound(T t) {
    // :: error: [argument]
    requiresB(t);
    t.b();
    requiresB(t);
    // :: error: [argument]
    requiresA(t);
  }

  <T extends Foo> void unannotatedBoundPostcondition(T t) {
    callB(t);
    requiresB(t);
    // :: error: [argument]
    requiresA(t);
  }

  <T extends @CalledMethods("a") Foo> void annotatedBound(T t) {
    requiresA(t);
    // :: error: [argument]
    requiresB(t);
    t.b();
    requiresAB(t);
  }

  <T extends @CalledMethods("a") Foo> void annotatedBoundPostcondition(T t) {
    callB(t);
    requiresAB(t);
  }

  <T extends @CalledMethodsPredicate("a") Foo> void predicateBound(T t) {
    t.b();
    requiresAB(t);
  }

  <U extends @CalledMethods("a") Foo, T extends U> void boundIsTypeVariable(T t) {
    t.b();
    requiresAB(t);
    U u = t;
    requiresAB(u);
  }

  <T extends @CalledMethods("a") Foo & Runnable> void intersectionBound(T t) {
    t.b();
    requiresAB(t);
  }

  <T extends SelfBounded<T>> void selfBound(T t) {
    // :: error: [argument]
    requiresB2(t);
    t.b();
    requiresB2(t);
    acceptsSelfBounded(t);
  }

  static void requiresB2(@CalledMethods("b") SelfBounded<?> s) {}

  void wildcard(List<? extends @CalledMethods("a") Foo> list) {
    var foo = list.get(0);
    foo.b();
    requiresAB(foo);
  }

  // Assigning an expression whose type is a type variable to a variable of another type.

  <T extends @CalledMethods("a") Foo> void assignedToSupertype(T t) {
    Foo foo = t;
    // :: error: [argument]
    requiresB(foo);
    foo.b();
    requiresAB(foo);
  }

  <T extends @CalledMethods("a") Foo> void calledThenAssignedToSupertype(T t) {
    t.b();
    Foo foo = t;
    requiresAB(foo);
  }

  <T extends @CalledMethodsPredicate("a") Foo> void predicateAssignedToSupertype(T t) {
    Foo foo = t;
    foo.b();
    requiresAB(foo);
  }

  // After the refinement, the type is still a subtype of the type variable.

  <T extends Foo> T unannotatedBoundReturn(T t) {
    t.b();
    return t;
  }

  <T extends @CalledMethods("a") Foo> T annotatedBoundReturn(T t) {
    t.b();
    return t;
  }

  <T extends @CalledMethodsPredicate("a") Foo> T predicateBoundReturn(T t) {
    t.b();
    return t;
  }

  <T extends @CalledMethodsPredicate("a || b") Foo> T disjunctionBoundReturn(T t) {
    t.b();
    return t;
  }

  <T extends @CalledMethods("a") Foo> T inferredTypeArgument(T t, List<T> list) {
    t.b();
    list.add(t);
    acceptsElement(t, list);
    return identity(t);
  }

  <T extends @CalledMethodsPredicate("a") Foo> T inferredTypeArgumentPredicate(T t, List<T> list) {
    t.b();
    list.add(t);
    acceptsElement(t, list);
    return identity(t);
  }

  // The call falsifies the bound.
  <T extends @CalledMethodsPredicate("!b") Foo> T falsifiedBoundReturn(T t) {
    t.b();
    // :: error: [return]
    return t;
  }

  <T extends @CalledMethodsPredicate("!b") Foo> void falsifiedBoundArgument(T t) {
    requiresNotB(t);
    t.b();
    // :: error: [argument]
    requiresNotB(t);
  }

  // Postconditions.

  @EnsuresCalledMethods(
      value = "#1",
      methods = {"a", "b"})
  <T extends @CalledMethods("a") Foo> void ensuresAB(T t) {
    t.b();
  }

  @EnsuresCalledMethods(
      value = "#1",
      methods = {"a", "b"})
  <T extends @CalledMethods("a") Foo> void ensuresABViaPostcondition(T t) {
    callB(t);
  }

  @EnsuresCalledMethods(
      value = "#1",
      methods = {"a", "b"})
  <T extends @CalledMethodsPredicate("a") Foo> void ensuresABPredicate(T t) {
    t.b();
  }

  @EnsuresCalledMethods(value = "#1", methods = "a")
  <T extends @CalledMethods("a") Foo> void ensuresBound(T t) {}

  @EnsuresCalledMethods(
      value = "#1",
      methods = {"a", "b"})
  // :: error: [contracts.postcondition]
  <T extends @CalledMethods("a") Foo> void ensuresABWithoutCall(T t) {}

  @EnsuresCalledMethods(
      value = "#1",
      methods = {"a", "b"})
  // :: error: [contracts.postcondition]
  <T extends Foo> void ensuresABWithoutBound(T t) {
    t.b();
  }

  // The annotation on the use of the type variable overrides the annotation on the bound.
  @EnsuresCalledMethods(
      value = "#1",
      methods = {"a", "b"})
  // :: error: [contracts.postcondition]
  <T extends @CalledMethods("a") Foo> void ensuresABOverriddenBound(@CalledMethods({}) T t) {
    t.b();
  }

  // Preconditions.

  @RequiresCalledMethods(
      value = "#1",
      methods = {"a", "b"})
  static void requiresABContract(Foo foo) {}

  <T extends @CalledMethods("a") Foo> void precondition(T t) {
    // :: error: [contracts.precondition]
    requiresABContract(t);
    t.b();
    requiresABContract(t);
  }

  // Fields.

  static class Holder<T extends @CalledMethods("a") Foo> {
    final T f;

    Holder(T f) {
      this.f = f;
    }

    T callOnField() {
      requiresA(f);
      // :: error: [argument]
      requiresB(f);
      f.b();
      requiresAB(f);
      return f;
    }
  }

  // Joins and assignments discard called methods.

  <T extends @CalledMethods("a") Foo> T conditionalExpression(T t, T other, boolean flag) {
    t.b();
    requiresA(flag ? t : other);
    // :: error: [argument]
    requiresB(flag ? t : other);
    return flag ? t : other;
  }

  <T extends @CalledMethods("a") Foo> void callOnOneBranch(T t, boolean flag) {
    if (flag) {
      t.b();
      requiresAB(t);
    }
    requiresA(t);
    // :: error: [argument]
    requiresB(t);
  }

  <T extends @CalledMethods("a") Foo> void reassigned(T t, T other) {
    t.b();
    t = other;
    requiresA(t);
    // :: error: [argument]
    requiresB(t);
  }
}
