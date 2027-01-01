// Test case for a postcondition about a field that is passed as an argument, when a later argument
// invokes a constructor.  The postcondition describes the object that the field denoted when the
// argument was evaluated.  A constructor that is not side-effect-free might assign the field, but a
// side-effect-free constructor does not.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.dataflow.qual.*;

public class ConstructorInLaterArgument {

  static class Req {
    void a() {}
  }

  static class NoSideEffect {
    @SideEffectFree
    NoSideEffect() {}

    @SideEffectFree
    NoSideEffect(Object o) {}
  }

  static class HasSideEffect {
    HasSideEffect() {}
  }

  Req f = new Req();

  @EnsuresCalledMethods(value = "#1", methods = "a")
  static void ensureA(Req r, Object o) {
    r.a();
  }

  static void requiresA(@CalledMethods("a") Req r) {}

  void newObject() {
    ensureA(this.f, new Object());
    requiresA(this.f);
  }

  void sideEffectFreeConstructor() {
    ensureA(this.f, new NoSideEffect());
    requiresA(this.f);
  }

  void constructorWithSideEffect() {
    ensureA(this.f, new HasSideEffect());
    // :: error: [argument]
    requiresA(this.f);
  }

  void constructorWithSideEffectInArgument() {
    ensureA(this.f, new NoSideEffect(new HasSideEffect()));
    // :: error: [argument]
    requiresA(this.f);
  }

  void assignmentInArgument(Req other) {
    ensureA(this.f, new NoSideEffect(this.f = other));
    // :: error: [argument]
    requiresA(this.f);
  }

  void assignmentInAnonymousClass(Req other) {
    ensureA(
        this.f,
        new NoSideEffect() {
          Req g = ConstructorInLaterArgument.this.f = other;
        });
    // :: error: [argument]
    requiresA(this.f);
  }
}
